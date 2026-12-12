# Masareef

An Android app that reads bank transaction SMS (Banque Saudi Fransi first) and organises spending by month and category. Built for a Huawei Pura 70 running EMUI (Android apps install directly).

- SMS and transactions stay on the phone (SQLite in app-private storage, `allowBackup=false`).
- The only network access is `Updater.java`, which downloads `releases/latest.json` and the APK it names from this repository. Android installs an update only if it is signed with the same key as the installed app.
- UI is `assets/index.html` in a WebView with network loads blocked; Java code is in `src/app/masareef/`.

## Install
Download the newest APK from `releases/`, open it on the phone, allow installing from that source, then allow SMS access in the app. After that, the app offers new versions itself.

## Build
No Gradle needed. On Ubuntu: `apt install android-sdk-platform-23 android-sdk-build-tools dalvik-exchange` and a JDK, then

    KEYSTORE=/path/to/masareef-signing.keystore KSPASS=... ./build.sh

The signing keystore is not in this repository.

## Parser tests
    javac -d /tmp/t src/app/masareef/SmsParser.java test/ParserTest.java && java -cp /tmp/t ParserTest
