# Releasing / انتشار نسخه

Every new version must install over the previous one and keep the user's labels.

1. Bump the version in all four places (build_all.sh refuses mismatches):
   `android/version.properties`, `nvda-addon/addon/manifest.ini`, `web-extension/src/manifest.base.json`, and a new entry at the top of `site/releases.json` (with Persian and English notes).
2. Android `versionCode` is computed as major*10000 + minor*100 + patch. It only grows.
3. Never change: Android applicationId `org.hamdel.labels`, NVDA add-on name `hamdelLabels`, Firefox id `hamdel-labels@team-hamdel`, the Chrome `key` in the extension manifest.
4. Sign every APK with the same release key, schemes v1 + v2 + v3 (`tools/sign_apk.sh`).
5. Storage changes on Android: bump `StorageMigrations.CURRENT` and add a migration step. Never drop data; unreadable files are kept and the last good copy is restored.
6. Run `tools/upgrade_check.sh` before publishing. It builds the next patch version and checks same id, same certificate and a higher version code (and does a real `adb install -r` when a device is attached).

۱. نسخه را در هر چهار جا بالا ببرید. ۲. versionCode فقط بالا می‌رود. ۳. شناسه‌ها هرگز عوض نمی‌شوند. ۴. همیشه با همان کلید امضا کنید. ۵. تغییر ذخیره‌سازی فقط با مهاجرت، بدون پاک کردن داده. ۶. پیش از انتشار `tools/upgrade_check.sh` را اجرا کنید.

## In-app updates (since 0.1.1)

- The Android app reads the latest GitHub release of the repository in `project.json` (`repo`).
  To move the project, change `project.json`, run `tools/sync_project_config.py`, rebuild.
- Each release must carry `HamdelLabels-<version>.apk` and `HamdelLabels-<version>.apk.sha256`
  (build_all.sh makes both; the release workflow uploads both and uses `dist/release-notes.md` as the release text, Persian first).
  0.1.1 only looks for these versioned names, so they must stay in every release.
- Since 0.1.2 every release ALSO carries fixed names, so `https://github.com/<repo>/releases/latest/download/<name>` always
  gives the newest file (for the pinned channel post and the website buttons):
  `HamdelLabels.apk`, `HamdelLabels.apk.sha256`, `hamdelLabels.nvda-addon`, `hamdel-labels-web-chrome.zip`, `hamdel-labels-web-firefox.zip`.
  The 0.1.2+ updater accepts either APK name (each only with its own `.sha256`). The full list is in `dist/RELEASE_ASSETS.txt`.
- Release notes live in `docs/release-notes/<version>.md` (Markdown, Persian first, then a line `<!-- english -->` and the
  English part). build_all.sh copies them to `dist/release-notes.md` (the release text) and the APK bundles the same file
  for its "What's new" screen, which reads the release of the installed version (`/releases/tags/v<version>`) first.
- The tag must be `v<version>` (the workflow checks it). The app installs only if the SHA-256 matches,
  the package is org.hamdel.labels, the signing certificate equals the installed app's, and the versionCode is higher.
- Never publish a release as "latest" that is signed with another key: every phone would refuse it.
