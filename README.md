# YT Time Grabber

Personal Android app that downloads YouTube videos or audio — or just a part of one (e.g. 1:25 → 2:10) — straight to the phone. Uses yt-dlp + ffmpeg bundled in the app via [youtubedl-android](https://github.com/yausername/youtubedl-android).

**Download the latest APK:** https://github.com/Bigoke/Youtubetimegrabber/releases/latest/download/YTTimeGrabber.apk

## Features
- Share a video from the YouTube app → YT Time Grabber, or paste a link
- Formats: Best MP4, 1080p, 720p, 480p, MP3, M4A
- **Clip mode:** From/To times (`1:25`, `1:02:30` or seconds) or a range slider; multiple clips per video
- Precise cut (exact start) or fast cut (nearest keyframe)
- Playlist support
- Files saved to `Downloads/YT Time Grabber`, file names include the clip times
- In-app yt-dlp updater for when YouTube changes things

## Build
Every push to `main` builds a signed APK with GitHub Actions and publishes it as a release.
Local: `./gradlew assembleRelease` (needs the Android SDK).

For personal use. YouTube's terms only allow downloading your own videos or content whose licence permits it.
