# Third-Party Notices

## MiniiChat

Source repository: `https://github.com/Minis233/miniichat`

Upstream project: MiniiChat

Copyright: Copyright (c) 2026 Minis233

License: MIT

Borrowed scope in this CoastGPT shell PoC: selected Android Kotlin/Jetpack Compose shell structure and interaction patterns, including the chat message-flow concept, multiline InputBar with send/stop state, searchable model-picker interaction, and single-generation-job/streaming-state ownership pattern.

The CoastGPT versions are modified for a private Elementera Coast client. Provider/API-key management, provider presets, assistants, prompt variables, media attachment transport, OpenAI-compatible network transport, and upstream release signing are intentionally excluded.

No RikkaHub or GPT Mobile implementation is copied into this repository.

### MIT License text for MiniiChat

MIT License

Copyright (c) 2026 Minis233

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## NanoOldSong (纳米老宋)

Original project: https://github.com/Hansha2011/NanoOldSong
v1.3 font source: https://github.com/Hansha2011/NanoOldSong/releases/tag/v1.3

The Native app uses the unmodified NanoOldSongA-Regular.ttf (primary Chinese glyphs).
The build downloads the font from the upstream release; no font binary is committed here.

Upstream author permits free commercial/non-commercial use and embedding in software or devices.
Separate font-file resale is prohibited. Modified derivatives must follow the author's
reserved-name and redistribution conditions. Refer to the upstream README for full terms.

Pixelify Sans is used for the ORBIT toolbar model display. The bundled font
is licensed under the SIL Open Font License 1.1 (app/src/main/assets/licenses/pixelify_sans_ofl.txt).


## Exact-version notice evidence (candidate 0.1.151)

- Zhuque Fangsong v0.212: [upstream OFL](https://github.com/TrionesType/zhuque/blob/v0.212/LICENSE.txt), blob 1091c8f8b724daaa25b0c941ae3115217744c6c6. Existing packaged OFL matches the text after trimming boundary whitespace.
- Nano Old Song A v1.3: [upstream authorization](https://github.com/Hansha2011/NanoOldSong/blob/v1.3/README.md), README blob 54bb675b81d0d965d75e7134ac9e7a3841a48c2d. The original authorization section is packaged, without unrelated contact information.
- Chill Huo Song HuoSongv1.000: [upstream OFL](https://github.com/Warren2060/ChillMovableType/blob/HuoSongv1.000/LICENSE), blob e0230000abcd90b444e5089a63d50d57f95febbf.
- ONNX Runtime Android 1.20.0: [MIT](https://github.com/microsoft/onnxruntime/blob/v1.20.0/LICENSE) and [ThirdPartyNotices](https://github.com/microsoft/onnxruntime/blob/v1.20.0/ThirdPartyNotices.txt), blobs 48bc6bb4996ac924359e8e28b9ae88970e5ed3fc and 6a11f414361bdab073199488d946c69461d93f94. Both original texts are packaged.
- MiniiChat: existing repository MIT notice is also packaged.
- Pixelify Sans Version 1.000: the unchanged bundled font blob 2d7eb388ee499fbcf3e992723ec409c095640104 matches the [Google Fonts original import](https://github.com/google/fonts/commit/9ce5017522020232f525003b39971ddb67e33243) and upstream commit b862e0925f58e77583ddb2e056a2d667f2f3544a. The exact original [OFL 1.1](https://github.com/google/fonts/blob/9ce5017522020232f525003b39971ddb67e33243/ofl/pixelifysans/OFL.txt), Git blob 6aa5bfbae9e8654b83e5fff942b9540830403022, is packaged. Retain copyright and license; no separate font sale or modified reserved-name use.
- Runtime inventory: the actual R31 normal product resolved 76 Android runtime coordinates and 98 locked Rust registry packages. [Exact inventory and archive digests](scripts/ci/runtime-license-inventory.json) are tied to CI 48116812650/job 147656342266. [Source notice collection](https://github.com/myrisol0813-gif/coast-native-android/actions/runs/48121389897/job/147672619391) retrieved and checked those pinned POMs/source archives and crates, including the Guava parent declaration and the jni-sys-macros v0.4.1 upstream original licenses. The resulting 174 component declarations and 146 distinct original notice/attribution blocks are bundled verbatim as `app/src/main/assets/licenses/runtime-third-party-notices.txt` (708588 bytes, SHA-256 ecbca538872f6fa2e8271907998c8c7f9a329d93a769c065aa9f15897b44b988). No source-notice retrieval gaps were reported by that bounded collector. The conservative inventory includes Rust host/platform packages and is not a determination of each linked object or of every applicable toolchain notice.
- Orbit runtime delta (0.1.158 / 160): [actual resolved inventory](https://github.com/myrisol0813-gif/coast-native-android/actions/runs/48967886578/job/150611745449) contains 88 Android artifacts, with the same 98 Rust registry packages. The 76-coordinate R31 record above is the historical base; the old `com.google.guava:listenablefuture:1.0` is superseded by the metadata-only 9999.0 conflict marker. Eight Media3 1.4.1 modules, ExifInterface 1.3.6, AndroidX Media 1.7.0, FailureAccess 1.0.2, Guava 33.0.0-android and the replacement marker are covered by the exact [upstream evidence collection](https://github.com/myrisol0813-gif/coast-native-android/actions/runs/48968912679/job/150615009030). All 13 POM declarations, including inherited Guava terms, resolve to Apache 2.0; the marker JAR was verified to contain only Maven/manifest metadata. The new original notice supplement is `app/src/main/assets/licenses/orbit-runtime-notices.txt` (27156 bytes, SHA-256 f6767047aa03a3b03b7233efa96f75a2ebd2402b9b7d7566a8fed63b98bc8135, 13 distinct original text blocks, unresolved=0). The unchanged R31 notice text is retained verbatim. Both the unsigned candidate and the signed release APK must contain the pinned original bytes. This is bounded component evidence, not a new general redistribution clearance.
- Original rest-home masters: private-workshop design acceptance does not by itself establish public binary redistribution rights. This document grants no new rights.

Status: redistribution NOT_CLEARED. The source/version evidence above is not a complete distribution license audit.

The existing repository GNU AGPL-3.0 license document is also included verbatim as `assets/licenses/coast-agpl-3.0.txt`. This does not relicense original artwork or authorize distribution beyond rights held by the owner. For a released binary, use the exact release tag/commit and its corresponding source/build files.
