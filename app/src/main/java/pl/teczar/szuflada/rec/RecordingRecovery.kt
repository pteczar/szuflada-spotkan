package pl.teczar.szuflada.rec

import android.content.Context
import android.media.MediaFormat
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.teczar.szuflada.data.FileRole
import pl.teczar.szuflada.data.MeetingEntity
import pl.teczar.szuflada.data.MeetingFileEntity
import pl.teczar.szuflada.data.NameMode
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.data.TopicMode
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * Odzysk po zimnym starcie. Dziennik ADTS jest źródłem prawdy: skanujemy go,
 * ucinamy niedomknięty ogon, muxujemy kompletne ramki do M4A i dopisujemy
 * spotkanie do Room z oznaczeniem przerwania. Mikrofon nie jest uruchamiany.
 */
internal object RecordingRecovery {

    private val mutex = Mutex()

    suspend fun recoverPending(context: Context) {
        mutex.withLock {
            withContext(Dispatchers.IO) { recoverLocked(context.applicationContext) }
        }
    }

    private suspend fun recoverLocked(context: Context) {
        if (!ServiceLocator.requireInitialized()) {
            runCatching { ServiceLocator.init(context) }
                .onFailure {
                    Log.e("Szuflada", "Odzysk: nie można otworzyć bazy", it)
                    return
                }
        }

        val root = RecordingStorage.sessionsRoot(context)
        if (!root.isDirectory) {
            cleanupOrphanTemps(context)
            return
        }

        val activeId = RecordingRuntime.meetingId
        val activePhase = RecordingRuntime.phase
        val sessions = root.listFiles()?.filter { it.isDirectory } ?: emptyList()

        if (sessions.isNotEmpty()) {
            RecLog.event("recover.sessions", "count=${sessions.size} active=${activeId ?: "-"}")
        }
        for (dir in sessions) {
            if (dir.name == activeId && activePhase != RecordingPhase.IDLE) continue
            RecLog.event("recover.dir", "id=${dir.name} files=${dir.list()?.joinToString("+") ?: "-"}")
            runCatching { recoverOne(context, dir) }
                .onFailure { Log.e("Szuflada", "Odzysk sesji ${dir.name} nie powiódł się", it) }
        }
        cleanupOrphanTemps(context)
        auditPublishedAudio(context)
    }

    /** Pliki M4A bez wpisu w bazie — dowód, że nagranie istnieje, ale „zniknęło" z biblioteki. */
    private suspend fun auditPublishedAudio(context: Context) {
        runCatching {
            val db = ServiceLocator.db
            val spots = RecordingStorage.spotsDir(context)
            spots.listFiles()?.forEach { file ->
                if (!file.name.endsWith(".m4a") || file.length() <= 0L) return@forEach
                val id = file.name.removeSuffix(".m4a")
                if (db.meetingDao().byId(id) == null) {
                    RecLog.event(
                        "recover.orphanAudio",
                        "id=$id size=${file.length()} mtime=${file.lastModified()}"
                    )
                }
            }
        }.onFailure { Log.w("Szuflada", "Audyt plików audio nie powiódł się", it) }
    }

    private suspend fun recoverOne(context: Context, dir: File) {
        val meetingId = dir.name
        val journal = File(dir, "frame.log")
        val meta = RecordingMeta.read(File(dir, "meta.json"))
        val target = RecordingStorage.finalFile(context, meetingId)

        if (!journal.isFile || journal.length() <= 0L) {
            // Plik mógł powstać, ale proces padł przed wpisem do bazy.
            val saved = if (meta != null && meta.durationMs > 0L &&
                RecordingStorage.looksLikeMp4(target) && target.length() > 0L
            ) {
                persistRecovered(
                    context, meetingId, meta, target, target.length(),
                    meta.durationMs, interrupted = true
                )
            } else {
                true
            }
            RecLog.event(
                "recover.emptyJournal",
                "id=$meetingId meta=${meta != null} target=${target.length()} saved=$saved"
            )
            if (saved) dir.deleteRecursively()
            return
        }

        val scan = JournalReader.truncateIncompleteTail(journal)
        if (scan.frameCount <= 0L) {
            val saved = if (meta != null && meta.durationMs > 0L &&
                RecordingStorage.looksLikeMp4(target) && target.length() > 0L
            ) {
                persistRecovered(
                    context, meetingId, meta, target, target.length(),
                    meta.durationMs, interrupted = true
                )
            } else {
                true
            }
            if (saved) dir.deleteRecursively()
            return
        }

        val settings = ServiceLocator.settings
        val sampleRate = scan.sampleRate.takeIf { it > 0 }
            ?: meta?.sampleRate?.takeIf { it > 0 }
            ?: 48_000
        val channels = scan.channels.takeIf { it > 0 }
            ?: meta?.channels?.takeIf { it > 0 }
            ?: 1
        val frameDurationMs = durationFromFrames(scan.frameCount, sampleRate)
        val startedAtUtcMs = meta?.startedAtUtcMs?.takeIf { it > 0L }
            ?: (journal.lastModified() - frameDurationMs).coerceAtLeast(0L)
        val zoneId = meta?.zoneId?.takeIf { it.isNotBlank() }
            ?: ZoneId.systemDefault().id

        val effectiveMeta = RecordingMeta(
            meetingId = meetingId,
            sampleRate = sampleRate,
            channels = channels,
            bitRate = meta?.bitRate ?: 64_000,
            mime = meta?.mime ?: MediaFormat.MIMETYPE_AUDIO_AAC,
            aacProfile = scan.objectType,
            startedAtUtcMs = startedAtUtcMs,
            zoneId = zoneId,
            frameCount = scan.frameCount,
            durationMs = frameDurationMs,
            csd0 = meta?.csd0 ?: Adts.audioSpecificConfig(sampleRate, channels),
            accountId = meta?.accountId ?: settings.accountId,
            rootFolderId = meta?.rootFolderId ?: settings.rootFolderId,
            completed = true
        )

        val muxed = RecordingMuxer.mux(context, meetingId, effectiveMeta, journal)
        RecLog.event(
            "recover.mux",
            "id=$meetingId ok=${muxed.ok} frames=${muxed.frameCount} size=${muxed.sizeBytes} err=${muxed.error ?: "-"}"
        )
        if (!muxed.ok) {
            Log.e("Szuflada", "Odzysk $meetingId: ${muxed.error}")
            return // dziennik zostaje; następne uruchomienie ponowi próbę
        }

        val saved = persistRecovered(
            context = context,
            meetingId = meetingId,
            meta = effectiveMeta,
            target = target,
            sizeBytes = muxed.sizeBytes,
            durationMs = muxed.durationMs,
            interrupted = true
        )
        RecLog.event("recover.persist", "id=$meetingId ok=$saved")
        if (!saved) return

        // Dopiero po potwierdzonym wpisie w Room usuwamy źródło odzysku.
        RecLog.event("recover.sessionDelete", "id=$meetingId")
        dir.deleteRecursively()
        RecordingRuntime.markRecovered(meetingId)
        Log.i("Szuflada", "Odzyskano przerwane nagranie $meetingId (${muxed.durationMs} ms)")
    }

