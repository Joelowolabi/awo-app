<h1 align="center">Àwọ̀</h1>

<p align="center">A photo editor for Android that works on your phone, not in a cloud.<br><em>Àwọ̀</em> is Yoruba for "colour".</p>

<p align="center"><b><a href="https://github.com/Joelowolabi/awo-app/releases/latest/download/awo.apk">Download the app (APK, about 126 MB)</a></b><br>Android 14 or newer, on a 64-bit ARM phone</p>

<p align="center">
  <img src="images/gallery.webp" width="30%" alt="The gallery, with saved looks as a stack of glass cards above the photos">
  <img src="images/fitopen.webp" width="30%" alt="A look adapted to a photo of a wave: brightened 0.4 stops, contrast raised 15">
  <img src="images/depthnear.webp" width="30%" alt="Portrait blur on a dog in a blanket, with sliders for Blur and Depth">
</p>
<p align="center">
  <img src="images/grading.webp" width="30%" alt="Colour grading with a wheel for shadows, midtones and highlights">
  <img src="images/partbackground.webp" width="30%" alt="Exposure lowered on the background only">
  <img src="images/reviewfull.webp" width="30%" alt="One photo of a batch, full screen, before it is saved">
</p>

## What it does

- **Looks that adapt.** Save an edit as a look and use it on any photo. Àwọ̀ evens out each photo's light and white balance first, so the look comes out the same on a dark photo and a bright one, and tells you what it changed.
- **Many photos at once.** Put a look on up to 200 photos, check each one full screen, then save them all.
- **A full editor.** Light, colour, an eight-colour mixer, curves, grading, grain, dehaze, clarity, sharpening, noise reduction and crop.
- **Portrait blur on any photo.** It finds the subject and its hair, and works out the depth when the camera didn't save it. Tap or draw round something else to change what stays sharp.
- **The subject or the background alone.** Most tools can work on just one of the two.
- **My style.** Once it has seen 20 of your edits, it suggests what you would probably do with a new photo.
- **Auto-style.** If you switch it on, new camera photos get a styled copy by themselves.

Your originals are never changed. Every edit is saved as a copy, in `Pictures/Awo`.

## Your photos stay yours

There is no account, no ads and no tracking. Everything above runs on the phone, with no internet.

One feature can use the network: **Fit online**, which is off until you switch it on and add your own Claude API key. When you tap it, a preview of that photo, at most 1024 pixels, goes to Anthropic with its place, time and camera data removed. That is why the app asks Android for internet access. Only [one file](app/src/main/java/app/awo/smart/Online.kt) may use it, and [a test](app/src/test/java/app/awo/SmartTest.kt) fails if any other does.

## Install it

1. On your phone, open the [latest release](https://github.com/Joelowolabi/awo-app/releases/latest) and tap `awo.apk`.
2. Android asks whether your browser may install apps. Allow it, then tap Install.

Àwọ̀ can't tell you about new versions, because it doesn't go online. To hear about them, choose Watch, then Custom, then Releases at the top of this page. A new version installs over the old one and keeps your looks.

Every release is signed with the same key. Its SHA-256 fingerprint is `acb0d49627964077ffd62128a3694badf159b788918174922281ea71fda22928`.

## Before you try it

- I built it for my own phone, a Pixel 10 Pro XL, and that is the only phone it has been tried on. It may look wrong or run slowly on yours. [Tell me](https://github.com/Joelowolabi/awo-app/issues) if it does.
- It doesn't edit RAW photos, and it saves copies without HDR.
- Google is starting to check who makes the apps people install from outside the Play Store. Where that applies, Android stops apps whose maker isn't registered, and this one isn't yet. You can still install it with Android's [advanced option](https://developer.android.com/developer-verification), which makes you wait a day the first time.
- Gemini Nano, an extra that helps it recognise what is in a photo, is only there on phones that have it.

## Build it

You need JDK 17, the Android SDK (API 36) and Python 3.

```sh
pip install numpy==2.5.4 flatbuffers==25.12.19 ai-edge-litert==2.5.0
python tools/models.py          # fetches the models, about 190 MB
./gradlew installDebug
```

Your own build is signed with your own key, so Android won't install it over a release: uninstall that first, which deletes its looks. Back them up in Settings before you do.

| Folder in `app/src/main/java/app/awo` | What is in it |
|---|---|
| `edit/` | The edits, looks and adapting, in plain Kotlin, with unit tests |
| `engine/` | The shaders. The preview and the saved copy run the same ones |
| `data/` | The photo library, saving, and the models |
| `smart/` | Gemini Nano, and Fit online behind its gate |
| `ui/` | The screens, in Jetpack Compose |
| `work/` | Saving and Auto-style in the background |

Bug reports and pull requests are welcome. This is a personal project, so an answer may take a while.

<details>
<summary>Releasing (for the owner of this repository)</summary>

GitHub signs and publishes a release when a tag is pushed. It needs two secrets, under Settings, Secrets and variables, Actions: `AWO_KEYSTORE`, the signing key as base64, and `AWO_KEYSTORE_PASSWORD`.

1. Raise `awo.version` in `gradle.properties`, and push it.
2. Push a tag with the same number, such as `v0.1.168`.

</details>

## Licence

[Apache 2.0](LICENSE): use the code, change it, share it. The name Àwọ̀, the wordmark and the icon aren't part of that, so give your own version its own name and icon ([NOTICE](NOTICE)). The models, fonts, libraries and photos others made are listed in [THIRD_PARTY.md](THIRD_PARTY.md).
