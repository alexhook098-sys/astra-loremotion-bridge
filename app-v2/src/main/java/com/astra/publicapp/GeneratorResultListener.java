package com.astra.publicapp;

import android.net.Uri;

/** Receives completed media from the retained in-chat browser generators. */
public interface GeneratorResultListener {
    void onFlowProgress(String message);
    void onFlowVideoReady(Uri uri);
    void onPerchanceImageReady(Uri uri);
    default void onZSkyProgress(String message) { }
    default void onZSkyVideoReady(Uri uri) { }
    default void onProviderTaskId(String siteId, String providerTaskId) { }
    default void onLoreMotionProgress(String message) { }
    default void onLoreMotionVideoReady(Uri uri) { }
}
