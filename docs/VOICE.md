# Spoken replies (text to speech)

When a command was spoken, Dabir answers aloud. Two voices are tried in order:

1. **On-device voice for the app's language** (Persian or English): a [Piper](https://github.com/rhasspy/piper)
   VITS voice run on the phone by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). Works offline, no cost per
   reply. Each language has its own download.
2. **The phone's own text-to-speech** when it has the language (usually English; many phones have no Persian).

If none can speak, the reply is still shown as text.

## The voice

| Voice (Piper, medium) | Dataset licence | Whisper round-trip score* |
|---|---|---|
| **fa_IR-ganji_adabi** (chosen) | CC0 | **0.78** |
| fa_IR-ganji | CC0 | 0.75 |
| fa_IR-reza_ibrahim | CC0 | 0.72 |
| fa_IR-amir | CC0 | 0.71 |
| fa_IR-gyro | "see URL" (unclear) | not considered |
| fa_IR-magnoliasis | none ("no rights granted") | not considered |

\* Four typical replies were synthesized with each voice and transcribed back with Whisper small (on the build
machine); the score is the character similarity between the text and the transcript (1.0 = identical). It
measures intelligibility only, and Whisper small is weak in Persian, so only the ranking matters. The samples are
kept outside git (`_reference/voice-samples/`, audio is never committed).

The voice is ~67 MB, so it is **not inside the APK**. Settings → Read replies aloud offers:

- **Download**: `dabir-voice-fa-ganji_adabi.zip` from this repository's GitHub release `voice-fa-1`
  (`voice/Piper.kt`, `Piper.URL`). The app checks its pinned SHA-256
  (`d7f5290c266610d23d257ad2b4292b5b3f4b277734e4b4a89e78ca888e099a56`) before unpacking. The download runs in a
  foreground service (`voice/VoiceDownloadService.kt`) with a progress notification, so it continues when the user
  leaves the screen or the app.
- **From file**: pick the same zip (or any Piper voice zipped the same way: a `.onnx` model, `tokens.txt` and
  `espeak-ng-data/`, at the top or in one folder) when GitHub is not reachable from the phone. No checksum then.
- **Save as file**: once installed, the voice can be saved as a zip in that same layout (`Piper.export`), to
  install on another phone with "From file" without downloading again.

The zip is the sherpa-onnx `vits-piper-fa_IR-ganji_adabi-medium` model directory, repacked as zip (Android has no
bzip2). Unpacking refuses entries that would escape the voice folder.

## The English voice

`en_US-ljspeech-medium` (LJ Speech dataset, public domain), from sherpa-onnx's `vits-piper-en_US-ljspeech-medium`,
repacked as zip in the same layout: `dabir-voice-en-ljspeech.zip` on release `voice-en-1`, SHA-256
`e4668c99ae0211b50219ace04b3748121161d87cd15ac4f9e71da6271fc736f2` (about 67 MB). It was picked for its clear
licence; the other English Piper voices on sherpa-onnx come from datasets with unclear or non-commercial terms.
Settings shows the voice of the current app language; both can be installed at once (`voice/current` for Persian,
`voice/en` for English).

## Licences

- sherpa-onnx: Apache-2.0. ONNX Runtime (inside its AAR): MIT.
- espeak-ng data (phonemizer used by Piper voices, in the voice download): GPL-3.0.
- Piper voice ganji_adabi: dataset CC0; Piper voice en_US ljspeech: dataset public domain; Piper itself MIT.

All are compatible with Dabir's GPL-3.0. Voices without a clear licence are not offered.

## Version note

sherpa-onnx 2.x no longer phonemizes Piper voices on its own (it reports "no frontend available"); 1.13.8, the last
1.x release, does. The build pins 1.13.8 and checks the AAR's SHA-256. Revisit when 2.x documents a Piper
frontend again.
