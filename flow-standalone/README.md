# Google Flow standalone Android engine

This directory is an isolated Android application project extracted from ASTRA's Google Flow implementation.

## Project layout
- `build.gradle`, `settings.gradle`: standalone Android Gradle project (AGP 8.7.3, SDK 35, Java 17).
- `src/main/AndroidManifest.xml`: minimal INTERNET and WAKE_LOCK permissions plus launcher Activity.
- `src/main/java/com/astra/flowengine/FlowBrowserPanel.java`: extracted Flow automation and media pipeline.
- `FlowActivity.java`: minimal Activity host demonstrating retained WebView session and visibility callbacks.
- `FlowWebViewFactory.java`, `FlowProfile.java`: Flow WebView and cookie configuration.
- `FlowListener.java`: progress and MP4 callbacks.
- `FlowHost.java`: host-neutral visibility contract; no ASTRA MainActivity dependency.

## What was preserved
- Google Flow WebView automation and prompt submission.
- Page diagnostics and generation observer.
- Result-card detection and automatic opening.
- Native signed MP4 request capture and page-owned blob capture bridge.
- MediaStore persistence, bounded downloads, duplicate guards, and project-composer restoration.
- Cookie session and Activity lifecycle callbacks.

## Configuration
The default URL is `https://flow.google.com/`. To open a specific project, pass an HTTPS URL in the Activity extra `FlowActivity.EXTRA_PROJECT_URL`. A prompt can be passed with `FlowActivity.EXTRA_PROMPT`. Authentication and project selection remain under the user's control.

## Build
Open this folder as an Android Gradle project in Android Studio, or build it with a local Gradle installation and Android SDK 35. This repository environment has not run Gradle, so compilation and device runtime are **not yet verified**.

## Android background limitation
This first extraction retains the original Activity-owned WebView design. The WakeLock and renderer priority do not guarantee execution after process death or under every vendor's battery restrictions. A foreground-service architecture and process-recovery tests are a separate engineering phase.

## Provenance
The Flow panel was copied from `app-v2/src/main/java/com/astra/publicapp/FlowBrowserPanel.java` on branch `feature/alice-chat-first-background`. ASTRA-specific adapter, profile, listener, and visibility dependencies were replaced with small Flow-only interfaces. The source branch was not modified.
