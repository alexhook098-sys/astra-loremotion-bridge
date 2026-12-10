# ASTRA Universal Site Engine — adapter template

The engine owns shared infrastructure. A new site must not implement its own browser/session/command/settings/task/download framework.

## Shared engine components

- `SiteProfile`: site ID, HTTPS start URL and browser capabilities.
- `SiteWebViewFactory`: JavaScript, DOM storage, cookies, renderer priority and popup configuration.
- `SitePanelVisibility`: reveal the authenticated panel for manual sign-in and return to the chat without destroying it.
- `SiteAutomation`: safe DOM click, text click, input, scroll, inspect and wait commands.
- `SiteSettingsStore`: namespaced persistent settings snapshots; never credentials.
- `SiteAdapter`: lifecycle and generation contract.
- `GenerationTaskStore` / background task service: task identity, durable state, notification and recovery (shared task runtime; provider adapters must never resubmit a task merely because observation was interrupted).
- Shared media pipeline: validate a result against the provider task ID, download it once, publish it to MediaStore, then notify chat/gallery.

## Site-specific adapter owns only

1. URL and any site-specific popup behavior.
2. Login-specific quirks (the user signs in through the shared visible-login flow).
3. Selectors and site-specific click/input sequence.
4. How to capture the provider's task ID.
5. How to recognize terminal success/failure.
6. How to resolve the final media URL or blob.
7. Provider-specific file-host allowlist and result metadata.

## New adapter checklist

- Create a `SiteProfile` with a stable ID and HTTPS start URL.
- Configure the WebView with `SiteWebViewFactory.configure(webView, profile)`.
- Register only the site's narrow native JavaScript bridge.
- Use `SitePanelVisibility.showForLogin/hideForChat`; do not destroy the WebView when returning to chat.
- Use `SiteAutomation` for common DOM commands; keep selectors in the adapter.
- Store non-sensitive options in `SiteSettingsStore`; never store passwords, tokens or cookies in settings JSON.
- Create a durable ASTRA task before submitting; save the provider task ID immediately after submission.
- On recovery, observe the saved provider task ID. Do not click Generate again.
- Download only the result proven to belong to that provider task; reject old feed items, ads and unrelated media.
- Deliver one verified MediaStore URI to chat and gallery with idempotency protection.

## Minimal adapter skeleton

```java
public final class ExampleSiteAdapter implements SiteAdapter {
    private final SiteProfile profile = new SiteProfile(
        "example", "Example", "https://example.com/create",
        true, true, false, WebSettings.MIXED_CONTENT_NEVER_ALLOW
    );

    @Override public SiteProfile profile() { return profile; }
    @Override public View panelView() { return panel; }
    @Override public void showForLogin() {
        SitePanelVisibility.showForLogin(host, panel);
        onHostResume();
    }
    @Override public void submitPrompt(String prompt, String astraTaskId) {
        // Site-specific selectors and sequence only.
    }
    @Override public void observeTask(String astraTaskId, String providerTaskId) {
        // Resume observation only. Never submit a second generation.
    }
    @Override public void onHostResume() { webView.onResume(); webView.resumeTimers(); }
    @Override public void onHostPause() { webView.onPause(); }
    @Override public void dispose() { /* release only when engine is truly shut down */ }
}
```
