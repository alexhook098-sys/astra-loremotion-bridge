package com.astra.flowengine;

import android.view.View;

/** Optional host callbacks used to hide Flow without destroying its WebView session. */
public interface FlowHost {
    void onFlowLoginRequested(View panel);
    void onFlowReturnRequested(View panel);
}
