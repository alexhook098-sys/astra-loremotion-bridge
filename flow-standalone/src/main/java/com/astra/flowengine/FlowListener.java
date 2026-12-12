package com.astra.flowengine;

import android.net.Uri;

/** Receives Flow progress and the final saved MP4 URI. */
public interface FlowListener {
    void onFlowProgress(String message);
    void onFlowVideoReady(Uri uri);
}
