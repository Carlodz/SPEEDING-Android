# SPEEDING for Android

Video / audio downloader for the phone (yt-dlp + FFmpeg inside the app, same quality and format choices as SPEEDING for Windows)
+ **Send to PC**: paste a link, press *Send to PC*, SPEEDING on Windows downloads it and you watch the progress on the phone.

## Build the APK (no Android Studio needed)
1. Create a free GitHub repository and upload everything in this folder (keep the `.github` folder).
2. Open the repository > **Actions** > **Build APK** > **Run workflow**.
3. After ~5-8 minutes download the artifact **SPEEDING-Android-apk**, unzip it, copy `app-debug.apk` to the phone and install it
   (allow "install unknown apps" when Android asks).

Or with Android Studio: open this folder, wait for Gradle, press Run (JDK 17).

## Video sites inside the app
Press the YouTube icon next to the link box and pick a site: YouTube, Dailymotion, Vimeo, Internet Archive, TED, Twitch, ARTE, PBS, DW or Al Jazeera. (Any other link from any site that yt-dlp supports still works when you paste it in the link box.) It opens like a browser (search, browse, play). Every video thumbnail (search results, home, related videos) has a round **↓** button in its top-right corner: tap it to start the download right there, without opening the video (it turns into ✓). Or open a video and press the arrow in the top bar to download it on the phone, or PC to send it to the PC. It uses the quality and format chosen on the Downloads page. The Back button goes back in YouTube, then closes it.

## Link with Windows
1. Deploy the new website files first (the zip with `relay.js`), then install SPEEDING for Windows 2.3.0.
2. Windows: **Phone** page shows a QR code.
3. Android: **PC** tab > **Scan QR code**.
4. Paste a link on the first tab: **Download on phone** or **Send to PC**.

You can also share a link from YouTube/browser to SPEEDING (Share > SPEEDING) and it lands in the link box.

## Notes
- Finished files go to `Downloads/Speeding`.
- yt-dlp updates itself (twice a day at most) or with Settings > Update the video engine, because sites change often.
- Not on Android: torrents / magnet (send them to the PC) and auto-extract of archives.
- The PC link goes through your website; the QR contains a secret key. "Unlink all phones" in Windows makes a new one.

## File transfer over Wi-Fi (new)
Needs SPEEDING for Windows 2.4.0 (Phone page > **File transfer** card). No website and no internet needed, only the same Wi-Fi.
1. Windows: the Phone page shows ONE QR code. It links the phone for links (through the website) and for file transfer (same Wi-Fi) at the same time.
2. Android: **PC** tab > **Scan QR code** (or **Files over Wi-Fi** > **Scan QR code**, same code).
3. **Send files to PC** picks files and sends them (they land in `Downloads/From phone` on the PC).
   You can also share files from the gallery / Files app to SPEEDING.
4. Files the PC shared appear in **Files from the PC**: tap the arrow to save them in `Downloads/Speeding`.
Transfers continue while the app is open.

## Look
New design: neutral cards, one colored card on top of the Downloads page, the downloads in one list card, and a floating pill menu at the bottom where the open tab shows its name. Settings > Theme switches between Dark and Light. The logo is unchanged.

Icons are drawn in the style of the logo: thick segmented rings with flat cuts, a faded lower arc, solid pointers with a hole in the hub.

Speed test: the logo is the gauge. Its needle swings with the speed (like the Windows app) and the three segments light up as it climbs.
