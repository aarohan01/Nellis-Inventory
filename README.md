# Nellis Inventory

Android inventory editor and dashboard. It uses the Google Sheets API for the user-selected inventory workbook. The 1.2.2 baseline refreshes on launch and on foreground return; it preserves open edits and keeps the last snapshot when a refresh fails.

## Build locally

- Use JDK 17, Gradle 8.9, Android SDK 35, and Build Tools 35.0.1.
- Run `gradle :app:assembleDebug` from the repository root. An unconfigured build opens an empty dashboard; it cannot access a Sheet.
- For private Sheets access, set `nellisSheetId` to the workbook ID and `nellisPurchasesGid` to the numeric id of its Purchases tab in your user-level `~/.gradle/gradle.properties`. Do not commit those values. In Google Cloud, enable Sheets and Picker and register an Android OAuth client for the application id and the signing certificate. In the app, use Connect Sheet to grant file-specific access.
- To update the installed release, sign with the same existing release key on the authorized computer, and increase the version code for future releases. Keep the signing material out of GitHub.

## Tests

Run the browser fixture with Node.js and Playwright: install Playwright locally, install its Chromium browser (or set `CHROMIUM` to an installed binary), then run `node tests/ui.cjs`. The fixture mocks the Android bridge. `tests/SheetTest.java` contains a separate Sheets fixture and uses the app's Sheet and BuildConfig classes plus a JVM-compatible org.json implementation.

This repository intentionally excludes private workbook identifiers, inventory snapshots, photos, credentials, and release binaries. The app stores live data locally after connection.
