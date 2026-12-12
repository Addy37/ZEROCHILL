# ZEROCHILL Lean

Purpose: reduce repeated model context, reasoning, tool output and rework without weakening engineering gates. This is an internal workflow, not an app release.

## Work in bounded checkpoints
1. Identify one acceptance criterion or coherent batch and its risk.
2. Use PROJECT_MAP.md to choose the relevant code and policy. Read exact affected symbols; widen when evidence warrants it.
3. Prefer the coordinator directly for a small task. Delegate only when a bounded worker saves work. Never spawn agents just to repeat the same inspection.
4. Use existing scripts/tests; keep raw logs in files and show the meaningful error plus nearby context. Do not conceal failures.
5. Validate the changed paths; run full required release gates for actual candidates, not every visual tweak. No APK per intermediate commit unless requested.
6. At a real stopping point, record commit/base, accepted changes, unresolved findings, tests actually run and the next smallest task in the PR or a short handoff. Do not reread the whole workstream when resuming: verify the handoff against git and current code.
7. Do not change models mid-task solely because a newer model exists. Use medium for ordinary tasks, high when risk or evidence warrants it.

For a large request, implement a coherent pilot before propagating a design across many screens. Separate work that requires product approval; do not invent approval. A build or a green CI check is not phone acceptance.

## Measure instead of guessing

Use three representative tasks (small UI fix, scoped bug, release verification). Compare the original baseline and Lean on equivalent tasks from the same starting commit, model/effort, tools and test scope. Record model, effort, number of agents, input/cached input/output/reasoning tokens if exposed, quota/credits before and after if available, build count, elapsed time, result and regressions. Avoid rerunning a real production release merely for the experiment. Prefer historical usage evidence where available; keep confounders explicit.

`python3 tools/lean_context.py size` reports tracked instruction-file bytes, not model tokens or billing. Skill descriptions and other context also have cost. The goal is lower total usage per accepted change, not fewer checks or a guaranteed percentage.

No automatic model routing changes, quota claims, release publication, app behavior changes or backend changes are part of Lean. Keep this guide and the map concise.
