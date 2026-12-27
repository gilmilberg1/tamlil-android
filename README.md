# תמליל (Tamlil)

Android app that transcribes Hebrew recordings to text. It finds every audio file on the phone
(recorder, call recordings, WhatsApp and Telegram voice notes, downloads, any folder you pick,
or a file shared to it), reads any format Android can decode (AMR, OPUS/OGG, M4A, MP3, WAV, 3GP,
FLAC...), cuts long recordings at quiet moments into ~25 s pieces and transcribes them in parallel
with Whisper large v3 turbo on Cloudflare Workers AI.

Download: https://github.com/gilmilberg1/tamlil-android/releases/latest/download/Tamlil.apk

- `app/` Kotlin + Jetpack Compose. Design follows the owner's Kinsight app (deep black, lavender
  glass, Heebo, Gveret Levin for day names, RTL bottom bar, no X or plus icons).
- The transcription Worker lives in the owner's Cloudflare account (`tamlil` Worker + D1 `tamlil`).
- CI builds an unsigned APK into a draft release. It is signed outside CI with a key that never
  enters this public repo. The signed APK lives on the `downloads` branch, whose `publish.yml`
  makes it the latest release.

Fonts: Heebo and Gveret Levin, both under the SIL Open Font License (see `licenses/`).
