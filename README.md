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
- **Full-screen chat.** The expand button in the command bar opens the same conversation full screen, with its
  history, Undo on every change and the mic for voice; close it and the command bar carries on where you left off.
- **Plan first when it matters.** Changes to several tasks are shown as a plan you can tick and confirm.
- **Reminders that ring on time**, as a notification or as a real alarm with your ringtone and snooze (it rings through Do Not Disturb), several per task (say an hour before and 15 minutes before), including repeating tasks and persistent reminders that keep nagging until done.
- **Select several tasks** (long press) to finish, move, recategorize or delete them together.
- **Follow-ups**: "Check with Mr. Rostami about the quote next Wednesday" becomes a follow-up with a reminder.
- **Morning brief and evening review**, and a **report** with completed work by day and by category, and how much was done on the day, postponed or not done, for today, the week and the month.
- **Think with me**: a separate chat for planning out loud, with a stronger model.
- **Photo chat**: send a photo (a handwritten list, a receipt, anything), say what you want, by typing or by
  voice, and keep talking about it; Dabir asks before adding the tasks.
- **Your choice of voice engine** for spoken replies: Gemini (default), OpenAI audio, ElevenLabs, Microsoft Edge (free),
  Iranian services, any HTTP service of your own, or the free offline Piper voice. If an engine fails, the reply
  is read with Piper instead. See [Voice engines](#voice-engines).
- **Persian or English interface, Jalali or Gregorian calendar**, your choice of first weekday, and your own categories; light and dark themes.
- **Backup and restore** to a file, to move everything to a new phone (the AI key is not in the file).
- **New-version notice**: when a new release is out, a notification links to its GitHub page (Dabir never installs anything by itself; you can turn this off).
- **Private by design**: tasks stay on the phone; the API key is encrypted with the Android Keystore and left out
  of backups. Each AI call is logged locally so you can see your usage.
- **About and support** at the bottom of Settings: the project on GitHub, the support site and the app version.

## Voice engines

Choose in **Settings → AI settings → Voice of replies**. Each engine has its own voices and a **Test voice** button.

| Engine | Good | Not so good |
|---|---|---|
| **Gemini** via AvalAI (default; `gemini-3.8-flash-lite-tts` or `gemini-3.8-flash-tts`) | Cheap; Persian and English; 30 voices | Needs your AI key; low request limits on new accounts |
| **OpenAI audio** via AvalAI (`gpt-audio-1.5`) | Natural; Marin and Cedar read Persian well | Costs more than Gemini; `gpt-audio-1.5` needs a higher account tier |
| **ElevenLabs** via AvalAI | Highest quality; add any voice by its link | Very expensive |
| **Edge** (Microsoft read-aloud) | Free, no key; Persian Dilara and Farid, several English voices | Unofficial: may stop working at any time |
| **Iranian services** | Persian voices from Iranian companies, rial pricing | Each needs its own account and API key |
| **tiny-ava** (offline) | Free, offline, light (40 MB); Persian voices Parisa and Mana, English voice Maya | Small model: less natural than the AI voices |
| **Piper** (offline) | Free, works without internet, private; two Persian voices (Ganji, the default, and Amir from pertts) | The Persian voices sound flat; 67 MB per Persian voice, 36 MB (English) |

Replies are read **sentence by sentence**: the first sentence starts playing as soon as it is ready, while the next two
are made in the background, so the voice starts soon after the text appears. Stopping playback cancels the requests
still running, so no credit is spent on sentences you will not hear.

When the chosen engine fails for a sentence (an error, out of credit, a timeout), that sentence is read on the phone
with Piper or tiny-ava (you choose which comes first; then the phone's own voice), with a small note. Emoji are never
read aloud.

Foreign voices (Gemini, OpenAI, ElevenLabs, Edge) are shown by their own names in both languages, with a short
description in the app's language, such as "Marin, female, warm". Iranian services and tiny-ava keep their own names.

### Offline voices

Both are downloaded on request (Settings → AI settings → Offline voice), with progress, and can be deleted, saved to a
file or imported from one. Each has a **Test voice** button.

- **tiny-ava**: offline, free, light; Persian and English. Voices: **Parisa** and **Mana** (Persian), **Maya**
  (English). About 40 MB. Powered by tiny-ava (Mehdi Allahyari / OncillaAI):
  [model](https://huggingface.co/mehdi-hf/tiny-ava), CC BY 4.0. Its Persian phonemiser is
  [persian-g2p-tiny](https://huggingface.co/mehdi-hf/persian-g2p-tiny) (MIT), and the text preparation is ported from
  the author's app ([mallahyari/tiny-ava](https://github.com/mallahyari/tiny-ava), Apache-2.0).
- **Diacritics (اعراب) with tiny-ava:** while tiny-ava reads the replies, the AI is asked to put short-vowel marks
  (fatha, kasra, damma, shadda) on words that could be misread: words with several readings, the ezafe kasra and names.
  The voice gets the marked text, so it pronounces them right; the chat shows the text without marks. This is part of
  the same request (no extra cost), and nothing changes with any other engine.
- **Piper**: two Persian voices to choose from, **Ganji** (the default) and **Amir** from
  [datacula/pertts](https://huggingface.co/datacula/pertts) (MIT; trained on a CC0 dataset), and an English voice. About
  67 MB per Persian voice and 36 MB for English.

**Why not Pocket-TTS?** It was planned for on-device Persian. It was dropped: the only Persian model is licensed for
non-commercial use only, which does not fit an app released under the GPL, and it needs its own runtime of about 150 MB.
tiny-ava does the same job in about 40 MB under CC BY 4.0.

### Iranian services

Iranian TTS integrations verified against official docs as of 2026-12-20. Each needs its own API key, entered under
the service and kept encrypted on the phone:

- **Avasho** (Part AI, on Vira / iSahab), 14 voices: [docs](https://api.ivira.ai/partai/avasho)
- **Ariana** (Asr Gooyesh Pardaz), 3 voices: [docs](https://farsireader.com/connection/)
- **Talkbot**, 4 voices: [docs](https://talkbot.ir/TTS-v2-api)

Other services were left out because they had no public API docs, needed a sales meeting, offered only
speech-to-text, or had contradictory docs.

**Custom** works with any HTTP text-to-speech service. Set:
- the URL and method;
- the key's header name and format (for example `Authorization` and `Bearer {key}`);
- a JSON body template with `{text}` and `{voice}`;
- what the answer is: raw audio, base64 in a JSON field, or a link in a JSON field (give the field path, such as `data.audio`).

### Audio cache, usage and cost

- Spoken sentences are kept in a cache on the phone, one by one (50 MB by default, adjustable, with a **Clear cache**
  button). A sentence said before in the same voice, such as "Done", plays from the cache at no cost.
- The cache can be turned off, and engines can be left out of it. Piper and tiny-ava are left out by default: they make
  audio instantly, so caching them gains nothing.
- AI settings shows, per engine, the characters and minutes spoken in the last 30 days; for engines that use the
  cache, also how many sentences came from it.
- Paid engines (Gemini, OpenAI audio, ElevenLabs, the Iranian services, Custom) have a price field: enter the price in
  toman (per 1000 characters or per minute) to see an estimated cost. Free engines (Piper, tiny-ava, Edge) are marked
  **Free** and have no price field.

## Speech to text

Choose the model in AI settings:
- **gpt-4o-mini-transcribe** (default): fast and cheap, for Persian and English.
- **gpt-4o-transcribe**: more accurate, costs more.
- **groq.whisper-large-v3-turbo**: Whisper on Groq, fast and cheap.
- **scribe_v2** (ElevenLabs Scribe): accurate, costs more.

**Test speech-to-text model** sends a short recording to the chosen model and shows what it heard, or the error. The
recording is a sentence spoken by tiny-ava when it is downloaded, otherwise a second of silence. A model the service
does not take for speech-to-text gets a clear message: choose another model from the list. If you had gpt-transcribe
or scribe_v3 (offered in 1.7.0–1.8.0, but not accepted by AvalAI's speech-to-text endpoint), it switches to the default
on update.

## Debug mode

**Settings → Troubleshooting → Debug mode** turns itself off after 24 hours. While it is on:
- AI calls that fail (or all calls, if you choose) are kept: the time, the kind, the model, the endpoint, the HTTP
  status, the service's full error text, how long it took, and the number of characters.
- The service's error text also appears next to error messages.

API keys, auth headers and audio are never recorded, and the log keeps the last 500 entries. The **Debug log**
screen filters entries, copies them, or saves and shares them as `.txt` or `.json`.

Separately, a 429 answer always shows "Out of credit or request limit reached". After any error, voice mode waits
before listening again.

## Install

1. Download `dabir-<version>.apk` from the [latest release](https://github.com/Amirabbasjadidi/Dabir/releases/latest)
   and open it on your phone (allow installing from your browser or file manager when asked).
2. Open **Settings → AI settings**, enter the base URL (default `https://api.avalai.ir/v1`), your API key and the
   model names, then tap **Test connection**.
3. Optional: in **AI settings → Voice of replies**, choose a voice engine and download the offline voice for your language.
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
Third-party components are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and [NOTICE](NOTICE).
