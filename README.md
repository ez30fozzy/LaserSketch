# Laser Sketch

Android app (Kotlin, Jetpack Compose) that turns a photo into a pencil-sketch image prepared for a laser engraver.

## Build and run

1. Install Android Studio (a current stable release) and open this folder as a project.
2. Let it sync. It downloads Gradle 8.9, Android Gradle Plugin 8.7.3 and Kotlin 2.0.21, and installs the Android SDK 35 platform if missing.
3. Run on a phone or emulator (Android 8.0 / API 26 or newer). From a terminal: `./gradlew assembleDebug`.

Background removal uses Google Play services, so use a device or emulator image **with Google Play**.

## What it does

| Area | Options |
| --- | --- |
| Material | **Wood** (not inverted), **Acrylic** and **Slate** (inverted), **Custom**. Each preset sets tone, line weight, dithering and DPI. Invert can be overridden. |
| Crop | Drag-to-crop on the photo. Free, Original, 1:1, 4:3, 3:4, 3:2, 2:3, 16:9, 9:16, or **Match size** (crop takes the shape of your width x height). Rotate 90 degrees. |
| Size | Width and height in mm or inches, DPI (150, 254, 300, 318, 508). The PNG is saved with its DPI so laser software imports it at the real size. Limit 12 megapixels. |
| Sketch | **Local pencil sketch** (colour-dodge) with line detail, line darkness and shading controls, plain grayscale, or **GPT Image** (cloud AI). |
| Background | **Remove background** with on-device AI (Google ML Kit subject segmentation), with cut-out tightness and edge feather. |
| Dithering | None (grayscale), Threshold, Floyd-Steinberg, Atkinson, Jarvis-Judice-Ninke, Stucki, Burkes, Sierra, Sierra Lite, Bayer 4x4, Bayer 8x8, Halftone dots, Line screen, Random noise. Dithered output is stored as a 1-bit PNG. |
| Tone | Brightness, contrast, gamma. |
| Output | Save PNG anywhere through the system file picker (USB stick, Downloads, ...) or share to another app. |

Pipeline: crop -> grayscale -> sketch -> background cut-out -> brightness/contrast/gamma -> invert -> dither -> PNG.

### About "invert"

Acrylic and slate are inverted: the sketch becomes light lines on black, which is how the engraving looks on those dark or frosted surfaces. Many laser programs fire the laser on **dark** pixels, so with an inverted file you would either turn Invert off in this app or use your laser software's negative/invert option. Check the result on a scrap piece first. The presets are sensible starting points, not tested settings for any particular machine.

### GPT Image

Open **AI settings**, paste an OpenAI API key, then on the **Sketch** tab turn on *Use GPT Image* and tap *Generate AI sketch*. Your cropped photo is uploaded to OpenAI only at that moment. The result is cut back to your crop and then goes through the same tone, invert and dither steps as the local sketch. If Remove background is on, the subject is cut out on the phone first and the prompt also asks for a blank background.

* The model name is a free text field (default `gpt-image-2`). OpenAI renames and retires image models, so change it if your account uses a different one.
* The key is kept in private app storage on the phone. Use a restricted key with a spend limit. If you distribute the app, put your own server in front of the OpenAI API instead of shipping keys.
* Generating an AI sketch is billed by OpenAI per image.

## Project layout

```
app/src/main/java/com/lasersketch/app/
  MainActivity.kt          theme + entry point
  engine/Models.kt         enums (materials, dithering, aspect) and Params
  engine/Core.kt           blur, pencil sketch, levels, mask, auto-levels (no Android dependencies)
  engine/Dither.kt         14 dithering methods (no Android dependencies)
  engine/PngWriter.kt      grayscale / 1-bit PNG encoder with DPI (no Android dependencies)
  engine/SketchEngine.kt   Android glue: crop/scale, full render pipeline
  ai/BackgroundRemover.kt  ML Kit subject segmentation
  ai/OpenAiClient.kt       OpenAI image edits client + letterboxing and prompt
  ai/SettingsStore.kt      API key and model settings
  ui/                      view model, crop editor, setting panels, main screen
```

## Build on GitHub (no Android Studio needed)

1. Create a new GitHub repository and push this folder to it (the `.github/workflows/build.yml` file must be included; it is a hidden folder).
2. Open the repository's **Actions** tab. The **Build APK** workflow runs on every push; you can also start it with **Run workflow**.
3. When it finishes, open the run and download **LaserSketch-debug-apk** from the Artifacts section. Unzip it and copy `app-debug.apk` to your phone to install it (allow installs from unknown sources).

If the build fails, open the failed step in the log. Compiler errors are listed there with file names and line numbers.
