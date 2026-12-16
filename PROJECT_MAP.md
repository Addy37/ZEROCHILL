# ZEROCHILL task map

Use this as a starting index, not an exhaustive inventory or evidence of current behavior. Based on stable 8.0.0 (3e5677c9). Verify the actual branch and affected files. Most named classes live below app/src/main/java/com/webapp/crazyshit/; Java/Kotlin package paths are compatibility-sensitive. Search by basename or symbol instead of assuming paths. Resources are in app/src/main/res; unit tests and instrumentation are in the relevant module's test source sets. Do not read every row.

| Task | Start with | Required policy / checks |
|---|---|---|
| Appearance, shared controls, menus, sheets | AppearanceTheme, UiPalette, ZeroChillTypography, ZeroChillUi, ZeroChillMotion, SecondaryScreenChrome, LibraryDestinationChrome, ZeroChillMenu, ZeroChillComposeMenu | docs/engineering/ui.md; relevant accents, glass, motion, insets |
| ShitTok, Your Mix, Following | ChaosFeedView, ShitTokCategoryStrip, ShitTokMixSheet, ShitTokHorizontalSwipe, ShitTokPlaybackOwner | UI policy; preserve independent feed state, creator button and right-side swipe, playback |
| Shows | ShowsHubView, ShowsWatchLaunch, VideoDetailActivity, EmbeddedBrowseArtwork | UI policy; artwork identity, episode and Back behavior |
| OnlyFap, creator galleries | OnlyFapHubView, NativeFeedBrowserActivity, GalleryThumbnailPipeline, BunkrGalleryAdapter, BunkrGalleryActivity | UI policy; viewport ownership, gallery return, source and playback state |
| Playback, transitions, cache | ShitTokPlaybackOwner, ShitTokTransitionSnapshotStore, VideoDetailActivity, NativeMiniPlayer, GalleryVideoCache, ShitTokMediaCache | UI policy; lifecycle, memory, audio owner, explicit pause and fallbacks |
| Smart Cache | SmartCacheActivity, GalleryIndexWorker, SmartCacheStorage, PreparedGalleryThumbnails | UI policy; durable progress, cancellation, resource policies and foreground playback |
| Library, favorites, history | LibraryHubView, FavoritesActivity, LibraryDestinationChrome | UI policy; preserved identity, stored data, selection, scroll position |
| Downloads | DownloadedActivity, VideoDownloadStore | UI policy; duplicate detection, persistent data, Android DownloadManager |
| Search | SearchPanel, GlobalSearchAdapter, NativeCategoryAdapter, SearchPerformanceDiagnostics | UI policy; stale results, selection, filtering and responsiveness |
| Social, profile, comments, messaging | MemberProfilePanel, ZeroChillPublicProfileActivity, ZeroChillMessageActivity, InlineCommentsDialog, CreatorNotificationNavigator | UI policy; security-and-sources policy for account/privacy/backend changes |
| Settings, onboarding, support | SettingsActivity, SettingsComposeScreen, AppearanceComposeScreen, StartupWizardActivity, WizardMascotArt, FeedbackThreadActivity | UI policy; saved preferences, access, settings search |
| Source repair | REMOTE_SOURCE_CONFIG.md, app/src/main/assets/source_config_defaults.json; locate provider by symbol | security-and-sources policy; preserve working sources and bundled defaults |
| Supabase / admin | supabase/, feedbackadmin/; inspect current routing and relevant migrations | security-and-sources policy; verify project, auth, cost, rollback |
| Build, release, upgrade | ZEROCHILL_BUILD_LINEAGE.md, app/build.gradle.kts, .github/workflows/ | release policy; live main/release/candidate lineage, version, signing, approval |
| Android developer toolkit | tools/developer-toolkit/, app/src/toolkitTest/ | [Toolkit runbook](docs/engineering/developer-toolkit.md), Shows fixtures and isolated Actions evidence |
| Performance measurement | AppPerformance, baselineprofile/, tools/run_performance_audit.sh, tools/measure_shittok_cold_start.sh, tools/stress_shittok_runway.sh | UI policy; measure before/after; distinguish device, emulator and static evidence |

## Narrow search

- Run `python3 tools/lean_context.py find FavoritesActivity` for likely source/test file paths.
- For a shared component, inspect the affected call sites with `rg -l 'Symbol' app/src` before reading file bodies.
- Read relevant methods, not entire large classes by default. Follow callers and tests until the change is understood.
- Use `python3 tools/lean_context.py diff main` before handoff (use current verified base ref).
- If a locator is stale, search current code and correct this index only if useful. Do not turn a local task into a repository audit.
