# ASTRA Motion Intelligence — experiment 0.1

This experiment is intentionally isolated from the ASTRA #837 production baseline and from the
Turquoise/Flow flipbook experiment.

## First milestone

Build an independent motion-intelligence core that turns a natural-language scene brief into:
1. a compact three-shot scene plan;
2. an explicit action and camera vocabulary;
3. a deterministic, frame-sampled motion timeline;
4. a stable contract that a renderer can consume.

The first implementation lives in
`app/src/main/java/com/astra/loremotionbridge/motion/AstraMotionIntelligence.kt`.

## Current implementation

- `AstraMotionPlanner.plan(prompt, duration, fps)` extracts a starter subject, environment,
  action, camera move and mood, then lays out an establishing shot, action shot and resolution.
- `AstraMotionTimeline.sample(plan, frameIndex)` returns camera position, zoom, rotation,
  subject offset/scale and motion energy for any frame.
- The planner and timeline are deterministic and do not call Google Flow, a browser, or a remote
  image/video generation service.

## Honest boundary

This is a motion-planning engine, not yet a learned generative video model. It does not synthesize
new pixels or guarantee semantic understanding; the current prompt interpreter is a transparent
heuristic baseline. The next milestone is a renderer adapter that applies the sampled transforms
to a source image and exports a real MP4. After that we can replace heuristic planning with a
learned model while keeping the timeline contract.

## Acceptance checks for 0.1

- Same prompt and settings produce the same plan.
- A plan contains three ordered shots and a bounded duration.
- Every valid frame index produces a finite motion sample.
- The sample changes over time according to the chosen action and camera.
- This experiment remains on `experiment/astra-motion-intelligence`; do not merge into the
  ASTRA #837 base without a separate review.