    private suspend fun persistRecovered(
        context: Context,
        meetingId: String,
        meta: RecordingMeta,
        target: File,
        sizeBytes: Long,
        durationMs: Long,
        interrupted: Boolean
    ): Boolean {
        return try {
            if (!ServiceLocator.requireInitialized()) ServiceLocator.init(context)
            val db = ServiceLocator.db
            val settings = ServiceLocator.settings

            val startUtcMs = if (meta.startedAtUtcMs > 0L) {
                meta.startedAtUtcMs
            } else {
                (System.currentTimeMillis() - durationMs).coerceAtLeast(0L)
            }
            val zone = meta.zoneId.ifBlank { ZoneId.systemDefault().id }
            val duration = durationMs.coerceAtLeast(1L)
            val endUtcMs = startUtcMs + duration
            val localStartDate = runCatching {
                Instant.ofEpochMilli(startUtcMs).atZone(ZoneId.of(zone)).toLocalDate().toString()
            }.getOrElse {
                Instant.ofEpochMilli(startUtcMs)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                    .toString()
            }
            val now = System.currentTimeMillis()

            db.withTransaction {
                val existing = db.meetingDao().byId(meetingId)
                if (existing == null) {
                    db.meetingDao().upsert(
                        MeetingEntity(
                            id = meetingId,
                            accountId = meta.accountId ?: settings.accountId,
                            rootFolderId = meta.rootFolderId ?: settings.rootFolderId,
                            startUtcMs = startUtcMs,
                            endUtcMs = endUtcMs,
                            zoneId = zone,
                            localStartDate = localStartDate,
                            durationMs = duration,
                            topic = null,
                            topicMode = TopicMode.NONE.name,
                            interrupted = interrupted,
                            createdAt = now,
                            updatedAt = now,
                            baseName = null,
                            dayFolderId = null,
                            summaryFileId = null
                        )
                    )
                } else if (existing.durationMs <= 0L || existing.endUtcMs <= existing.startUtcMs) {
                    db.meetingDao().update(
                        existing.copy(
                            startUtcMs = startUtcMs,
                            endUtcMs = endUtcMs,
                            durationMs = duration,
                            interrupted = existing.interrupted || interrupted,
                            updatedAt = now
                        )
                    )
                }

                val file = db.fileDao().one(meetingId, FileRole.AUDIO.name)
                if (file == null) {
                    db.fileDao().upsert(
                        MeetingFileEntity(
                            meetingId = meetingId,
                            role = FileRole.AUDIO.name,
                            driveFileId = null,
                            parentId = null,
                            version = null,
                            sizeBytes = sizeBytes,
                            sha256 = null,
                            localPath = target.absolutePath,
                            nameMode = NameMode.INHERIT.name,
                            displayName = null,
                            linkedAt = now,
                            verifiedAt = null,
                            origin = "RECORDED",
                            absent = false
                        )
                    )
                } else if (file.localPath.isNullOrBlank()) {
                    db.fileDao().upsert(
                        file.copy(
                            localPath = target.absolutePath,
                            sizeBytes = sizeBytes,
                            absent = false,
                            origin = file.origin.ifBlank { "RECORDED" }
                        )
                    )
                }
            }
            true
        } catch (t: Throwable) {
            Log.e("Szuflada", "Odzysk: zapis spotkania $meetingId nie powiódł się", t)
            false
        }
    }

    private fun durationFromFrames(frameCount: Long, sampleRate: Int): Long {
        if (sampleRate <= 0) return 0L
        return (frameCount * Adts.SAMPLES_PER_FRAME * 1000L / sampleRate).coerceAtLeast(1L)
    }

    /** Usuwa porzucone pliki tymczasowe, dla których nie ma już dziennika. */
    private fun cleanupOrphanTemps(context: Context) {
        val spots = RecordingStorage.spotsDir(context)
        spots.listFiles()?.forEach { file ->
            if (file.name.endsWith(".m4a.tmp")) {
                val id = file.name.removeSuffix(".m4a.tmp")
                val journal = RecordingStorage.journalFile(context, id)
                if (!journal.isFile) {
                    runCatching { file.delete() }
                }
            }
        }
    }
}
