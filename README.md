# AneTIVI (Android App) — v1.1 · Build 17

[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)

Android source code for **AneTIVI** (`app.anipek`), an anime browsing, playback, and tracking app built with native Java, Android WebView assets, offline download support, and Firebase REST sync.

> Looking for the web version? See **[anetivi-web](https://github.com/SynByteZ/anetivi-web)** ([live site](https://anetivi.pages.dev)).

## Features

- Live anime catalogue, search, filtering, and featured carousels
- Native Android player (`PlayerActivity`) with episode & server resolution (`EpisodeResolver`)
- Offline episode downloads (`Offline`) and bundled seed/catalogue data
- Local + Firebase REST account bridge (email/password & Google sign-in via Credential Manager)
- Watchlist, resume progress tracking, and custom WebView UI with bundled fonts and artwork

## Project Structure

```text
app/src/main/java/app/anipek/   # Native Java: MainActivity, PlayerActivity, Catalogue, EpisodeResolver, Offline, Firebase
app/src/main/assets/            # WebView UI (index.html, style.css, app.js, episode.js), fonts, artwork, seed JSON
typescript/                     # Optional partially typed TypeScript port of app.js and episode.js
firebase/                       # Reference Firestore and Realtime Database security rules
tests/                          # Local smoke tests (smoke.cjs + feed.json fixture)
```

## Build for Development

1. Install **JDK 17** and **Android SDK Platform 35**.
2. Open this directory in **Android Studio** and let Gradle sync (requires network access to Google Maven, Maven Central, and Gradle).
3. Select the `app` module and run on **Android 8.0 (API 26) or later**, or build from the command line:
   - **Windows:** `gradlew.bat :app:assembleDebug`
   - **macOS / Linux:** `./gradlew :app:assembleDebug`
4. The debug APK will be generated at `app/build/outputs/apk/debug/app-debug.apk`.

> Use a separate device or emulator if a signed release APK is already installed, as signing keys are excluded from this repository.

## TypeScript Assets (Optional)

The app builds directly from `app/src/main/assets/app.js` and `episode.js`. An optional TypeScript port is in `typescript/`:

```bash
node typescript/build.mjs
```

Requires Node 24. This strips types and replaces the two bundled JavaScript files without running a full type check.

## Tests

Run the local smoke tests (navigation, resume tracking, and simulated server selection using a local fixture):

```bash
node tests/smoke.cjs
```

## Firebase Configuration

`Firebase.java` targets a Firebase project through REST without requiring the Google Services Gradle plugin. No service account or OAuth client secret is included in this repository.

For your own fork or independent deployment:
1. Create a separate Firebase project and enable Email/Password and Google Sign-In.
2. Replace the client API key, OAuth audience, database URLs, and certificate SHA-1 fingerprint in `app/src/main/java/app/anipek/Firebase.java`.
3. Review and deploy the reference rules under `firebase/firestore.rules` and `firebase/database.rules.json`.

## License

Licensed under the **Apache License, Version 2.0**. See [LICENSE](LICENSE) for full details.

Third-party font licenses bundled under `app/src/main/assets/fonts/` (`OFL.txt`, `Outfit-license.txt`) remain under their respective licenses.

> Before public distribution, verify signing keys, Firebase security restrictions, and rights for any third-party content or streams.
