# Third-party notices

Dabir is GPL-3.0 (see `LICENSE`). It ships or downloads the following third-party work, each under its own licence.

## Bundled in the APK

| Component | Licence | Source |
|---|---|---|
| AndroidX (Core, Activity, Lifecycle, Navigation, Room) and Jetpack Compose (Material 3, UI) | Apache-2.0 | https://developer.android.com/jetpack/androidx |
| Kotlin standard library, kotlinx.serialization | Apache-2.0 | https://github.com/JetBrains/kotlin, https://github.com/Kotlin/kotlinx.serialization |
| OkHttp | Apache-2.0 | https://github.com/square/okhttp |
| sherpa-onnx (Android AAR) | Apache-2.0 | https://github.com/k2-fsa/sherpa-onnx |
| ONNX Runtime 1.28.0 (onnxruntime-android; runs tiny-ava and, in place of the copy inside the sherpa-onnx AAR, Piper) | MIT | https://github.com/microsoft/onnxruntime |
| tiny-ava text front end (`voice/tinyava/`), ported from the tiny-ava Android app | Apache-2.0 (Mehdi Allahyari / OncillaAI) | https://github.com/mallahyari/tiny-ava |
| Vazirmatn font | SIL Open Font License 1.1 | https://github.com/rastikerdar/vazirmatn |
| Lucide icons (converted to vector drawables) | ISC | https://lucide.dev |
| GitHub mark (Primer Octicons `mark-github-24`, as a vector drawable) | MIT | https://github.com/primer/octicons |
| Edge read-aloud client (`voice/EdgeTts.kt`), ported from edge-tts 7.4.2 | LGPL-3.0 (port distributed under GPL-3.0) | https://github.com/rany2/edge-tts |

## Downloaded by the app on request (not in the APK)

The Persian voice is a separate download (release `voice-fa-1` of this repository), installed only when the user asks.

| Component | Licence | Source |
|---|---|---|
| Piper voice `fa_IR-amir-medium` from pertts (datacula), a second Persian Piper voice; fine-tuned from the Piper lessac checkpoint on a CC0 dataset; packaged for sherpa-onnx as `vits-piper-fa_IR-amir-medium` | MIT (model); dataset CC0-1.0 | https://huggingface.co/datacula/pertts |
| Piper voice `fa_IR-ganji_adabi-medium` | See the voice's model card (CC0-1.0 at the time of packaging) | https://huggingface.co/rhasspy/piper-voices |
| tiny-ava v2 model (`tiny-ava-v2.onnx`; voices Parisa, Mana, Maya). Powered by tiny-ava (Mehdi Allahyari / OncillaAI) | CC BY 4.0 | https://huggingface.co/mehdi-hf/tiny-ava |
| persian-g2p-tiny (tiny-ava's Persian phonemiser, ONNX) | MIT | https://huggingface.co/mehdi-hf/persian-g2p-tiny |
| tiny-voca English lexicon (`lexicon_en.tsv`) | Apache-2.0 | https://github.com/n4ze3m/tiny-voca |
| Piper voice `en_GB-cori-high` (from v1.7.0) | LibriVox recordings, public domain (model card at the time of packaging) | https://huggingface.co/rhasspy/piper-voices |
| Piper voice `en_US-ljspeech-medium` (before v1.7.0) | LJ Speech dataset, public domain (model card at the time of packaging) | https://huggingface.co/rhasspy/piper-voices |
| espeak-ng data (phonemizer data in the voice zip) | GPL-3.0 | https://github.com/espeak-ng/espeak-ng |

## Test-only

JUnit 4 (EPL-1.0), AndroidX Test (Apache-2.0) and OkHttp MockWebServer (Apache-2.0) are used in tests only and are not shipped.

The Apache-2.0, MIT, ISC and OFL-1.1 licence texts are available at the source links above.
