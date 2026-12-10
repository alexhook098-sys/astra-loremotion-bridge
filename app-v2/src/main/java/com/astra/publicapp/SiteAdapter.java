package com.astra.publicapp;

import android.view.View;

/**
 * Contract implemented by every website panel plugged into ASTRA Universal Site Engine.
 * Shared browser setup, session, commands, settings and task storage belong to
 * the engine. Implementations contain only site-specific selectors and workflow.
 */
public interface SiteAdapter {
    SiteProfile profile();
    View panelView();
    void showForLogin();
    void submitPrompt(String prompt);

    /** Return true only when this adapter can resume observation of that provider task ID. */
    default boolean observeTask(String providerTaskId) { return false; }

    void onHostResume();
    void onHostPause();
    void dispose();
}
