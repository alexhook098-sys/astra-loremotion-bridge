package com.astra.loremotionbridge;

import android.graphics.Matrix;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.MatrixTransformation;

/**
 * Lightweight timestamp-driven camera motion for Media3 export.
 * Coordinates are normalized device coordinates (-1..1).
 */
@UnstableApi
final class CameraMotionEffect implements MatrixTransformation {
    private final int mode;
    private final long durationUs;

    CameraMotionEffect(int mode, long durationUs) {
        this.mode = mode;
        this.durationUs = Math.max(1L, durationUs);
    }

    @Override
    public Matrix getMatrix(long presentationTimeUs) {
        float progress = Math.max(0f, Math.min(1f, presentationTimeUs / (float) durationUs));
        float eased = progress * progress * progress * (progress * (progress * 6f - 15f) + 10f);
        float scale = 1f;
        float translateX = 0f;
        float translateY = 0f;

        switch (mode) {
            case 1: // Gentle push in.
                scale = 1f + 0.20f * eased;
                break;
            case 2: // Gentle pull out.
                scale = 1.20f - 0.20f * eased;
                break;
            case 3: // Left to right pan with enough overscan to avoid empty edges.
                scale = 1.16f;
                translateX = -0.14f + 0.28f * eased;
                break;
            case 4: // Right to left pan.
                scale = 1.16f;
                translateX = 0.14f - 0.28f * eased;
                break;
            default:
                break;
        }

        Matrix matrix = new Matrix();
        matrix.setValues(new float[] {
                scale, 0f, translateX,
                0f, scale, translateY,
                0f, 0f, 1f
        });
        return matrix;
    }
}
