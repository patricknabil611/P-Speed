# P Speed APKs

This folder always keeps **only the latest** versioned APK (`P Speed <versionName>.apk`), currently **`P Speed 26.06.26.5.apk`** (version defined in `version.properties`).

## Commands

- Build the latest version into `APKs/` (automatically removes any older `.apk` files):
  ```bash
  ./gradlew :app:exportVersionedApk
  ```
- Bump the version number (`26.06.26.5` -> `26.06.26.6`) and export the new latest APK:
  ```bash
  ./gradlew :app:bumpVersion
  ./gradlew :app:exportVersionedApk
  ```
