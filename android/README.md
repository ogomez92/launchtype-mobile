# Launchtype for Android

A native Android port of the iOS Launchtype app: a keyboard-first launcher
with seven modes (commands, snippets, emoji, timers and stopwatches, alarms,
encrypted vault, Google Calendar), built for screen reader users. Kotlin,
Jetpack Compose, Material 3.

## Building

Requirements: JDK 17 or newer (Android Studio's bundled JDK works), the
Android SDK with platform 36 (`local.properties` points at it).

```
set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
gradlew testDebugUnitTest      # the ported unit tests, JVM only
gradlew connectedDebugAndroidTest   # on-device: native Argon2 agrees with the Kotlin port
```

`LAUNCHTYPE_SLOW=1 gradlew testDebugUnitTest` also runs the Argon2id test
at the shipped 256 MiB cost.

## Data

Everything the desktop app keeps next to its executable lives in the app's
private `Documents` folder: the commands files, `snippets/`, `sounds/`,
`timers.json`, `alarms.json`, `settings.json`, and the `vault/` folder.

The copy in `app/seed/` (personal data, gitignored: put your own desktop data there) is packed into
`seed.zip` at build time and unpacked on first launch, item by item, never over something the user already has.
`settings.json` is shared with the desktop. The only thing this app writes
to it is a Google Calendar setup, and it does so by patching those two keys
into the file as it stands, so every desktop-only key survives.

To move real data in or out, use the Backup menu in the top bar:

- **Export all data** writes a zip of the whole `Documents` folder.
- **Import backup** reads such a zip (or one made by the desktop or iOS
  app, or simply a zip of the desktop's folder). Every recognised JSON file
  is validated before anything is written. Root JSON files that are not
  commands files (`app_shortcuts.json`, `steam_shortcuts.json`,
  `clipboard_history.json`, ...) mean nothing on a phone and are skipped;
  `snippets/placeholders.json` and the sound folders come along.
- **Import vault folder** copies a desktop `vault/` folder in as it is; the
  same master password opens it.

## Ported from the desktop since the first release

- **Google Calendar (`%`)**: the next 30 days of the default calendar, add
  an event (always at 8:00) and rename or move one with Edit. It talks to the
  same Apps Script web app the desktop sets up, so a backup carrying
  `google_calendar_url` and `google_calendar_token` needs no setup here;
  otherwise the setup sheet copies the script and takes the web app URL.
  Days are typed as digits in the order `date_format` chooses (`us`/`eu`).
- **Stopwatches** in timers mode: sound every so many seconds, minutes or
  hours, announcing the title and elapsed time, until stopped.
- **Alert sounds in folders** (`sounds/timers`, `sounds/alarms`,
  `sounds/stopwatch`), chosen per timer, stopwatch and alarm in the editors.
- **`{{query}}` in commands** asks for the words before opening the URL.
- **Snippet variables**: `{{fecha}}`, `{{date}}`, `{{hora}}`, `{{time}}`
  and the names in `snippets/placeholders.json` are filled in; any other
  `{{name}}` is asked for before copying.

## The vault

The format is the desktop app's, byte for byte: `vault/vault.meta` holds a
random vault key wrapped under a master key that Argon2id (256 MiB, 4
passes) stretches from the master password; each entry is an AES-256-GCM
`.enc` file with an `LTV1` magic, a 12-byte nonce, and the entry's uuid as
associated data. Names and shortcuts are inside the ciphertext.

Argon2id runs through `argon2kt` (the reference C implementation behind a
JNI shim) on the device. `crypto/Argon2id.kt` is a pure Kotlin port of the
same function, verified against the RFC 9106 test vector; it is the fallback
if the native library cannot load, and what the JVM tests use. The test
`VaultInteropTest` opens a real vault written by the desktop app.

## Accessibility

- The search field has the keyboard from the moment the app opens, and takes
  it back after every dialog, picker, and activation.
- Typing a trigger character alone (`.` `-` `:` `[` `]` `*`) switches mode,
  and modes are also tabs with native TalkBack semantics.
- Results are plain buttons whose label is exactly what is spoken; Edit and
  Delete are TalkBack custom actions (and a long press for everyone else).
- Narration mirrors the desktop app: the first result plus how many more,
  debounced; exact shortcut hits speak at once; every action confirms itself.
- Sound cues (`type`, `match`, `run`, `copy`, `hide`, `error`, `logo`,
  timer and alarm alerts) play as UI sonification and never duck speech.
- Timers and alarms ring as exact alarms with notifications when the app is
  not on screen, and are spoken by the app itself when it is.
