# What others made

## Models

They run on the phone. They aren't in this repository: `tools/models.py` fetches them when the app is built, checks them, and stores their weights in 8 bits (`tools/shrink.py`), except MagicTouch's. That changes the files, not what the models do.

| Model | What it does here | By | Licence |
|---|---|---|---|
| [Depth Anything 3 Small](https://huggingface.co/depth-anything/DA3-SMALL), as [converted for LiteRT](https://huggingface.co/litert-community/Depth-Anything-3-Small) | How far away things are | Copyright 2025 The Depth Anything 3 Team | Apache 2.0 |
| [U²-Net](https://github.com/xuebinqin/U-2-Net), as [converted for LiteRT](https://huggingface.co/litert-community/U-2-Net) | What stands out in a photo | Xuebin Qin and others | Apache 2.0 |
| [MODNet](https://github.com/ZHKKKe/MODNet), as [converted for LiteRT](https://huggingface.co/litert-community/MODNet-LiteRT) | A person's edge, hair included | Zhanghan Ke and others | Apache 2.0 |
| [Selfie multiclass segmenter](https://huggingface.co/litert-community/MediaPipe-ImageSegmenter-Selfie-Multiclass) | Hair, skin and clothes | Google, MediaPipe | Apache 2.0 |
| [MagicTouch](https://huggingface.co/litert-community/MediaPipe-InteractiveSegmenter-MagicTouch) | The thing under a finger | Google, MediaPipe | Apache 2.0 |

## Fonts

Geist, Lexend and Doto, each cut down to the characters the app uses. SIL Open Font License 1.1: [LICENSES/OFL-1.1.txt](LICENSES/OFL-1.1.txt).

## Libraries

| Library | Licence |
|---|---|
| AndroidX, Jetpack Compose, Material 3 | Apache 2.0 |
| Kotlin and its coroutines | Apache 2.0 |
| LiteRT | Apache 2.0 |
| Anthropic's Java SDK (copyright 2023 Anthropic, PBC), with OkHttp and Jackson | Apache 2.0 |
| ML Kit: image labels, faces, and Gemini Nano | Google's own terms: [ML Kit](https://developers.google.com/ml-kit/terms). Not open source |
| JUnit, org.json (tests only) | EPL 1.0, public domain |

## Photos

The photos in the app's first screen and in the screenshots are from [Unsplash](https://unsplash.com/license), by way of [Lorem Picsum](https://picsum.photos), by Roberto Nickson, Alexey Topolyanskiy, Matthew Wiebe, Joseph Barrientos and others.
