# What next

The list is short, because most things already work. The order matters: first what blocks normal use, then housekeeping, and at the end the things consciously deferred.

## Now

1. **OAuth outside Testing mode.** The consent screen is in test mode, so an account outside the list gets `403 access_denied`. We need to pass verification or at least add test accounts and know when the refresh token expires (in practice around 7 days).
2. **Unit tests for deletion, re-upload and playback.** 224 tests cover the naming rules, duplicates, seek and synchronisation, but `trashOnRequest`, `reuploadMissingAudio` and `PlaybackController` still have no tests of their own. This is the weakest spot in the suite.
3. **Measuring transcription times for `medium` and `turbo` on this hardware.** We know that `large-v3` on a GTX 1050 needs 7 hours for 47 minutes of audio. We need numbers for the remaining models so that the default setting is a decision, not a matter of faith.

## Next

4. **R8 minification with `-keep` rules** for Gson, Room and Media3. Size gain from 51 MB → 40–45 MB. Deferred because it invalidates the existing acceptance evidence and requires re-running A01–A16.
5. **Sharing a recording from the app** (share intent), so that transcription can be started without looking for the file in Drive.
6. **Replacing four Material icons** with own vectors, for consistency with the rest.
7. **CI: build and tests on push.** For now everything comes from the local machine, so "green" means "green on my machine".

## Consciously deferred

- **macOS** for the transcription pipeline. Windows is enough as long as there is one machine.
- **Trash in the app.** Instead there is `hiddenAt` and the Drive trash. A third trash is a third state to explain to the user.
- **A register of "what is on which device".** Rejected by three models and by common sense.
