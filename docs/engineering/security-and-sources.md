# ZEROCHILL: security-and-sources

Task-specific repository policy. Read the relevant sections when routed from AGENTS.md; the root rules remain mandatory.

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
