# Spoken replies (text to speech)

When a command was spoken, Dabir answers aloud. Three voices are tried in order:

1. **On-device Persian voice** (Persian only): a [Piper](https://github.com/rhasspy/piper) VITS voice run on the
   phone by [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). Works with the server off, no cost per reply.
2. **The phone's own text-to-speech** when it has the language (usually English; many phones have no Persian).
3. **The server's speech endpoint** (`/api/tts`, the AI provider's speech model) if the admin turned it on.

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

The voice is ~67 MB, so it is **not inside the APK**: the installer puts it on the server
(`<data>/voices/vits-piper-fa_IR-ganji_adabi-medium/`), and the app downloads it once from the server
(Settings → Read replies aloud → Download). Phones never need to reach GitHub. The server serves any one voice
directory that has a `.onnx` model, `tokens.txt` and `espeak-ng-data/`, so another Piper voice can be dropped in.

## Licences

- sherpa-onnx: Apache-2.0. ONNX Runtime (inside its AAR): MIT.
- espeak-ng data (phonemizer used by Piper voices, in the voice download): GPL-3.0.
- Piper voice ganji_adabi: dataset CC0; Piper itself MIT.

All are compatible with Dabir's GPL-3.0. Voices without a clear licence are not offered.

## Version note

sherpa-onnx 2.x no longer phonemizes Piper voices on its own (it reports "no frontend available"); 1.13.8, the last
1.x release, does. The build pins 1.13.8 and checks the AAR's SHA-256. Revisit when 2.x documents a Piper
frontend again.
