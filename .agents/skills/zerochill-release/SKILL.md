---
name: zerochill-release
description: Prepare or verify ZEROCHILL beta APKs, build lineage, signing, upgrades, GitHub release candidates or stable publishing.
---
Read docs/engineering/release.md and ZEROCHILL_BUILD_LINEAGE.md. Verify current remote main, candidate ref and prior distributed version codes; do not rely on fallback Gradle values. Use existing workflows and signature/upgrade gates. Reuse the exact verified artifact when eligible; never rebuild solely because publishing permissions failed. Report exact commit, run, artifact, package, version and verification status. Stable publication, tags, merge and updater changes need explicit owner approval. Never infer phone acceptance from CI.
