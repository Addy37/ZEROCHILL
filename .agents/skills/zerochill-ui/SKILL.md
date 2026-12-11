---
name: zerochill-ui
description: Modify ZEROCHILL Android UI, appearance, menus, headers, icons, accessibility or motion without broad redesign.
---
Use AGENTS.md and the relevant row of PROJECT_MAP.md. Read docs/engineering/ui.md before changing UI. Inspect the existing component and affected callers, including native/Compose equivalents where relevant. Prefer existing theme, vector, spacing and motion helpers; keep accent, glass, haptic and reduced-motion behavior. For a multi-screen redesign, implement a representative pilot before owner-approved rollout. Test affected states and provide a short phone checklist. Do not build every intermediate edit. Use release policy for an installable candidate.
