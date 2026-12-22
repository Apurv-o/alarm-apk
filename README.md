# ThunderWake — Heavy-Sleeper Samsung Loud Alarm APK

Android alarm clock engineered for **Samsung Galaxy (One UI / Android 8.0–16)** devices with ultra-loud audio boosting, anti-oversleep challenges, and background reliability protections.

## Ready-to-Install APK
- [ThunderWake-LoudAlarm-Samsung.apk](./ThunderWake-LoudAlarm-Samsung.apk) (`minSdk 26`, `targetSdk 35`, signed release build)

## Features
- **High-SPL Synthesized Sirens + Custom Audio**:
  - 5 built-in 44.1 kHz PCM sirens tuned to phone micro-speaker frequencies (`Nuclear Raid Siren`, `Industrial Klaxon`, `Shrill Piezo Buzzer`, `Emergency Sweep`, `Anti-Adapt Chaos`).
  - Custom local MP3/audio picker with persistable URI permission and automatic fallback to built-in siren if the file becomes unavailable.
- **Volume Lock & Digital Boost**:
  - `LoudnessEnhancer` gain boost (`0 dB`, `+10 dB`, `+18 dB`).
  - Forces `STREAM_ALARM` to 100%, resists volume-down via `ContentObserver` + polling guard, blocks hardware volume keys on the ring screen, and optionally forces built-in speaker output (bypassing Bluetooth earbuds).
- **Mandatory Heavy-Sleeper Challenges (No Easy Snooze)**:
  - `Math Equations` with oversized keypad, `Vigorous Shake` (accelerometer threshold + debounce), and `Math + Shake Combo`.
  - Default `No Snooze` policy (optional `1x 3-Min Emergency Only`).
- **Flashlight Strobe & Max Vibration**:
  - Rear LED camera torch strobe and high-intensity `USAGE_ALARM` vibration waveform.
- **Samsung One UI Reliability**:
  - Uses `AlarmManager.setAlarmClock`, Direct Boot storage (`createDeviceProtectedStorageContext`) for reboot survival, and an in-app **5-step Samsung Readiness Checklist** (Notifications, Exact Alarms, Full-Screen Lockscreen Alert, Battery Unrestricted, DND Volume Override).

## Build from Source
1. Ensure JDK 17 and Android SDK (API 35) are configured (`local.properties` with `sdk.dir=...`).
2. Run tests and release build:
   ```bash
   ./gradlew testReleaseUnitTest assembleRelease
   ```
3. Optional release signing: create `keystore.properties` at the repo root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).
