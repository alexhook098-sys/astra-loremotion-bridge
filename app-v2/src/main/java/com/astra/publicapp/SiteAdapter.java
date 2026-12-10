package com.astra.publicapp;

import android.view.View;

/**
 * Contract for a site-specific module plugged into ASTRA Universal Site Engine.
 * Shared browser setup, session, commands, settings and task storage belong to
 * the engine. Implementations contain only site-specific selectors and workflow.
 */
public interface SiteAdapter {
    SiteProfile profile();
    View panelView();
    void showForLogin();
    void submitPrompt(String prompt, String astraTaskId);
    void observeTask(String astraTaskId, String providerTaskId);
    void onHostResume();
    void onHostPause();
    void dispose();
}
