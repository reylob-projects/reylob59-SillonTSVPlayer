# Chapter Player — Google Cast Custom Web Receiver

## Architecture Overview
- **Android Phone (Sender)**: Keeps the permanent **Chapter Sidebar**, chapter timestamps, playback controls, and local HTTP Range streaming server (`LocalCastMediaServer`) visible at all times.
- **TV (Receiver)**: Runs this Cast Application Framework (CAF v3) receiver and renders **only** the fullscreen video player, normal TV playback controls, subtitles, and audio track selection—never the chapter sidebar.

## Registration & Deployment Steps
1. **Host the Receiver Files over HTTPS**:
   - Upload `index.html`, `styles.css`, and `receiver.js` to an HTTPS host (e.g., Firebase Hosting, GitHub Pages, or Cloud Run).
2. **Register in Google Cast SDK Developer Console**:
   - Go to https://cast.google.com/publish/ and register a **Custom Receiver** pointing to your hosted `https://<your-domain>/index.html`.
   - Note the generated 8-character **Application ID** (e.g., `A1B2C3D4`).
3. **Configure the Android App**:
   - Either open **Settings → Custom Cast Receiver Application ID** inside Chapter Player and paste your Application ID (then restart the app), OR set `<string name="cast_receiver_app_id">YOUR_APP_ID</string>` in `app/src/main/res/values/strings.xml`.
   - If left blank, Chapter Player automatically falls back to `CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID` so casting works out-of-the-box without registration.
4. **Testing on Chromecast / Google TV**:
   - Register your Cast device's serial number in the Cast Developer Console for unpublished receiver testing, ensure both phone and TV are on the same Wi-Fi subnet, tap the Cast button in Chapter Player, and tap any chapter on the phone to seek the TV directly.
