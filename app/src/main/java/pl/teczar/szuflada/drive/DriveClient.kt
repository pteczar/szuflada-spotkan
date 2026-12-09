package pl.teczar.szuflada.drive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/** Źródło tokenu dostępu. Implementuje je [DriveAuth]. */
interface DriveTokenSource {
    /** Zwraca ważny token; przy `forceRefresh` wymusza odświeżenie. */
    suspend fun token(forceRefresh: Boolean = false): String
}

/**
 * Klient Drive API v3 na OkHttp i org.json — bez google-api-client i bez GMS.
 * Wszystkie metody są zawieszalne i wykonują wejście/wyjście poza wątkiem UI.
 *
 * Wymagane nagłówki i parametry (`supportsAllDrives`, `includeItemsFromAllDrives`)
 * są ustawiane zawsze, żeby działały też dyski współdzielone.
 */
class DriveClient(
    private val http: OkHttpClient,
    private val tokens: DriveTokenSource,
    private val apiBase: String = "https://www.googleapis.com/drive/v3",
    private val uploadBase: String = "https://www.googleapis.com/upload/drive/v3"
) {

    private val jsonMedia = "application/json; charset=UTF-8".toMediaType()

    /** Osobny klient bez automatycznych przekierowań — sami obsługujemy 308 i Range. */
    private val mediaHttp: OkHttpClient by lazy {
        http.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }

    // ---------------------------------------------------------------- odczyt

    suspend fun listFiles(
        query: String,
        pageToken: String? = null,
        pageSize: Int = 100,
        orderBy: String? = null,
        fields: String = LIST_FIELDS,
        includeItemsFromAllDrives: Boolean = true,
        supportsAllDrives: Boolean = true,
        spaces: String = "drive"
    ): DrivePage {
        val url = "$apiBase/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("pageSize", pageSize.coerceIn(1, 1000).toString())
            .addQueryParameter("fields", fields)
            .addQueryParameter("includeItemsFromAllDrives", includeItemsFromAllDrives.toString())
            .addQueryParameter("supportsAllDrives", supportsAllDrives.toString())
            .addQueryParameter("spaces", spaces)
            .apply {
                if (!pageToken.isNullOrBlank()) addQueryParameter("pageToken", pageToken)
                if (!orderBy.isNullOrBlank()) addQueryParameter("orderBy", orderBy)
            }
            .build()
        val json = executeJson { token -> authorizedGet(url.toString(), token) }
        return DrivePage(
            files = DriveJson.files(json),
            nextPageToken = json.strOrNull("nextPageToken")
        )
    }

    /** Wszystkie strony wyniku. Rzuca [DriveException], gdy strona się nie uda. */
    suspend fun listAll(
        query: String,
        pageSize: Int = 200,
        maxPages: Int = 40,
        orderBy: String? = null,
        // Dokumenty stanu leżą w `appDataFolder`, a nie w przestrzeni `drive`.
        // Bez tego parametru zapytanie o `'appDataFolder' in parents` zawsze zwraca zero.
        spaces: String = "drive"
    ): DrivePage {
        val all = ArrayList<DriveFile>()
        var token: String? = null
        var pages = 0
        do {
            val page = listFiles(query, token, pageSize, orderBy, spaces = spaces)
            all += page.files
            pages++
            token = page.nextPageToken
        } while (token != null && pages < maxPages)
        return DrivePage(all, token)
    }

    suspend fun getFile(id: String, fields: String = FILE_FIELDS): DriveFile {
        val url = "$apiBase/files/$id".toHttpUrl().newBuilder()
            .addQueryParameter("fields", fields)
            .addQueryParameter("supportsAllDrives", "true")
            .build()
        val response = executeJsonResponse { token -> authorizedGet(url.toString(), token) }
        val parsed = DriveJson.file(response.json)
        return parsed.copy(etag = response.etag)
    }

    suspend fun generateIds(count: Int = 1): List<String> {
        val url = "$apiBase/files/generateIds".toHttpUrl().newBuilder()
            .addQueryParameter("count", count.coerceIn(1, 1000).toString())
            .addQueryParameter("space", "drive")
            .addQueryParameter("type", "files")
            .build()
        val json = executeJson { token -> authorizedGet(url.toString(), token) }
        val ids = json.optJSONArray("ids") ?: return emptyList()
        return (0 until ids.length()).mapNotNull { ids.optString(it, "").takeIf(String::isNotBlank) }
    }

    suspend fun about(): DriveAccount {
        val url = "$apiBase/about".toHttpUrl().newBuilder()
            .addQueryParameter(
                "fields",
                "user(emailAddress,displayName,permissionId),storageQuota(limit,usage,driveUsage,trashUsage)"
            )
            .build()
        val json = executeJson { token -> authorizedGet(url.toString(), token) }
        return DriveJson.account(json)
    }

    /** Strumień zawartości pliku z nagłówkiem Range. Obsługuje przekierowanie 308. */
    suspend fun openMediaStream(fileId: String, rangeStart: Long = 0L): InputStream {
        var url = "$apiBase/files/$fileId".toHttpUrl().newBuilder()
            .addQueryParameter("alt", "media")
            .addQueryParameter("supportsAllDrives", "true")
            .build()
            .toString()
        var authorization: String? = "Bearer ${tokens.token()}"
        var range = rangeStart.coerceAtLeast(0L)
        var redirects = 0
        var authRetries = 0
        var restartedFromZero = false
        while (redirects <= MAX_REDIRECTS) {
            val builder = Request.Builder().url(url).get()
            if (range > 0) builder.header("Range", "bytes=$range-")
            authorization?.let { builder.header("Authorization", it) }
            val response = try {
                withContext(Dispatchers.IO) { mediaHttp.newCall(builder.build()).execute() }
            } catch (io: IOException) {
                throw DriveErrors.network(io)
            }
            when {
                response.code == 301 || response.code == 302 || response.code == 303 ||
                    response.code == 307 || response.code == 308 -> {
                    val location = response.header("Location")
                    response.close()
                    if (location.isNullOrBlank()) {
                        throw DriveException.Other(response.code, "Dysk przekierował odczyt, ale nie podał adresu.")
                    }
                    url = location
                    // Podpisany adres przekierowania nie potrzebuje naszego nagłówka.
                    authorization = null
                    redirects++
                }

                response.isSuccessful -> return ResponseInputStream(response)

                response.code == 416 -> {
                    response.close()
                    if (range > 0 && !restartedFromZero) {
                        range = 0
                        restartedFromZero = true
                    } else {
                        throw DriveErrors.fromHttp(416, null)
                    }
                }

                response.code == 401 && authRetries == 0 -> {
                    response.close()
                    authRetries++
                    authorization = "Bearer ${tokens.token(forceRefresh = true)}"
                }

                else -> {
                    val text = runCatching { response.body?.string() }.getOrNull().orEmpty()
                    val error = DriveErrors.fromHttp(response.code, text, response.header("Retry-After"))
                    response.close()
                    throw error
                }
            }
        }
        throw DriveException.Other(null, "Nie udało się otworzyć strumienia nagrania z Dysku.")
    }

    /** SHA-256 treści pliku na Dysku, liczone przy ponownym odczycie strumienia. */
    suspend fun sha256Of(fileId: String): String =
        openMediaStream(fileId, 0L).use { DriveDigest.sha256(it) }

    /** Pobiera plik na dysk lokalny i zwraca rozmiar oraz SHA-256 treści. */
    suspend fun downloadTo(fileId: String, target: File, expectedSize: Long? = null): Pair<Long, String> {
        val copied = openMediaStream(fileId, 0L).use { input ->
            DriveDigest.copyAndHash(input, target)
        }
        // Wymuszamy zapis na dysk przed atomową podmianą nazwy.
        runCatching { FileOutputStream(target, true).use { it.fd.sync() } }
        val total = copied.first
        val sha = copied.second
        if (expectedSize != null && total != expectedSize) {
            throw DriveException.Other(
                null,
                "Pobrany plik ma $total B, a na Dysku było $expectedSize B. Spróbuj ponownie."
            )
        }
        return total to sha
    }

    // ---------------------------------------------------------------- zapis

    suspend fun createFolder(name: String, parentId: String): DriveFile {
        val metadata = JSONObject()
            .put("name", name)
            .put("mimeType", DriveMime.FOLDER)
            .put("parents", org.json.JSONArray().put(parentId))
        return createMetadataOnly(metadata)
    }

    suspend fun createMetadataOnly(metadata: JSONObject): DriveFile {
        val url = "$apiBase/files".toHttpUrl().newBuilder()
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("fields", FILE_FIELDS)
            .build()
        val json = executeJson { token ->
            Request.Builder()
                .url(url.toString())
                .header("Authorization", "Bearer $token")
                .post(metadata.toString().toRequestBody(jsonMedia))
                .build()
        }
        return DriveJson.file(json)
    }

    /** Tworzy plik z małą zawartością (JSON stanu spotkania) w jednym żądaniu. */
    suspend fun createFileWithContent(
        metadata: JSONObject,
        mimeType: String,
        content: ByteArray
    ): DriveFile {
        val url = "$uploadBase/files".toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "multipart")
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("fields", FILE_FIELDS)
            .build()
        val body = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toString().toRequestBody(jsonMedia))
            .addPart(content.toRequestBody(mimeType.toMediaType()))
            .build()
        val json = executeJson { token ->
            Request.Builder()
                .url(url.toString())
                .header("Authorization", "Bearer $token")
                .post(body)
                .build()
        }
        return DriveJson.file(json)
    }

    /**
     * Rozpoczyna wysyłkę wznawialną i zwraca adres sesji. Identyfikator pliku
     * jest przydzielony wcześniej przez [generateIds] i zapisany lokalnie.
     */
    suspend fun startResumableUpload(
        metadata: JSONObject,
        mimeType: String,
        totalBytes: Long
    ): String {
        val url = "$uploadBase/files".toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "resumable")
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("fields", FILE_FIELDS)
            .build()
        var refreshed = false
        while (true) {
            val token = tokens.token(forceRefresh = refreshed)
            val request = Request.Builder()
                .url(url.toString())
                .header("Authorization", "Bearer $token")
                .header("X-Upload-Content-Type", mimeType)
                .header("X-Upload-Content-Length", totalBytes.toString())
                .post(metadata.toString().toRequestBody(jsonMedia))
                .build()
            val response = try {
                withContext(Dispatchers.IO) { http.newCall(request).execute() }
            } catch (io: IOException) {
                throw DriveErrors.network(io)
            }
            response.use {
                val text = it.body?.string().orEmpty()
                if (it.isSuccessful) {
                    return it.header("Location") ?: throw DriveException.Other(
                        it.code,
                        "Dysk nie zwrócił adresu sesji wysyłki. Spróbuj ponownie."
                    )
                }
                val error = DriveErrors.fromHttp(it.code, text, it.header("Retry-After"))
                if (error is DriveException.Auth && !refreshed) refreshed = true else throw error
            }
        }
    }

    /** Wysyła kolejny fragment pliku. Zakres jest wielokrotnością 256 KB (poza ostatnim). */
    suspend fun uploadChunk(
        sessionUri: String,
        source: File,
        offset: Long,
        chunkSize: Long = DEFAULT_CHUNK
    ): ChunkResult {
        val total = source.length()
        if (offset >= total) return queryUploadStatus(sessionUri, total)
        val end = (offset + chunkSize - 1).coerceAtMost(total - 1)
        val length = end - offset + 1
        val request = Request.Builder()
            .url(sessionUri)
            .header("Content-Range", "bytes $offset-$end/$total")
            .put(FileSliceBody(source, offset, length))
            .build()
        return executeChunk(request, total)
    }

    /** Pyta o stan sesji po przerwaniu (PUT z pustym zakresem). */
    suspend fun queryUploadStatus(sessionUri: String, totalBytes: Long): ChunkResult {
        val request = Request.Builder()
            .url(sessionUri)
            .header("Content-Range", "bytes */$totalBytes")
            .put(EMPTY_BODY)
            .build()
        return executeChunk(request, totalBytes)
    }

    private suspend fun executeChunk(request: Request, totalBytes: Long): ChunkResult {
        val response = try {
            withContext(Dispatchers.IO) { http.newCall(request).execute() }
        } catch (io: IOException) {
            throw DriveErrors.network(io)
        }
        response.use {
            val text = it.body?.string().orEmpty()
            if (it.code == 308) {
                val next = parseRangeEnd(it.header("Range"))?.plus(1) ?: 0L
                return ChunkResult.Incomplete(next.coerceIn(0L, totalBytes))
            }
            if (it.isSuccessful) {
                val json = try {
                    JSONObject(text)
                } catch (e: JSONException) {
                    throw DriveErrors.malformed(it.code, e)
                }
                return ChunkResult.Complete(DriveJson.file(json))
            }
            throw DriveErrors.fromHttp(it.code, text, it.header("Retry-After"))
        }
    }

    private fun parseRangeEnd(header: String?): Long? {
        val value = header?.trim().orEmpty()
        if (value.isEmpty()) return null
        val dash = value.lastIndexOf('-')
        if (dash < 0) return null
        return value.substring(dash + 1).trim().toLongOrNull()
    }

    suspend fun updateFile(
        id: String,
        body: JSONObject,
        addParents: List<String>? = null,
        removeParents: List<String>? = null,
        ifMatchEtag: String? = null,
        fields: String = FILE_FIELDS
    ): DriveFile {
        val url = "$apiBase/files/$id".toHttpUrl().newBuilder()
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("fields", fields)
            .apply {
                if (!addParents.isNullOrEmpty()) addQueryParameter("addParents", addParents.joinToString(","))
                if (!removeParents.isNullOrEmpty()) addQueryParameter("removeParents", removeParents.joinToString(","))
            }
            .build()
        val json = executeJson { token ->
            val builder = Request.Builder()
                .url(url.toString())
                .header("Authorization", "Bearer $token")
                .patch(body.toString().toRequestBody(jsonMedia))
            ifMatchEtag?.takeIf { it.isNotBlank() }?.let { builder.header("If-Match", it) }
            builder.build()
        }
        return DriveJson.file(json)
    }

    /**
     * Podmienia **treść** pliku. Zwykły `files.update` z JSON-em zmienia tylko metadane —
     * treść idzie przez `uploadType=media`. Bez tego stan spotkania nigdy się nie zmieniał,
     * choć zapis wyglądał na udany (numer wersji stał w miejscu).
     */
    suspend fun updateContent(
        id: String,
        body: String,
        ifMatchEtag: String? = null,
        fields: String = FILE_FIELDS
    ): DriveFile {
        val url = "$uploadBase/files/$id".toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "media")
            .addQueryParameter("supportsAllDrives", "true")
            .addQueryParameter("fields", fields)
            .build()
        val json = executeJson { token ->
            val builder = Request.Builder()
                .url(url.toString())
                .header("Authorization", "Bearer $token")
                .patch(body.toRequestBody(jsonMedia))
            ifMatchEtag?.takeIf { it.isNotBlank() }?.let { builder.header("If-Match", it) }
            builder.build()
        }
        return DriveJson.file(json)
    }

    /** Przenosi plik między folderami jednym wywołaniem (addParents + removeParents). */
    suspend fun moveFile(
        id: String,
        fromParents: List<String>,
        toParent: String
    ): DriveFile = updateFile(
        id,
        JSONObject(),
        addParents = listOf(toParent),
        removeParents = fromParents,
        fields = "id,name,parents"
    )

    /** Przenosi plik do kosza (nie usuwa trwale). */
    suspend fun trashFile(id: String): DriveFile =
        updateFile(id, JSONObject().put("trashed", true), fields = "id,trashed,name")

    suspend fun rename(id: String, name: String): DriveFile =
        updateFile(id, JSONObject().put("name", name), fields = "id,name,parents,version,trashed")

    // ---------------------------------------------------------------- transport

    private suspend fun executeJson(build: (String) -> Request): JSONObject =
        executeJsonResponse(build).json

    private suspend fun executeJsonResponse(build: (String) -> Request): DriveJsonResponse {
        var refreshed = false
        while (true) {
            val token = tokens.token(forceRefresh = refreshed)
            val response = try {
                withContext(Dispatchers.IO) { http.newCall(build(token)).execute() }
            } catch (io: IOException) {
                throw DriveErrors.network(io)
            }
            response.use {
                val text = it.body?.string().orEmpty()
                if (it.isSuccessful) {
                    val json = if (text.isBlank()) JSONObject() else try {
                        JSONObject(text)
                    } catch (e: JSONException) {
                        throw DriveErrors.malformed(it.code, e)
                    }
                    return DriveJsonResponse(json, it.header("ETag"), it.code)
                }
                val error = DriveErrors.fromHttp(it.code, text, it.header("Retry-After"))
                if (error is DriveException.Auth && !refreshed) {
                    refreshed = true
                } else {
                    throw error
                }
            }
        }
    }

    private fun authorizedGet(url: String, token: String): Request =
        Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()

    /** Strumień odpowiedzi, który zamyka także odpowiedź HTTP. */
    private class ResponseInputStream(private val response: Response) : InputStream() {
        private val body = response.body ?: throw IOException("Dysk nie zwrócił zawartości pliku.")
        private val stream: InputStream = body.byteStream()

        override fun read(): Int = stream.read()

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            stream.read(buffer, offset, length)

        override fun available(): Int = runCatching { stream.available() }.getOrDefault(0)

        override fun close() {
            runCatching { stream.close() }
            response.close()
        }
    }

    /** Fragment pliku jako treść żądania — nie wczytuje całego nagrania do pamięci. */
    private class FileSliceBody(
        private val file: File,
        private val offset: Long,
        private val length: Long
    ) : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()

        override fun contentLength(): Long = length

        override fun writeTo(sink: BufferedSink) {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset)
                val buffer = ByteArray(64 * 1024)
                var remaining = length
                while (remaining > 0) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = raf.read(buffer, 0, toRead)
                    if (read <= 0) throw IOException("Nie udało się odczytać fragmentu pliku do wysyłki.")
                    sink.write(buffer, 0, read)
                    remaining -= read
                }
            }
        }
    }

    companion object {
        const val FILE_FIELDS: String =
            "id,name,mimeType,parents,size,version,modifiedTime,createdTime,trashed," +
                "md5Checksum,viewedByMeTime,capabilities/canAddChildren,capabilities/canEdit," +
                "appProperties"

        const val LIST_FIELDS: String = "nextPageToken,files($FILE_FIELDS)"

        /** 8 × 256 KB — bezpieczna wielokrotność wymagana przez wysyłkę wznawialną. */
        const val DEFAULT_CHUNK: Long = 2L * 1024L * 1024L

        private const val MAX_REDIRECTS = 5
        private val EMPTY_BODY: RequestBody = ByteArray(0).toRequestBody(null)
    }
}
