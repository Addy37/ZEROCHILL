# ZEROCHILL: workflow

Task-specific repository policy. Read the relevant sections when routed from AGENTS.md; the root rules remain mandatory.

## Operating priorities

1. Follow the user's current request and product decisions.
2. Follow this file.
3. Follow repository documentation that applies to the affected subsystem.
4. Inspect the current implementation before proposing or making changes.
5. Prefer the working app and current code over older chats or stale documentation.
6. Prefer targeted changes over rewrites.

When instructions conflict, follow the higher-priority instruction and report the conflict.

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
