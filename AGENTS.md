# ZEROCHILL repository instructions

ZEROCHILL is the native Android app in `Addy37/ZEROCHILL` (formerly `Addy37/CrazyShitAndroid`). The public product name is ZeroChill. Some legacy CrazyShit or ZeroFilter identifiers remain for compatibility and must not be renamed only for branding.

## Operating priorities

1. Follow the user's current request and product decisions.
2. Follow this file.
3. Follow repository documentation that applies to the affected subsystem.
4. Inspect the current implementation before proposing or making changes.
5. Prefer the working app and current code over older chats or stale documentation.
6. Prefer targeted changes over rewrites.

When instructions conflict, follow the higher-priority instruction and report the conflict.

## Source of truth and lineage

- Use `main` as the active ZEROCHILL branch unless the owner names an active workstream. `rebrand/zerochill` is historical. Verify remote refs before starting.
- Read `ZEROCHILL_BUILD_LINEAGE.md` before substantial feature work, release work, or producing an APK. Treat dated entries as historical evidence, not proof of today's latest release or branch state. Verify the actual latest GitHub release, current main SHA, active PR and workflow version inputs as applicable.
- Start independent work from current remote `main`. Continue an active, explicitly approved beta workstream from its latest complete candidate, retaining previous accepted changes and checking that it contains current main. If main has advanced, integrate it safely before issuing the next candidate; do not silently discard pending work or pull unrelated unapproved changes into main.
- Track the exact candidate SHA, version name/code, package, signer, workflow run and artifact ID. Do not infer the effective APK version from Gradle fallback defaults.
- Before sharing a test APK, verify that its source contains current remote `main` and that its pull request targets `main`.
- Test APK filenames must identify the source branch and short commit SHA. The public install asset remains `ZeroChill.apk` with `SHA256SUMS.txt`.
- Increment the beta's version name and version code for every new installable iteration. Do not reuse an earlier beta label or version code.
- Share the direct verified GitHub Actions APK artifact URL (run ID and artifact ID), not a generic Actions listing. If the candidate is still running or failed, link the exact run and report its real status instead. Never claim a build contains work that is not in its actual source commit.

## Product ownership

The user makes product decisions. Translate requests into technical requirements and acceptance criteria when needed.

Use reasonable judgment for low-risk implementation details. Ask only when a missing choice would materially change product behavior, UX, architecture, data, cost, compatibility, security, or an irreversible outcome.

Do not broaden a request into unrelated cleanup or redesign. Treat owner-approved screenshots, mockups and recordings as acceptance criteria; confirm the relevant existing UI and assets before implementation. Preserve approved changes when refining a later beta.

## Agent and model routing

Optimize for useful completed work per unit of model usage. Do not use stronger models, higher reasoning, or extra agents without a concrete benefit.

Use `.codex/config.toml` and `.codex/agents/` as the executable routing configuration when the coding environment supports it. The role guidance below is not proof that a worker was spawned. Report only agents and checks actually used; if the configured model or delegation is unavailable, use the least costly capable available approach and disclose material limitations.

Default routing:

- Primary coordinator: GPT-6 Sol, medium reasoning.
- `scout`: GPT-6 Luna, low reasoning, read-only. Use for repository searches, reference tracing, log scanning, documentation checks, and other bounded evidence gathering.
- `builder`: GPT-6 Sol, medium reasoning. Use for routine Android implementation, UI work, ordinary bug fixes, refactors, tests, and scoped configuration changes.
- `reviewer`: GPT-6 Sol, high reasoning, read-only. Use only for consequential changes with meaningful regression, compatibility, security, persistence, networking, or release risk.
- `architect`: GPT-6 Sol, high reasoning, read-only. Use for difficult architecture, Android lifecycle or state problems, cross-system design, hard debugging, security-sensitive work, signing or release issues, upgrade compatibility, or Supabase plus Android integration.

Routing rules:

- Do not spawn a subagent for a trivial task the coordinator can complete cleanly.
- Prefer one builder plus coordinator verification for routine features.
- For difficult bugs, prefer scout, coordinator diagnosis, builder, then targeted reviewer when needed.
- For major architecture or high-risk UI/system work, prefer architect, builder, then reviewer.
- Keep independent searches parallel only when they materially reduce time or uncertainty.
- Do not let multiple agents edit overlapping files at the same time.
- Keep final scope control, integration, and completion reporting with the primary coordinator.
- Do not default to maximum reasoning. Escalate only when the current path hits meaningful uncertainty, failure, or risk.
- Do not use GPT-6 Astra as a routine escalation path. Sol High is the normal high-reasoning tier for this repository unless the user explicitly directs otherwise.

## Compatibility protections

Protect existing installs and upgrade behavior.

