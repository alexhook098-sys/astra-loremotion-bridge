# Google Flow standalone engine (extraction baseline)

This folder contains an isolated Android Java extraction of ASTRA's Google Flow WebView panel.

## Included
- `FlowBrowserPanel.java`: source-derived generation automation, page observation, result-card opening, native MP4 request capture, page-owned blob capture bridge, MediaStore persistence, duplicate URL guards, and composer restoration.
- `FlowWebViewFactory.java` / `FlowProfile.java`: Flow-specific WebView and cookie configuration.
- `FlowListener.java`: only the two callbacks required by Flow.
- `FlowHost.java`: host-neutral visibility callbacks; no dependency on ASTRA's MainActivity or SitePanelVisibility.

## Integration requirements
- Android minSdk 26, Java 17, INTERNET and WAKE_LOCK permissions.
- Host Activity must attach the panel to a visible container, implement `FlowHost`, and forward `onHostPause()`, `onHostResume()`, and `dispose()` from its lifecycle.
- The listener receives a content `Uri` after the MP4 is published to MediaStore. The host is responsible for its own history/chat integration.
- Set `FlowBrowserPanel.FLOW_PROJECT_URL` before constructing the panel if a specific Flow project URL is desired. Default is the Flow landing page; authentication and project selection remain user-controlled.

## Important Android limitation
This extraction retains the original Activity-owned WebView model. A partial WakeLock and renderer priority do not guarantee execution after process death or under every Android vendor's background restrictions. A foreground-service/lifecycle redesign is a separate, test-required phase.

## Status
Source extraction baseline only. It has not yet been compiled or runtime-tested as a standalone application. The upstream ASTRA branch is unchanged.
