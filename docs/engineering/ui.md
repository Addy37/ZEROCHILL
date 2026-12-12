# ZEROCHILL: ui

Task-specific repository policy. Read the relevant sections when routed from AGENTS.md; the root rules remain mandatory.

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
