package com.astra.loremotionbridge.motion;

import android.graphics.Bitmap;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.pose.Pose;
import com.google.mlkit.vision.pose.PoseDetection;
import com.google.mlkit.vision.pose.PoseDetector;
import com.google.mlkit.vision.pose.PoseLandmark;
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Single-image pose analysis for ASTRA Motion.
 *
 * Returns normalized 2D landmarks and their in-frame confidence. This is a pose
 * guide, not a 3D reconstruction or a generative animation model. The caller owns
 * the bitmap; this class owns and closes its ML Kit detector for each analysis.
 */
public final class AstraPoseAnalyzer {
    private AstraPoseAnalyzer() {}

    public static PoseSnapshot analyze(Bitmap bitmap) throws Exception {
        if (bitmap == null) throw new IllegalArgumentException("Не передано изображение для анализа позы");
        PoseDetectorOptions options = new PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
                .build();
        PoseDetector detector = PoseDetection.getClient(options);
        try {
            Pose pose = Tasks.await(detector.process(InputImage.fromBitmap(bitmap, 0)));
            List<Landmark> points = new ArrayList<>();
            for (PoseLandmark point : pose.getAllPoseLandmarks()) {
                points.add(new Landmark(
                        point.getLandmarkType(),
                        point.getPosition().x / (float) bitmap.getWidth(),
                        point.getPosition().y / (float) bitmap.getHeight(),
                        point.getInFrameLikelihood()
                ));
            }
            return new PoseSnapshot(points);
        } finally {
            detector.close();
        }
    }

    public static final class Landmark {
        public final int type;
        public final float x;
        public final float y;
        public final float confidence;

        Landmark(int type, float x, float y, float confidence) {
            this.type = type;
            this.x = x;
            this.y = y;
            this.confidence = confidence;
        }
    }

    public static final class PoseSnapshot {
        private final List<Landmark> landmarks;

        PoseSnapshot(List<Landmark> landmarks) {
            this.landmarks = Collections.unmodifiableList(new ArrayList<>(landmarks));
        }

        public List<Landmark> getLandmarks() { return landmarks; }
        public boolean hasReliableBody() {
            int reliable = 0;
            for (Landmark p : landmarks) if (p.confidence >= 0.55f) reliable++;
            return reliable >= 6;
        }

        public Landmark get(int landmarkType) {
            for (Landmark p : landmarks) if (p.type == landmarkType) return p;
            return null;
        }
    }
}
