<div align="center">

<img src="design/logo.svg" width="96" alt="Dabir logo">

# Dabir

**An AI assistant for Android, in Persian and English: tasks, reminders and follow-ups by voice or text.**

[فارسی](README.fa.md) · English

[![CI](https://github.com/Amirabbasjadidi/Dabir/actions/workflows/ci.yml/badge.svg)](https://github.com/Amirabbasjadidi/Dabir/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Amirabbasjadidi/Dabir?sort=semver)](https://github.com/Amirabbasjadidi/Dabir/releases/latest)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)

</div>

Dabir keeps your task list on the phone and lets you manage it the way you would with a person: *"Remind me tomorrow at 3 to call Mr. Sadri"*, *"Move everything from today to Saturday"*, *"What's left
for this week?"*. It works fully in Persian (with the Jalali calendar) and in English (with the Gregorian calendar).

There is no server and no account. Dabir talks directly to any OpenAI-compatible API you choose (for example
AvalAI), with your own key. Without a key, the task list, reminders and reports still work offline.

## Screenshots

| Light | Dark |
|:---:|:---:|
| <img src="docs/screenshots/home-en-light.png" width="260" alt="Today's tasks, light theme"> | <img src="docs/screenshots/home-en-dark.png" width="260" alt="Today's tasks, dark theme"> |
| <img src="docs/screenshots/home-fa-light.png" width="260" alt="Today's tasks in Persian, light theme"> | <img src="docs/screenshots/report-en-dark.png" width="260" alt="Weekly report, dark theme"> |
| <img src="docs/screenshots/settings-en-light.png" width="260" alt="Settings: language, calendar, first weekday and categories"> | <img src="docs/screenshots/settings-fa-dark.png" width="260" alt="Settings in Persian, dark theme"> |

## Features

- **Talk to it.** Tap the mic for a full-screen voice chat: just speak, Dabir answers aloud and keeps listening.
  It asks before changing anything ("Shall I add these three for tomorrow?"), and you answer "yes" or correct it.
  Or type a command. Every change can be undone in one tap.
- **Plan first when it matters.** Changes to several tasks are shown as a plan you can tick and confirm.
- **Reminders that ring on time**, as a notification or as a real alarm with your ringtone and snooze (it rings through Do Not Disturb), several per task (say an hour before and 15 minutes before), including repeating tasks and persistent reminders that keep nagging until done.
- **Select several tasks** (long press) to finish, move, recategorize or delete them together.
- **Follow-ups**: "Check with Mr. Rostami about the quote next Wednesday" becomes a follow-up with a reminder.
- **Morning brief and evening review**, and a **report** with completed work by day and by category, and how much was done on the day, postponed or not done, for today, the week and the month.
- **Think with me**: a separate chat for planning out loud, with a stronger model.
- **Photo chat**: send a photo (a handwritten list, a receipt, anything), say what you want, by typing or by
  voice, and keep talking about it; Dabir asks before adding the tasks.
- **A natural AI voice, or a free offline one**: replies can use an AI voice (ElevenLabs voices such as Aylin and Peyman for Persian, or OpenAI's marin and cedar; you can add any ElevenLabs voice by its link), paid per reply through your AI service. Or use the free offline Piper voice for the app's language (optional 67 MB download).
- **Persian or English interface, Jalali or Gregorian calendar**, your choice of first weekday, and your own categories; light and dark themes.
- **Backup and restore** to a file, to move everything to a new phone (the AI key is not in the file).
- **New-version notice**: when a new release is out, a notification links to its GitHub page (Dabir never installs anything by itself; you can turn this off).
- **Private by design**: tasks stay on the phone; the API key is encrypted with the Android Keystore and left out
  of backups. Each AI call is logged locally so you can see your usage.

## Install

1. Download `dabir-<version>.apk` from the [latest release](https://github.com/Amirabbasjadidi/Dabir/releases/latest)
   and open it on your phone (allow installing from your browser or file manager when asked).
2. Open **Settings → AI settings**, enter the base URL (default `https://api.avalai.ir/v1`), your API key and the
   model names, then tap **Test connection**.
3. Optional: in **Settings**, download the voice for your language.
4. Follow the **Battery guide** once so your phone does not delay reminders.

Each release lists the APK's SHA-256 and the signing certificate fingerprint:
`92:13:71:02:F2:9F:3E:10:FB:71:81:12:96:C8:65:DA:6C:E9:A5:F0:CC:34:A5:BB:12:68:3E:43:B3:28:37:B0`.

## Build from source

Requirements: JDK 17+ and the Android SDK (platform 37).

```sh
cd android
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is in `android/app/build/outputs/apk/debug/`. Emulator tests: `./gradlew connectedDebugAndroidTest`.
See [docs/TESTING.md](docs/TESTING.md), [docs/AGENT.md](docs/AGENT.md) and [docs/VOICE.md](docs/VOICE.md).

## License

Copyright (c) 2026 Amirabbasjadidi. Released under the [GNU GPL v3.0](LICENSE).
Third-party components are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
