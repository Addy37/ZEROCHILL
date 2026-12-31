# Video hearts and views

## Rule

For an eligible video, the displayed view count cannot be lower than the heart
count displayed beside it. A heart provides evidence of exposure, even when it
predates native playback counting or arrives before a queued playback upload.

The summary returns the larger of the qualified playback total and the social
heart total. This minimum is an inference from likes, not a claim that another
five-second playback event occurred. It does not add records to the playback
ledger or change view upload deduplication, quotas, or retention.

Unsupported or missing video keys still return no view count. Erome album
hearts, individual clip views, and Bunkr aliases keep their existing identities.
The minimum applies to the combined summary; raw per-clip totals stay separate.

## Cause and fix

The previous view backfill was a one-time correction. The v2 summary still
returned raw playback totals independently of hearts. Android also raised its
optimistic heart count before updating a separately cached view label.

Migration 20261218213048 replaces only the existing v2 summary. Its result
shape, invoker security, grants, legacy social summary, comments, and personal
liked state stay compatible with installed clients.

The Android change passes the visible heart count into a shared view-label
formatter. ShitTok, video detail, and fullscreen update the paired labels in the
same UI turn. The minimum stays local to the surface, so optimistic rollback
and account changes do not pollute the shared cache.

## Deployment and verification

- Base: main at 861db88156345b85a134e5998a072954b0bb0ef4.
- Backend: applied to New Zerochill on 2026-12-18, migration
  20261218213048_zerochill_video_views_at_least_likes.
- Before deployment: 7,811 distinct current/legacy liked keys; 1,019 same-key
  summaries had fewer views than hearts.
- After deployment: all 7,811 same-key summaries passed the minimum.
- Live checks also passed for a distinct valid clip key and invalid/null keys.
- Function security and existing anon/authenticated execute grants stayed intact.
  Supabase security, performance, and health findings did not change.
- Local diff, shell syntax, and workflow YAML checks passed.
- Android tests could not start locally: Gradle and the Android SDK are absent.
  Focused Android and disposable PostgreSQL checks are defined in
  video-count-consistency.yml; their run status belongs in the PR.

The server rule is live. The Android display guard requires an app update and
has not been shipped by this change. No APK, signing, version, remote-source
configuration, or user-data migration is part of this fix.

## Rollback

Restore the original v2 function body from
20261204152753_zerochill_native_video_views.sql through a new migration. There
is no data backfill to undo. Reverting only the app display changes does not
affect persisted settings or playback data.
