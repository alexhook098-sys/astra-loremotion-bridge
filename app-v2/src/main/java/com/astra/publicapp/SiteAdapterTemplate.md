# ASTRA Universal Site Engine — adapter template

The engine owns shared infrastructure. A new site must not implement its own browser/session/command/settings/task/download framework.

## Shared engine components

- `SiteProfile`: site ID, HTTPS start URL and browser capabilities.
- `SiteWebViewFactory`: JavaScript, DOM storage, cookies, renderer priority and popup configuration.
- `SitePanelVisibility`: reveal the authenticated panel for manual sign-in and return to the chat without destroying it.
- `SiteAutomation`: safe DOM click, text click, input, scroll, inspect and wait commands.
- `SiteSettingsStore`: namespaced persistent settings snapshots; never credentials.
- `SiteAdapter` + `SiteAdapterRegistry`: lifecycle contract and one-line factory registration for each provider.
- `SiteTask` / `SiteTaskStore`: durable task identity and state journal. A dedicated foreground task service and process-death recovery are the next runtime layer; the current hidden `workerHost` alone does not guarantee survival after Activity/process destruction.
- Shared media pipeline: validate a result against the provider task ID, download it once, publish it to MediaStore, then notify chat/gallery.

## Common command examples

```java
// Wait for the prompt field, fill it, then click the site's Generate control.
SiteAutomation.waitFor(webView, "textarea[placeholder]", 15000, 300,
    (found, detail) -> {
        if (!found) { reportAdapterError("Prompt field not found"); return; }
        SiteAutomation.fill(webView, "textarea[placeholder]", prompt, filled -> {
            if (filled != null && filled.contains("FILLED")) {
                SiteAutomation.clickByText(webView, "Generate", clicked -> {
                    // Continue with this provider's own task-ID capture.
                });
            }
        });
    });

// A complete common chain can be declared once; only selectors differ per site.
SiteAutomation.runSequence(webView, java.util.Arrays.asList(
    SiteAutomation.Step.waitFor("textarea[placeholder]", 15000),
    SiteAutomation.Step.fill("textarea[placeholder]", prompt),
    SiteAutomation.Step.delay(400),
    SiteAutomation.Step.clickText("Generate")
), (success, failedStep, result) -> {
    if (!success) reportAdapterError("Step " + failedStep + ": " + result);
    else beginProviderSpecificTaskObservation();
});

// Other reusable commands:
// SiteAutomation.click(webView, "button[data-action='open-settings']", callback);
// SiteAutomation.inspect(webView, "button,input,select", callback);
// SiteAutomation.scroll(webView, "main", 600, callback);
// SiteAutomation.evaluate(webView, siteSpecificScript, callback);
```

Login is shared too: create the panel with the profile's WebView configuration, call `showForLogin()` to reveal it for the user, then `hideForChat()` to return to ASTRA while retaining that WebView instance. Cookies and DOM storage are owned by Android WebView's shared app profile; do not copy credentials or cookies into ASTRA preferences.

## Site-specific adapter owns only

1. URL and any site-specific popup behavior.
2. Login-specific quirks (the user signs in through the shared visible-login flow).
3. Selectors and site-specific click/input sequence.
4. How to capture the provider's task ID.
5. How to recognize terminal success/failure.
6. How to resolve the final media URL or blob.
7. Provider-specific file-host allowlist and result metadata.

## New adapter checklist

1. Implement `SiteAdapter` and add one factory line to `SiteAdapterRegistry`.

2. Create a `SiteProfile` with a stable ID and HTTPS start URL.
3. Configure the WebView with `SiteWebViewFactory.configure(webView, profile)`.
4. Register only the site's narrow native JavaScript bridge.
5. Use `SitePanelVisibility.showForLogin/hideForChat`; do not destroy the WebView when returning to chat.
6. Use `SiteAutomation` for common DOM commands; keep selectors in the adapter.
7. Store non-sensitive options in `SiteSettingsStore`; never store passwords, tokens or cookies in settings JSON.
8. Create a durable ASTRA task before submitting; save the provider task ID immediately after submission.
9. On recovery, observe the saved provider task ID. Do not click Generate again.
10. Download only the result proven to belong to that provider task; reject old feed items, ads and unrelated media.
11. Deliver one verified MediaStore URI to chat and gallery with idempotency protection.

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
    @Override public void submitPrompt(String prompt) {
        // Site-specific selectors and sequence only.
    }
    @Override public boolean observeTask(String providerTaskId) {
        // Resume observation only. Never submit a second generation.
        return false; // return true only after a real provider-ID observer is attached.
    }
    @Override public void onHostResume() { webView.onResume(); webView.resumeTimers(); }
    @Override public void onHostPause() { webView.onPause(); }
    @Override public void dispose() { /* release only when engine is truly shut down */ }
}
```
