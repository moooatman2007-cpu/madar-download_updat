## Madar Teacher APK

- **[Download the latest APK directly](https://github.com/moooatman2007-cpu/madar-download_updat/releases/latest/download/Madar-Teacher.apk)**
- In-app update feed: `https://github.com/moooatman2007-cpu/madar-download_updat/releases/latest/download/madar-update.json`
- **[Upload a new APK / create a new release](https://github.com/moooatman2007-cpu/madar-download_updat/releases/new)**

### Upload a new version
1. Open the **Create a new release** link above.
2. Create a new tag, for example `v1.0.7`.
3. Enter a release title, such as `Madar Teacher v1.0.7`.
4. Upload the APK file in the release assets area.
5. Publish the release. GitHub will provide a direct download link for the uploaded APK.

For the website download button, use the direct asset URL shown on the published release page. Do not use the temporary GitHub Actions artifact URL.

---

<div align="center">
<img width="1200" height="475" alt="GHBanner" src="https://ai.google.dev/static/site-assets/images/share-ais-513315318.png" />
</div>

# Run and deploy your AI Studio app

This contains everything you need to run your app locally.

View your app in AI Studio: https://ai.studio/apps/18a235c3-e455-474e-ad50-6f5be41beccc

## Run Locally

**Prerequisites:**  [Android Studio](https://developer.android.com/studio)


1. Open Android Studio
2. Select **Open** and choose the directory containing this project
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. Create a file named `.env` in the project directory and set `GEMINI_API_KEY` in that file to your Gemini API key (see `.env.example` for an example)
5. Remove this line from the app's `build.gradle.kts` file: `signingConfig = signingConfigs.getByName("debugConfig")`
6. Run the app on an emulator or physical device
7. If you have already published your app in AI Studio, please [request upload key reset](https://support.google.com/googleplay/android-developer/answer/9842756#zippy=%2Crequest-an-upload-key-reset) in Google Play Console.
