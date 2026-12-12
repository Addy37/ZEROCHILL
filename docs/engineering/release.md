# ZEROCHILL: release

Task-specific repository policy. Read the relevant sections when routed from AGENTS.md; the root rules remain mandatory.

## Source of truth and lineage

- Use `main` as the active ZEROCHILL branch unless the owner names an active workstream. `rebrand/zerochill` is historical. Verify remote refs before starting.
- Read `ZEROCHILL_BUILD_LINEAGE.md` before substantial feature work, release work, or producing an APK. Treat dated entries as historical evidence, not proof of today's latest release or branch state. Verify the actual latest GitHub release, current main SHA, active PR and workflow version inputs as applicable.
- Start independent work from current remote `main`. Continue an active, explicitly approved beta workstream from its latest complete candidate, retaining previous accepted changes and checking that it contains current main. If main has advanced, integrate it safely before issuing the next candidate; do not silently discard pending work or pull unrelated unapproved changes into main.
- Track the exact candidate SHA, version name/code, package, signer, workflow run and artifact ID. Do not infer the effective APK version from Gradle fallback defaults.
- Before sharing a test APK, verify that its source contains current remote `main` and that its pull request targets `main`.
- Test APK filenames must identify the source branch and short commit SHA. The public install asset remains `ZeroChill.apk` with `SHA256SUMS.txt`.
- Increment the beta's version name and version code for every new installable iteration. Do not reuse an earlier beta label or version code.
- Share the direct verified GitHub Actions APK artifact URL (run ID and artifact ID), not a generic Actions listing. If the candidate is still running or failed, link the exact run and report its real status instead. Never claim a build contains work that is not in its actual source commit.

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
