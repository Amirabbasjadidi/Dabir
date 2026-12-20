# Voice chat and spoken replies

## Voice chat

Tapping the mic opens a full-screen conversation (`ui/VoiceMode.kt`). It is half-duplex, so a reply never hears
itself:

1. **Listen.** `Listener` records 16 kHz mono PCM; `Vad` calibrates on 200 ms of room noise, starts after 80 ms of
   voice, keeps 300 ms before it, and ends after 1.1 s of quiet. Sounds shorter than 350 ms are dropped.
2. **Transcribe** the WAV with the speech-to-text model.
3. **Agent, mode "talk".** Changes are real (with Undo chips on screen), but the prompt makes the agent say what it
   will do and ask first, and act on the next "yes" (including a correction said with it). The conversation is
   kept between turns. `TalkTest` checks this against the real model when `AVALAI_API_KEY` is set.
4. **Speak** the reply (below), then listen again. Tapping the orb cuts a reply short; mute releases the microphone;
   leaving the app closes the screen.

## Reply voices

Settings → Read replies aloud → **AI voice** or **Device voice (free)**.

**AI voices** go through the user's AI service and cost per reply. ElevenLabs voices use `POST /audio/speech`
(model `eleven_v4`, changeable in AI settings; `eleven_v4_turbo` is about twice as fast). OpenAI's marin and cedar use
an audio chat completion with `gpt-audio-1.5`, because AvalAI's `/audio/speech` rejects gpt-audio (checked 2026-12-19).
Built in: the user's Persian ElevenLabs voices (Aylin, Peyman, Aran, studio man) and ElevenLabs "Infinity"
voices for English (the old default voices expire on 2026-12-31). Any ElevenLabs voice can be added by its link or
id. On 2026-12-19 every built-in voice worked through AvalAI except Mitra (HTTP 503 with every model), so Mitra was removed in v1.6.0;
a user who had picked it falls back to the default voice. OpenAI marin and cedar are shown as مارینا and سدریک in Persian. When an AI
voice fails, the device voice reads the reply.

**Device voices**, tried in order:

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

From v1.7.0: `en_GB-cori-high` (24 hours of LibriVox recordings, public domain), from sherpa-onnx's
`vits-piper-en_GB-cori-high-int8`, repacked as zip in the same layout: `dabir-voice-en-cori.zip` on release
`voice-en-2`, SHA-256 `8a482e677b8cf045227170a0bf1b8e756e4634156ea81f4b64937c8c3aae1eca` (about 36 MB). It is a
high-quality voice with a clear licence; `en_US-lessac-high` sounds similar but its dataset is for non-commercial
research only. A phone that already has the old voice (`voice-en-1`, ljspeech medium) keeps it until the user removes
it and downloads again.

## Voice engines (v1.7.0)

`voice/Tts.kt` holds the engine catalogue (`Engines`), the cache (`AudioCache`) and `Tts.audio`, which every network
engine goes through: cache, synthesis with a 45 s limit, a check that the bytes are playable audio, the usage log
(`tts_usage` table), and the debug log for engines outside the provider. `Speaker.say` plays it and, on any failure,
reads the reply once with Piper (then the phone's voice). Engines: Gemini (`Provider.geminiSpeech`, `/audio/speech`
with a voice object; bare PCM is wrapped as WAV), OpenAI audio and ElevenLabs (`Provider.speech`), Edge
(`voice/EdgeTts.kt`, WebSocket plus the `Sec-MS-GEC` v2 token), Iranian services and Custom (`voice/IranTts.kt`).
Run the live Edge test with `EDGE_LIVE=true ./gradlew testDebugUnitTest --tests '*EdgeTtsTest*'`.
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