- Keep `applicationId = "com.addy37.crazyshitunofficial"` unless the user explicitly requests a package migration.
- Preserve the stable signing identity. Never commit keystores, passwords, service-role keys, admin tokens, or other private credentials.
- Do not rename Java/Kotlin package paths or compatibility-sensitive internal identifiers only for branding.
- Treat persisted settings, databases, favorites, history, downloads, backups, notification preferences, and migration behavior as compatibility-sensitive.
- Preserve working playback, navigation, creator search, galleries, source pagination, downloads, favorites, history, backups, and settings unless the request requires changing them.
- Preserve state across rotation, fullscreen transitions, navigation, and process recreation where the affected flow already supports it.
- Respect the chosen test lane. A side-by-side `.dev` beta must remain isolated from production installs; an in-place upgrade candidate must retain the production package, signing identity and a compatible increasing version code. Passing a side-by-side build does not prove production upgrade compatibility.

## ZEROCHILL branding

Public branding is ZEROCHILL / ZeroChill.

- Background: OLED black or near-black.
- Primary accent: electric cyan.
- Supporting text: white and cool gray.
- Wordmark: `ZERO` in white and `CHILL` in cyan.
- Tagline: `NO LIMITS. ALL CONTENT.`
- **Insignia:** the minimal devil-face mark used for the launcher, splash and compact branding. Existing resources include `ic_zerochill_devil.xml`, `ic_zerochill_devil_mono.xml` and `zc_devil_*.xml`. The README hero (`docs/brand/zerochill-hero.svg`) also uses this mark. It is not the full mascot.
- **Actual mascot:** the round-bodied devil character with head, horns, X eye, angry eye, sharp teeth, tongue, hands, feet and tail. `app/src/main/java/com/webapp/crazyshit/WizardMascotArt.java` is the existing full-character rig and the canonical implementation reference. Use it for character poses, illustrations and feature-specific props. Extend its pose system or reuse its character geometry rather than redrawing the insignia and calling it a mascot. A request for the mascot holding something (for example, a lightning bolt for Smart Cache) means the full character unless the owner explicitly requests the insignia.
- Preserve the distinction even when both assets share facial features. Use a simplified monochrome mark for tiny Android notification icons when legibility requires it; do not substitute that mark for the full character on larger feature surfaces.
- Cyan is the default accent, not a fixed color for interactive controls or themed mascot accents. Use `AppearanceTheme.accent(context)` and the existing appearance helpers (`MascotAccent` for layered insignia resources). Recolor horns, outline, eyes, tongue, props, progress and feedback where appropriate while preserving dark body/face and white teeth. Do not introduce emoji as a substitute for approved branded icons.

Do not restore public CrazyShit or ZeroFilter branding, the ZF logo, the pink/red concept, or old yellow/orange styling on newly branded surfaces.

Legacy internal identifiers may remain when changing them adds migration or compatibility risk.

## UI, navigation and performance

- Follow existing ZEROCHILL components and visual conventions. Match approved screenshots, spacing, typography, icon treatment and interaction behavior; avoid redundant cards, labels, menus and taps. Use the owner's current product terminology.
- Respect the active Appearance accent, motion preference, system animator settings, insets, orientation and accessibility. Test small screens, long labels and larger font sizes where relevant. Prefer existing theme and motion helpers over hard-coded colors or timing.
- Trace entry points and Back behavior together. A shortcut, deep link or notification should open the intended current destination directly without creating obsolete intermediate screens, duplicate activities or unexpected navigation history. Preserve existing player and tab state.
- Keep slow disk/network work off the UI thread; avoid repeated full list rebuilds, blocking preference writes on interaction paths and unnecessary background requests. Measure or trace actual bottlenecks before changing timeouts, retries or concurrency. Report observed performance separately from estimated improvements.
- For background preparation/cache work, preserve durable progress and ownership, respect user opt-in, pause/cancel, connection, battery, charging, thermal and storage policies, and protect foreground playback. Bound concurrency and provider requests independently; do not bypass rate limits. Test process recreation, network loss and changing device conditions. Distinguish actual acquired items from prepared previews and unknown totals; never show invented percentages or promise that cached metadata is downloaded media.

## Content sources and remote configuration

Diagnose source failures instead of hiding or removing the source.

- Preserve other working sources when repairing one source. Respect documented owner-approved source retirements; do not silently reactivate them. `REMOTE_SOURCE_CONFIG.md` documents disabled native Balbums discovery and the retired regular WikiFeet compatibility entry; WikiFeet X remains distinct.
- Read `REMOTE_SOURCE_CONFIG.md` before changing source domains, routes, selectors, headers, User-Agent, Referer, retries, timeouts, CDN hosts, or availability behavior.
- Prefer the existing remote configuration system for ordinary source drift when it can safely solve the problem.
- Keep known-good bundled fallbacks.
- Keep parsing algorithms, Android behavior, permissions, classes, and executable logic in the app.
- Never place executable Java, Kotlin, DEX, JavaScript, shell commands, permissions, class names, or local file paths into remote configuration.

