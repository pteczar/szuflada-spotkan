# How we work

The repository is private and single-owner, but we run it like a team: board, issues, branches,
pull requests. Not for ceremony, but because a week later nobody remembers why `hiddenAt` was added
to the scan.

## Flow

1. An issue on the board: what is broken or missing, and the evidence (screenshot, log line,
   version number).
2. A branch off `main`: `feat/short-description`, `fix/short-description`, `docs/...`.
3. Code plus a test when the change touches a rule that can be checked without a device.
4. A pull request describing what changed, how it was verified, and what was not verified.
5. Merge only when `./gradlew :app:testReleaseUnitTest` is green and at least one device has been
   tested by hand. The test result goes into the PR, never "should work".

## Commits

One English sentence, no "update" and no "fix". If the commit changes behaviour the user can see,
say so plainly: "Hide entries with no copy + single repair action (1.9.2/197)". The version in
parentheses makes it easy to find the build the change belongs to.

## What never goes in

Keystores, `keystore.properties`, `local.properties`, OAuth tokens, built APKs and watcher logs.
`.gitignore` catches them, but check `git status` before committing anyway.

## Where decisions live

Requirements are in `docs/BRIEF.md`, the working contract in `docs/CONTRACT.md`, and design
decisions in `docs/SYNC-PROTOCOL.md` and `docs/UX-AUDIT-2026-12-09.md`. If code contradicts a
document, the document is the source of truth until we deliberately change it.
