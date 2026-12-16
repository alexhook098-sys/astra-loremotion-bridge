package com.astra.publicapp;

import android.net.Uri;

/** Receives completed media from the retained in-chat browser generators. */
public interface GeneratorResultListener {
    void onFlowProgress(String message);
    void onFlowVideoReady(Uri uri);
    void onPerchanceImageReady(Uri uri);
    default void onBingImageReady(Uri uri) { }
    default void onBingProgress(String message) { }
    default void onBingError(String message) { }
    default void onAliceProgress(String message) { }
    default void onAliceVideoReady(Uri uri) { }
    default void onZSkyProgress(String message) { }
    default void onZSkyVideoReady(Uri uri) { }
    default void onLoreMotionTaskId(String providerTaskId) { }
    default void onLoreMotionProgress(String message) { }
    default void onLoreMotionVideoReady(Uri uri) { }
    default void onGoogleMusicTrackReady(Uri uri, String title, String artworkPath) { }
    default void onGoogle3Progress(String message) { }
    default void onGoogle3ImageReady(Uri uri) { }
}