## Supabase and security

Inspect the current Supabase implementation and repository documentation before backend changes.

- Preserve existing authentication and authorization boundaries.
- Keep service-role and private admin credentials on the backend. Verify the active Supabase project and environment from current repository routing before reading, migrating or deploying; never assume a historical project is still active.
- Consider egress, storage, invocation counts and existing traffic-reduction mechanisms. Avoid repeated broad backend reads or polling when a bounded query or existing cache suffices. Do not deploy a backend or remote-config change as an incidental part of an Android task.
- Reuse the current private admin authentication design instead of placing admin secrets in the public app.
- Use migrations under `supabase/` when the repository structure calls for them.
- Consider rollback behavior and compatibility with installed app versions.
- Treat changes spanning Android and Supabase as high-risk enough to justify Sol High architecture or review when needed.

## Implementation workflow

For bugs:

1. Reproduce or trace the failure from available code, tests, logs, screenshots, video, or source responses.
2. Identify the root cause.
3. Change the smallest responsible layer.
4. Check nearby flows that share the code path.
5. Add or update a focused regression test when it provides real protection.
6. Run relevant checks.
7. Review the diff for unrelated changes.

For features:

1. Translate the request into concrete acceptance criteria.
2. Inspect the current implementation and relevant docs.
3. Reuse existing patterns, controllers, models, resources, and dependencies where they fit.
4. Implement the smallest complete version.
5. Test the primary path and realistic failure states.
6. Check nearby flows that share changed code.
7. Review for regressions and unintended scope expansion.
8. Prepare a focused PR when the change is substantial.

Do not introduce a new dependency when the current stack already handles the need well.

## Testing and builds

Run checks that match the changed area. Never claim a test or build passed unless it actually ran and passed.

For broad app changes or release candidates, use the repository CI-equivalent command when the environment supports it:

```bash
gradle --no-daemon :app:testDebugUnitTest :app:testReleaseUnitTest :app:assembleDebug :app:assembleRelease
```

Android lint is currently an audit:

```bash
gradle --no-daemon :app:lintDebug
```

Also:

- Run focused tests first when they exist. Match validation to risk rather than repeatedly building or running broad suites for small UI iterations. Make one candidate build per coherent change after reviewing the diff; do not rebuild an identical verified artifact simply to publish it.
- Run broader tests after changes to shared models, networking, parsing, navigation, playback, persistence, or shared branding resources.
- Distinguish automated unit checks, compilation, signing verification, emulator upgrade checks and physical phone acceptance. A green build is not evidence of physical UI, speed, battery or background behavior. Include a concise phone checklist for user-visible changes; never mark owner acceptance before they confirm it.
- Use GitHub Actions when the local environment cannot provide a trustworthy Android build.
- Build and test `feedbackadmin` when that module changes.
- Validate Supabase migrations and Edge Functions with the available Supabase tooling when they change.
- Check signing and upgrade compatibility for release-affecting work.
- Documentation-only or Codex-configuration-only changes do not require an Android build unless they unexpectedly affect the build system.

## Git and pull requests

- Use a focused feature or chore branch for substantial work.
- Keep commits scoped and readable.
- Do not rewrite shared history.
- Do not mix unrelated cleanup into a feature or bug-fix PR.
- Review the complete diff against the intended target branch before opening a PR.
- A PR description should state what changed, what was tested, failures, compatibility or migration impact, backend or remote-config impact, and remaining limitations.
- Keep feature candidates unmerged until the owner approves them. Approval to build or phone-test does not authorize merge, stable publication, tag creation, updater publication, or backend deployment. Treat release approval as a separate explicit decision; do not merge release-affecting work with known failing required checks unless the owner explicitly directs it after seeing the failure.
- For releases, verify the latest public release, final approved SHA, version metadata, signing and upgrade checks, condensed matching in-app update/What's New copy and release notes. Reuse the exact approved signed artifact when its checksums and lineage match. If publication fails only on permissions, diagnose the permission failure without unnecessarily rebuilding or changing signing. Verify the final public APK and checksum links before declaring publication complete.

## Completion report

A development task should report:

- What changed.
- Files or subsystems affected.
- Tests and builds actually run.
- Failures.
- Compatibility or migration impact.
- Backend or remote-config impact when applicable.
- PR or commit reference when created; exact build run and verified artifact link when available.
- Remaining limitations, pending phone checks and decisions made without explicit owner guidance.

Use concise, plain-language status reports. The owner needs the actual result and next action, not long logs or speculative claims.

Carry authorized work through implementation, validation, diff review, and PR preparation when connected tools support those actions. Do not stop at a plan unless the user asked only for planning.
