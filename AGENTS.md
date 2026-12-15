# ZEROCHILL repository instructions

Native Android app: Addy37/ZEROCHILL (formerly CrazyShitAndroid). Use current remote main unless the owner specifies an active workstream; rebrand/zerochill is historical. Verify refs. The owner makes product decisions; inspect current code, preserve working behavior, prefer targeted changes, and ask only for material unresolved decisions.

## Load only relevant context

Start with PROJECT_MAP.md for nontrivial tasks. Read the affected row and applicable policy, not every guide. Locate exact symbols, inspect relevant callers/tests and widen only when evidence warrants it.
- UI, media, navigation, performance or branding: docs/engineering/ui.md.
- Source, provider, auth, privacy or backend: docs/engineering/security-and-sources.md; read REMOTE_SOURCE_CONFIG.md before changing source configuration or network contracts.
- Substantial features, candidates, release, signing, upgrades: docs/engineering/release.md; read ZEROCHILL_BUILD_LINEAGE.md before substantial feature work or any APK/release work. Verify live lineage.
- Ambiguous workflow, routing or compatibility questions: docs/engineering/workflow.md.
- Usage-conscious checkpoints and measurement: docs/engineering/LEAN.md.
These policies preserve the detailed prior instructions and apply to their respective tasks. Use the relevant .agents/skills/ workflow if supported.

## Scope and usage

Default to Sol medium; follow .codex/config.toml and agent definitions. Handle simple work directly; use scout for bounded read-only searches, builder for scoped implementation, high-reasoning architect/reviewer only for material risk or uncertainty. Avoid duplicate investigations and overlapping edits; request concise evidence, not raw logs. No routine Astra escalation. Report only agents actually used.
Use existing scripts and targeted tests, filter long logs without concealing failures, and avoid broad repeated builds for small iterations. For big UI changes, establish an owner-approved pilot before rollout. Preserve accepted changes and record a short handoff at meaningful checkpoints.

## Non-negotiable protections

- Preserve application ID com.addy37.crazyshitunofficial, signing identity, package paths, existing installs, increasing version codes, compatibility, user data, persisted settings, favorites, history, downloads, backups and working providers.
- Preserve navigation, explicit playback pause, lifecycle, orientation, privacy and account boundaries. Keep slow I/O off the UI thread; measure before claiming performance improvements.
- ZEROCHILL / ZeroChill public branding: OLED black, cyan default, white/cool gray, ZERO white and CHILL cyan, NO LIMITS. ALL CONTENT. Use existing theme roles and all saved appearance choices; respect glass, motion, haptic, system font and insets. Preserve the distinction between devil insignia and full WizardMascotArt character. Do not revive old public branding.
- Preserve tap-only creator gallery entry unless the owner explicitly changes it.
- Diagnose source failures; preserve known-good fallbacks and owner-approved retirements. No executable logic, permissions, class names or local paths in remote source config.
- Keep service-role, signing and private admin credentials out of the app and repository. Verify backend project/environment before changes; preserve auth, authorization, storage and traffic controls. No incidental backend deployment.
- Smart Cache: preserve opt-in, durable progress, pause/cancel, connection, battery, charging, thermal/storage protections and rate limits; foreground playback wins.
- No unnecessary dependencies, broad refactors, or unrelated cleanup.
- Every new feature and bug fix must consider decision-level diagnostics, not only exceptions. Reuse ZeroChillDiagnostics: record bounded typed counts, timings, state transitions and failure classes at meaningful boundaries. Keep high-frequency detail opt-in, omit credentials, raw content identifiers and search text, and test privacy, coverage and resource limits. Do not add a separate logging system without a demonstrated need.

## Implement and validate

Trace bugs to their cause. For features, define acceptance criteria, inspect current implementation, reuse existing components, implement smallest complete change, test realistic failure states and nearby shared paths. Review the complete diff. Use a focused branch and PR for substantial work. Do not rewrite shared history.
Run focused tests first. For broad app changes/candidates, use the CI-equivalent build and required release gates from docs/engineering/release.md. Documentation/config-only work does not require Android builds unless it affects the build system. Do not claim tests that did not run.
For Android gestures and navigation use Maestro, for interactive emulator inspection use Maestro MCP, for deterministic pixel checks use Roborazzi, and for frame, CPU and memory diagnosis use Perfetto. Follow [Android Developer Toolkit](docs/engineering/developer-toolkit.md) for focused runs, offline Shows fixtures and evidence. Keep these jobs outside Fast Beta builds.
Never infer phone acceptance from CI. Preserve current main lineage and prior approved beta changes; increment every installable beta version name/code. Verify package, signer, upgrades, source SHA, run/artifact and direct links. Reuse exact approved artifacts when eligible. Never merge, tag, publish stable, update the updater or deploy backend changes without separate explicit approval.

## Handoff

State what changed, affected files, checks actually run, failures, compatibility/backend impact, PR/commit and exact candidate artifacts if created, pending phone checks, risks and decisions. Keep it concise. Carry authorized implementation through validation and PR when tools support it; do not stop at planning unless requested.
