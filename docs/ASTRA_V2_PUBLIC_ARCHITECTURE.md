# ASTRA V2 — Public Browser Workspace

## Goal

Build a separate, user-driven public ASTRA application. Keep the personal/automation ASTRA V1 unchanged. V2 presents a chat and a catalog of creative services in one workspace; the user remains in control of sign-in, generation, and downloads.

## Confirmed starting point in LoreMotion Bridge

The existing repository already contains a working Android WebView browser implementation:

- `WebViewBrowserActivity`: creates and configures Android WebView, enables JavaScript and DOM storage, accepts cookies, handles file chooser uploads, and delegates downloads to Android DownloadManager.
- `WebViewBrowserController`: starts/opens/refreshes/closes the WebView activity and exposes status/navigation helpers.
- `BrowserBridgeService` + `LocalBridgeServer`: optional local control service; current server binds only to `127.0.0.1:18765`.
- `HeadlessBrowserRuntime`: a separate ARM64 headless Chrome runtime inside the Proroot environment, exposing CDP on `127.0.0.1:9222`.

These are distinct mechanisms. V2's initial public browser workspace should be based on the interactive WebView implementation, not Sirius and not the autonomous headless/CDP automation path.

## Product boundary

### V2 includes

- A new public application ID and independent app data.
- A chat-first workspace with a service catalog.
- User-visible browser tabs/workspaces for selected services.
- Per-service launch configuration (name, URL, icon, capability flags).
- User-controlled authentication, page interaction, generation, and downloading.
- Native download handling and clear download status.
- Service-specific UI adapters only where the service's terms and supported integration methods permit them.

### V2 excludes from its public baseline

- Autonomous clicking, prompt submission, or generation monitoring.
- Accessibility-driven operation of third-party pages.
- Hidden background browser actions.
- Reusing V1 automation agents as public features.
- Exposing CDP or the local bridge server to LAN or the public internet.

A custom ASTRA button that programmatically fills a third-party page or activates its internal controls is still automated interaction, even if the user tapped the ASTRA button. Each service adapter must be checked against that service's terms. Where custom control is not permitted or not technically stable, V2 should show the service page and let the user interact with the original page controls.

## Architecture direction

Keep the legacy app intact and add a separate V2 app module. Avoid changing the existing application ID, package data, browser profile, or V1 automation flows.

Proposed layers:

1. **V2 Chat UI** — conversation, prompt drafting, task/result cards.
2. **Workspace UI** — tabs, service catalog, browser panel, navigation and download affordances.
3. **Service Registry** — declarative service metadata and permitted capabilities.
4. **Browser Core** — lifecycle, WebView configuration, per-app session storage, navigation, file chooser, downloads.
5. **Platform integration** — Android system browser for authentication flows that cannot run inside embedded WebView; Android DownloadManager/MediaStore for user-requested downloads.

The first implementation should reuse/extract the interactive WebView capabilities in small, testable steps. Do not pull `HeadlessBrowserRuntime`, Proroot, CDP, or V1 automation controllers into the public app unless a later, separately justified requirement needs them.

## Phased implementation

### Phase 0 — Baseline and isolation
- Keep V1 source and application ID untouched.
- Build V2 from a dedicated branch.
- Record the browser classes and their dependencies before extraction.

### Phase 1 — V2 shell
- Add a separate Android application module with a distinct application ID.
- Create a minimal chat/workspace shell.
- Confirm V1 and V2 can be installed side by side.

### Phase 2 — Browser workspace
- Integrate the existing interactive WebView browser capabilities.
- Add visible tabs, address/navigation controls, back/forward/reload, and a user-visible sign-in state.
- Verify cookies and downloads persist as expected within V2's own app sandbox.

### Phase 3 — First service
- Add Google Flow as a launchable service.
- First validate sign-in and manual use in the browser panel.
- Add custom prompt or download controls only if they use supported/allowed integration mechanisms.
- Keep the original page controls available as a reliable fallback.

### Phase 4 — Service expansion
- Add services one by one through the Service Registry.
- Document each service's allowed integration level and test its authentication, media, and download flows.

## Current branch

`feature/astra-v2-public` is the isolated V2 development branch. Its starting point is the LoreMotion Bridge browser baseline commit `286b00ff02744c718f26900d4a5c20093da267da` (`feature/webview-lifecycle`), not the personal ASTRA #837 automation branch.
