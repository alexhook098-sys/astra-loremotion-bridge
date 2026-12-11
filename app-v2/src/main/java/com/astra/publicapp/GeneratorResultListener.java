package com.astra.publicapp;

import android.net.Uri;

public interface GeneratorResultListener {
    void onFlowProgress(String message);
    void onFlowVideoReady(Uri uri);
    void onPerchanceImageReady(Uri uri);
    default void onZSkyProgress(String message) { }
    default void onZSkyVideoReady(Uri uri) { }
    default void onLoreMotionTaskId(String providerTaskId) { }
    default void onLoreMotionProgress(String message) { }
    default void onLoreMotionVideoReady(Uri uri) { }
    default void onLeonardoProgress(String message) { }
    default void onLeonardoVideoReady(Uri uri) { }
}
