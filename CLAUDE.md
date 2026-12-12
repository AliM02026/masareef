# Notes for Claude

## Release a new version
1. Bump `android:versionCode` (integer, +1) and `android:versionName` in AndroidManifest.xml.
2. Run the parser tests (see README) and `./build.sh` with the project keystore.
3. Copy `build/Masareef.apk` to `releases/Masareef-<versionName>.apk`, update `releases/latest.json` (versionCode, versionName, apk URL, sha256, notes), commit and push to `main`. Installed apps pick it up on next open (checks at most every 6 hours, or Settings > Check for updates).
4. Delete release APKs older than the previous two to keep the repo small.

## Rules
- Code is Java 8 without lambdas (the `dx` dexer), compiled against android-23. Newer APIs only via reflection.
- Keep personal data out of this repository: no names, account or card digits, or real SMS bodies. Personal categorisation rules live only in the user's on-device database.
- The WebView must keep `setBlockNetworkLoads(true)`; only `Updater.java` may use the network, and only for this repository.
