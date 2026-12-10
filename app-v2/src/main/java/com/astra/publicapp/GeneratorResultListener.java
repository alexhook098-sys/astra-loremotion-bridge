package com.astra.publicapp;

import android.net.Uri;

/** Receives completed media from the retained in-chat browser generators. */
public interface GeneratorResultListener {
    void onFlowProgress(String message);
    void onFlowVideoReady(Uri uri);
    default void onFlow2Progress(String message) { }
    default void onFlow2VideoReady(Uri uri) { }
    void onPerchanceImageReady(Uri uri);
}
