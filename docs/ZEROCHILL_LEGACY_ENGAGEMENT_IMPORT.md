# Legacy engagement snapshot (2026-12-06)

Owner-approved one-time aggregate import from the retired Crazyshit Feedback project into New Zerochill. No Auth accounts, user IDs, personal likes, comments, DMs or other user records were copied. No cross-project deduplication, as directed by the owner.

- Source snapshot: 2026-12-06 14:18:30 UTC.
- 3,417 legacy content keys, 5,869 current historical likes, 5,869 inferred view increments.
- Schema migration 20261206141749 was applied on New Zerochill before importing aggregates. The data import is separate from the schema migration; no per-content data is checked into this repository.
- Legacy likes are read-only private aggregates. The existing social summary adds them to live likes, preserving `liked_by_me`, comment count, and API signatures. The existing popularity view adds them to lifetime counts, not recent trends.
- The snapshot insert and inferred view increments were performed in one SQL statement, using inserted rows only and an empty-table guard, so repeating it cannot multiply the imported counts. The legacy table retains the inferred view key and count for reconciliation or rollback.
- Legacy content IDs lack complete video metadata. Identifiable album-only likes were excluded from clip-specific inference; unknown historical keys are assumed to match the existing social key. The original database did not record per-video measured playback. Inferred views must not be interpreted as measured sessions.
- Verified 12,427 combined likes (6,558 live + 5,869 legacy), zero summary/popularity mismatches, zero missing view increments, zero view-below-like records among same-key imports, and no unexpected personal-like flags in an unauthenticated check. RLS enabled, no direct client table access, existing anonymous aggregate access retained. Security advisor reports expected RLS-without-policy on the deliberately backend-only table.
- No APK build, app release, or source configuration change. No background sync. Future likes in the retired project do not automatically carry over.

Rollback requires a reviewed transaction: reverse only the recorded legacy view contributions from the matching totals, restore the previous summary and popularity definitions, then remove the legacy aggregate table. Preserve any subsequent real view increments and current likes. Do not re-run the snapshot against a populated database or replace the live tables.
