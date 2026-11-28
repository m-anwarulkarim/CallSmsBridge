# Bridge Server v2.4 — Complete Website-to-SIM, Voice Changer & Call Recording Suite

Everything you need to trigger calls and Bangla/English SMS directly from your main website using your own SIM cards, modify your voice via PC Bluetooth HFP, and auto-record both sides of every call to your website.

## Package Contents
1. **`app/` & `.github/workflows/build-apk.yml`** — Complete Android app (`Kotlin + Jetpack Compose + OkHttp`) with In-App API Key/Secret generator, Multi-Website switcher, Dual SIM control, and Bluetooth HFP Audio Bridge.
2. **`pc-bluetooth-recorder/`** — Windows PC dual-stream WASAPI recorder (`pc_bluetooth_call_recorder.py` + `requirements.txt`) that captures both your modified voice and the customer's Bluetooth audio and uploads the recording to your website.
3. **`WEBSITE_API_DOCUMENTATION.md`** — Full API contract, HMAC-SHA256 verification helper, Prisma schema, and endpoint specifications for your website backend.

## Quick Start
1. **Build APK:** Push this folder to a private GitHub repository and download **`CallSmsBridge-v2.4-APK`** from the **Actions** tab.
2. **Setup Website:** Implement the 5 routes in `WEBSITE_API_DOCUMENTATION.md` on your main website.
3. **Connect Phone & PC:** Install `app-debug.apk`, generate your `API Key` & `Secret`, paste them into your website `.env`, pair PC Bluetooth (`Calls` enabled), and run `python pc_bluetooth_call_recorder.py` on your PC.
