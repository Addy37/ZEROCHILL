# ZEROCHILL build lineage

## ZEROCHILL 9.3.0 stable

Published v9.3.0 (code `9003004`) at `1054976a2743631e5a8408522f99064ee0d97333`.
PR #589 merged the tested source `3e4c56ab377640434a22fa8e586c43268fc6de4c`
from `fix/reports-and-requests-20261228` on the 9.2.0 line, based on
`ebe95436cbee8ab2c8ab3580f93d48b76bc960c9`. It supersedes `f41486b2`
(code `9003000`), `daf286cf` (code `9003001`), `c0707833` (code `9003002`)
and `2d1d4094` (code `9003003`).

The [full verification run](https://github.com/Addy37/ZEROCHILL/actions/runs/52442127818)
passed 3,003 tests in each variant with three live provider checks skipped.
Both Android 15 in-place upgrades passed from 9.2.0 (`9002006`)
and 9.1.0 (`9001009`). The package, signing certificate and saved data
remained intact. PR #590 [published the verified APK](https://github.com/Addy37/ZEROCHILL/actions/runs/52450201482)
from [artifact 18113398999](https://github.com/Addy37/ZEROCHILL/actions/runs/52442127818/artifacts/18113398999)
without rebuilding it. The [public release](https://github.com/Addy37/ZEROCHILL/releases/tag/v9.3.0)
and stable updater metadata were verified after publication.

APK SHA-256 `562f2b3953f55c06c1faa28d0f433cc59e3e2f2295c13a8c14fc2133e7665b7b`.

Live provider availability, memory pressure and physical phone checks
remain open. No backend migration or source configuration change was made.

## ZEROCHILL 9.2.0 stable

Owner approved Beta 5 at `77945653c40ee2a10dd3ea49be89a56f52039a18`
from PR #584, merged at `b75649c3`. Stable code `9002006` follows
Beta 5 code `9002005` from run `50536394633`, artifact `17330045964`.
Validate both complete suites and upgrades from that APK and published
9.1.0 before promoting the signed stable artifact unchanged.

## ZEROCHILL 9.2 Collection Origin beta

`feature/9.2-collection-origin` starts from published 9.1 lineage on
`main` at `861db88156345b85a134e5998a072954b0bb0ef4`. The Fast Beta
uses `9.2.0-beta.1` (code `9002001`) and verifies an in-place upgrade
from published `v9.1.0` (code `9001009`). Collection evidence is
recovered on-device and stored in a disposable private cache. Collection
memberships, custom covers, backup data and synchronization retain their
existing formats. This workflow prepares a signed phone-test artifact.

Beta 2 (code `9002002`) follows the signed Beta 1 from run `50429315194`,
artifact `17285579123`, and prioritizes the verified gallery or album for
each saved provider. The candidate tests in-place upgrades from both
stable 9.1.0 and the distributed Beta 1.

Beta 3 (code `9002003`) continues Beta 2 (`f4071972`, run `50441691400`,
artifact `17290644969`). It tests in-place upgrades from stable 9.1.0
and that exact signed Beta 2. The legacy fixture keeps creator and album
evidence separate from the saved videos, in history and gallery snapshots.

Beta 4 (code `9002004`) continues the distributed Beta 3 (`61147de1`,
run `50507302580`, artifact `17318131335`). Fast Beta checks in-place
upgrades from that signed APK and stable 9.1.0. Focused checks cover
Smart Cache worker turnover, isolated password recovery and existing
collection origins. Phone acceptance remains pending.

Beta 5 (`9.2.0-beta.5`, code `9002005`) continues [Beta 4](https://github.com/Addy37/ZEROCHILL/actions/runs/50526293275/artifacts/17326015094)
at `741c4d022812efdb1d7f6c8df890cc5cc144f7b4`. Fast Beta verifies the
archive and APK digests before upgrading the distributed Beta 4, and
also checks stable 9.1.0. This candidate addresses #576 and carries only
the Android changes and tests from #583 (`11fb6d6a`). Signing, storage,
updater and backend configuration remain unchanged. [PR #584](https://github.com/Addy37/ZEROCHILL/pull/584)
tracks the exact candidate, evidence and original phone checklist.

## ZEROCHILL 9.1.0 release candidate

`release/zerochill-9-1-0` continues signed `9.1.0-beta.9` from PR #575,
source `857d8b71f4be3cd4c2c5706d814cb0c5e52a7179`, code `9001008`,
run `50304905719`, artifact `17231552128`. The stable candidate uses
code `9001009`. Full Debug and Release suites, production signing checks,
and in-place upgrades from `9.0.0` and the exact distributed Beta 9 APK
must pass before publication. Publish the verified APK unchanged as
`ZeroChill.apk` with `SHA256SUMS.txt` after owner approval.

## ZEROCHILL 9.0.0 — The Overdrive Update

`release/zerochill-9-0-0` promotes the approved `8.4.0-beta.44` feature set
from PR #571, source `4ffbf3108a9541e0515ae4453d5dc526ce7769e2`,
code `8039045`, run `50055379171`, artifact `17117703314`.
The stable build uses code `9000000` and requires full Debug and Release
tests, signature checks and in-place upgrades from the published
`8.0.0` (code `8000000`) and signed Beta 44. Publish the verified APK
unchanged as `ZeroChill.apk` with `SHA256SUMS.txt`.

## ZEROCHILL 8.4.0 Beta 44 collection artwork

`fix/collection-artwork` continues signed Beta 43 from PR #570,
source `f0861ac315a406a4e1a93a833feac697fb641b81`, code `8039044`,
run `50051664861`, artifact `17116642629`. This candidate uses
`8.4.0-beta.44` and code `8039045`. Fast Beta checks saved media
and album cover recovery, visibility, lifecycle, provider fallbacks,
Library navigation, diagnostics and versions. No changes to collection
storage, package, signing identity, backend or provider configuration.
Phone verification and full release qualification remain pending.

## ZEROCHILL 8.4.0 Beta 43 album discovery

`feature/album-discovery` continues signed Beta 42 from PR #569,
source `e4e9f03c3a180760873cee952f981ce9a47610b3`, code `8039043`,
run `49978623395`, artifact `17082003690`. This candidate uses
`8.4.0-beta.43` and code `8039044`. Fast Beta checks Spotlight file
matches, in-album search and paging, private live album links in My
Collections, backup compatibility, sharing boundaries, diagnostics
and versions. Existing collection data remains readable. Package,
signer, backend and provider configuration are unchanged. Phone
verification and full release qualification remain pending.

## ZEROCHILL 8.4.0 Beta 42 public creator covers

`fix/profile-creator-covers` continues signed Beta 41 from PR #568,
source `d974fda3dc6d655a7055101b8f30071c52b16518`, code `8039042`,
run `49973849105`, artifact `17079338043`. This candidate uses
`8.4.0-beta.42` and code `8039043`. Fast Beta checks public creator
portraits, scrolling, cancellation, provider matching, media previews,
account isolation, diagnostics and versions. Package, signer, provider
configuration and saved data are unchanged. Phone verification and
full release qualification remain pending.

## ZEROCHILL 8.4.0 Beta 41 profile media phone candidate

`fix/profile-media-recovery` continues the signed Beta 40 from PR #567,
source `ff624eb83da72fd06ee86a5e1ed6ce49e5980eb6`, code `8039041`,
run `49970409747`, artifact `17079195281`. This candidate uses
`8.4.0-beta.41` and code `8039042`. Fast Beta covers profile previews,
account isolation, player attachment, lifecycle, diagnostics and versions.
Package, signer, provider configuration and saved data are unchanged.
Live phone verification and full release qualification remain pending.

## ZEROCHILL 8.4.0 Beta 40 Overdrive splash phone candidate

`feature/overdrive-splash` continues Beta 39 from PR #566, source
`99662e8203aaf2404aae32b45770c403ba4f019e`, code `8039040`, run
`49956332573`, signed artifact `17072131701`. This candidate uses
`8.4.0-beta.40` and code `8039041`. Fast Beta covers the 750 ms launch,
saved accents, reduced motion, startup routing and version checks. Package,
signing, providers and user data are unchanged. Phone acceptance and full
release qualification remain pending.

## ZEROCHILL 8.4.0 Beta 39 gallery watermark phone candidate

Draft PR #566 (`feature/gallery-badges`) continues the approved Beta 38
from #565, source `2aca2d398131c18a62b455ddd2c6ac657f5279a9`, code `8039039`,
run `49952335197`, artifact `17070881569`. This candidate uses
`8.4.0-beta.39` and code `8039040`. Fast Beta covers gallery watermarks,
source identity, layout, artwork and favorites. No changes to package,
signing, provider requests or saved data. Phone review and full release
qualification remain pending.

## ZEROCHILL 8.4.0 Beta 38 welcome and Live Dock phone candidate

Draft PR #565 (`feature/welcome-dock`) builds on the owner-approved Beta 37
from #564, source `18a16a77673d61185b80520ebc6264e924447909`, code `8039038`,
run `49948378264`, artifact `17067942642`. This candidate uses
`8.4.0-beta.38` and code `8039039`. Fast Beta covers the tour, release
highlights, dock and updater. The separate accelerated toolkit exercises
the UI with offline fixtures and a disposable package. It does not install
a signed update. Package, signing, providers and saved content are unchanged.
Phone testing and full release qualification remain pending.

## ZEROCHILL 8.4.0 Beta 37 Library phone candidate

Draft PR #564 (`feature/library-fit`) continues Beta 36 from #563,
source `facb95b2ce551a112c89b0b7c6e7ca08b68948ac`, code `8039037`,
run `49940096708`, artifact `17064193691`. The approved Library
layout at `f0305e98` moves Continue Watching above collections and Smart
Cache below saved media. This candidate uses `8.4.0-beta.37` and code
`8039038`. Package, signing, providers and storage are unchanged.
Fast Beta checks the Library and shared header. Phone testing and full
emulator upgrade checks remain pending.

## ZEROCHILL 8.4.0 Beta 36 home shelves phone candidate

Draft PR #563 (`feature/home-shelves`) builds on the owner-approved Beta 35
from #562, source `d815624ed6ca6e42a9aa296bde4885aea216c4ca`, code `8039036`,
run `49932343584`, artifact `17062420335`. The later #562 head `c2bb8176`
only adjusted tooling. This candidate uses `8.4.0-beta.36` and code `8039037`.
It refines OnlyFap home, Continue Watching and This Week. Shelf dismissal
sets an optional history flag and preserves playback position. No provider,
package or signing change. Fast Beta and the separate offline Android
shelves journey run on the PR. Phone review pending.

## ZEROCHILL 8.4.0 Beta 35 Shows end screen phone candidate

Draft PR #562 (`feature/cinematic-player`) follows the tested Beta 34
`e7ee3831ff0304658de44d90f4523837523ddfcb`, run `49922502305`,
artifact `17055454989`, code `8039035`. The new candidate uses
`8.4.0-beta.35` and code `8039036`. Shows now shades the full screen
through the cutout and replaces the controls with a responsive five-second
Up next view at completion. Package, signer, providers and storage stay
unchanged. Fast Beta and the separate player journey remain on the PR.
Phone review pending.

## ZEROCHILL 8.4.0 Beta 34 cinematic player phone candidate

Draft PR #562 (`feature/cinematic-player`) continues signed Beta 33 at
`62c118d2c9285d41804e6960a5c80f2ffebe48e9`, run `49920570252`,
artifact `17056712013`, code `8039034`. The candidate uses `8.4.0-beta.34`
and code `8039035`. The emulator caught a stale paused scrubber on rotation
after the Beta 33 build started. Media3 now refreshes the timeline as the
overlay opens. Only the offline test host needed a rotation configuration
change. Current main remains `01e999e33d24d40466a113a5ff812628b20a39ac`.
Keep Beta 33 internal. Phone review pending on the corrected build.

## ZEROCHILL 8.4.0 Beta 33 cinematic player internal candidate

Draft PR #562 (`feature/cinematic-player`) continues #561 at
`7edf0e0964f7b155744d06d089fb42470c0e9b69` including current main
`01e999e33d24d40466a113a5ff812628b20a39ac`. Signed Beta 32 came from
run `49911605028`, artifact `17053028028`, code `8039033`. The candidate
uses `8.4.0-beta.33` and code `8039034`. Landscape controls and the optional
queue overlay a fixed picture. Shows, Library and eligible creator videos
can minimize to Live Dock. The handoff is account-bound and in memory.
No backend, source configuration, signer or package changes. Fast Beta
and a separate offline player journey are tracked on the PR. Phone review pending.

## ZEROCHILL 8.4.0 Beta 32 Live Dock and Appearance phone candidate

Draft PR #561 (`feature/live-dock-studio`) continues #560 at
`0894908292310b1ae0e442c10c9bcd93242e5abb` including main
`01e999e33d24d40466a113a5ff812628b20a39ac`. Signed Beta 31 came from
`5f9fca987bd77153c33bbab6dc3656dd8408a10e`, run `49897920986`,
artifact `17047116138`, code `8039032`. The candidate uses `8.4.0-beta.32`
and code `8039033`. It adds gesture controls and a shared dock preview with
saved themes. Appearance preferences remain compatible and backups merge
new theme entries. No provider, backend or signer changes. Fast Beta and
separate offline Maestro checks are tracked on the PR. Phone approval pending.

## ZEROCHILL 8.4.0 Beta 31 Spotlight artwork phone candidate

Draft PR #560 (`feature/spotlight-artwork`) continues #559 at
`d00d225a00a76798886b71ed3fb082856df7c6a2` including main
`01e999e33d24d40466a113a5ff812628b20a39ac`. Signed Beta 30 came from
`e4dc968867c7b07d449ad7a48d5f8d7ea80c87dd`, run `49888808701`,
artifact `17043615882`, code `8039031`. The candidate uses `8.4.0-beta.31`
and code `8039032`. It fits album covers and moves creator favorites off
the artwork. The PR tracks Fast Beta and separate offline Maestro evidence.
No provider, backend, storage or signer changes. Phone approval pending.

## ZEROCHILL 8.4.0 Beta 30 Spotlight tabs phone candidate

Draft PR #559 (`feature/spotlight-tabs`) continues the approved Beta 29 in #558
at `1e2ac123a6022207f81c11590cff36fde0bb7ca0`, including current main
`01e999e33d24d40466a113a5ff812628b20a39ac`. The signed Beta 29 baseline is
run `49879348545`, artifact `17037614819`, code `8039030`. Beta 30 uses
`8.4.0-beta.30` and code `8039031`. The seven focused tabs share All’s card
styling and retain their own filters and full result lists. The PR tracks
Fast Beta verification and a separate offline Spotlight emulator run.
No provider, backend, storage or signing changes. Phone approval pending.

## ZEROCHILL 8.4.0 Beta 29 Spotlight phone candidate

Draft PR #558 (`feature/spotlight-3`) follows the approved Beta 28 in #557
at `484d80717c2cdda4bf4bb20cc1fb359b97602729`, including current main
`01e999e33d24d40466a113a5ff812628b20a39ac`. The Beta 28 baseline is
run `49841795670`, artifact `17019534052`, code `8039029`. Beta 29 uses
`8.4.0-beta.29` and code `8039030`. All uses local suggestions until
submission. Existing tabs retain live search. Spotlight reads legacy
recents and adds device-local source tags, pins, recent creator shortcuts
and a private session toggle. The PR tracks signed candidate verification
and a separate offline emulator run. No provider, backend or signer changes.
Phone approval and stable publication remain separate decisions.

## ZEROCHILL 8.4.0 Beta 28 Following phone candidate

Draft PR #557 (`feature/following-rotation`) continues #556 at
`e6928c9783dfaafcd81164001f25523f5a9ff5a0`, including main at
`01e999e33d24d40466a113a5ff812628b20a39ac`. The signed Beta 27 baseline
is `e447be91815f518f9b759812d9bb7f754e02a65f`, run `49832009945`,
artifact `17017371048`, code `8039028`. Beta 28 uses `8.4.0-beta.28`
and code `8039029`. Following spaces playable upcoming clips across creator
arrivals while retaining the current player and swipe history. The PR records
the candidate and separate offline device checks. No provider, backend, data
format or signing changes. Phone review and stable publication remain separate.

## ZEROCHILL 8.4.0 Beta 27 ShitTok phone candidate

Draft PR #556 starts at the approved Beta 26 from #555, commit
`0efb3d1ae79db9a9e268dfcfc6c845db4ee9c3a8`, including main at
`01e999e33d24d40466a113a5ff812628b20a39ac`. The signed Beta 26 baseline
is run `49809062232`, artifact `17006656810`, code `8039027`.
The next candidate is `8.4.0-beta.27`, code `8039028`, on
`feature/shittok-gestures`. It keeps creator taps and adds a leftward pull
from the right quarter of eligible videos. The shared gallery handoff runs
on release only. See the PR for validation, including the separate offline
ShitTok toolkit scenario. No backend, saved-data or signing changes.
Phone review and any stable publication remain separate decisions.

## ZEROCHILL 8.0.0 Beta 14 release-readiness candidate

Continues the staged fixes at `327fe299e83aae49fc61bb5ffa2eb963193ace51` and signed
Beta 13 `301fb5387e3bdef51aa67835bcd87be5da6cd94f`, run `47655738996`, artifact
`15990960724`. Beta 14 uses version `8.0.0-beta.14` and code `7999015`.
It defers gallery player creation until resume and limits the creator preload lookup
to active sessions. The stable release notes and bundled What's New describe swiping
between feeds and tapping to open creator galleries. The candidate workflow checks
the production package and signer and verifies upgrades from published 7.7.2 and
the exact signed Beta 13. Draft PR #525 targets main. Stable publication and merge
require owner approval after phone testing.

## ZEROCHILL 8.0.0 Beta 13 foreground playback lifecycle (unapproved candidate)

Continues signed Beta 12 `940f34e531a35e31f14a980580c09890c7f12d52`, run `47651101842`,
artifact `15988059115`. Candidate `8.0.0-beta.13` / `7999014` verifies
the production signer and upgrades from stable 7.7.2 and exact Beta 12.
Owner approved category swipes across the usable video surface, preserving
system edge exclusions and tap-only creator access. Beta 12 diagnostics
showed eight successive runtime-check errors (Media3 1004) after resume
across three providers. Each rebuilt pool now receives its own load
controller and allocator; old asynchronous preloader teardown retains its
own controller. Exact device exception site remains unconfirmed; bounded
code-site diagnostics distinguish subsequent runtime-check failures without
recording exception messages or media URLs. No backend, data, package or
signing changes. Draft PR #525 stays unpublished; physical acceptance pending.

## ZEROCHILL 8.0.0 Beta 12 creator session correction (unapproved candidate)

Continues signed Beta 11 `b9b67e7ec86724174305013ef0df754d71cbf332`, run `47649295910`,
artifact `15987657436`. Candidate `8.0.0-beta.12` / `7999013` verifies
the production signer and upgrades from stable 7.7.2 and exact Beta 11.
Viewer uses the same conservative Smart Cache identity resolver as the grid,
retaining the session ownership check. Vertical timing samples are retired
on category/lifecycle changes and already-rendered selection settlement.
Hero qualification logs classify dimension rejection, cancellation, HTTP,
IO and other load/decode errors without relaxing portrait requirements.
No backend, schema, package or signing changes. Tests and physical acceptance
pending. Draft PR #525 continues the approved beta workstream; no publication.

## ZEROCHILL 8.0.0 Beta 11 playback diagnostics (unapproved candidate)

Continues signed Beta 10 (`dc8b2188a485fa29337629a6dffde4283ab73dd3`,
run `47578447160`, artifact `15986725200`). Beta 11 uses version code
`7999012`; verify production signing and upgrades from stable 7.7.2 and
Beta 10. The separate diagnostics candidate branch preserves draft PR #523.
The added, process-local opt-in history records swipe handoffs, gallery entry,
media resolution and recovery without raw media URLs or exception messages.
Retire swipe-to-creator-gallery and its speculative preview work; retain tap
entry, existing category swipe zone, vertical paging and normal gallery return.
No playback policy or backend changes. Physical acceptance remains pending.

`main` is the active source for development and test APKs. The signed 7.3.0 release and its device-approved changes are on `main`. Historical branches and release records below are rollback references.

## ZEROCHILL 8.0.0 Beta 10 release readiness

Continues owner-approved Beta 9 at `c4ab131ea78988314b077259d5182b261fb81d93`
on draft PR #523. The workstream includes remote main
`f9c464e11e25b9906b131ccca226358a7c1d24e5` and the stacked audit fixes
from PR #524 at `d0d6b2d1615216b7a4b88740753cd2e664ddeb33`.

Candidate `8.0.0-beta.10` / `7999011` uses the production package and signing
identity. The workflow checks in-place upgrades from published 7.7.2
and the exact signed Beta 9 archive (run `47556460208`, artifact
`15948800773`). Stable `8.0.0` reserves Android code `8000000`.

OnlyHaven consumers keep provider pagination even when a page has no eligible
media. Following checks deferred creators again as cached inventory or index
ownership changes. Account refresh uses a conditional write against the
originating local session. The gallery return keeps the fitted-frame handoff
and clears the frozen frame when the live render is delayed or interrupted.

See [Beta 10 release checks](docs/ZEROCHILL_8_BETA_10.md) for the OnePlus
procedure, EFukt triage and deferred audit findings. Live creator notifications
and physical playback acceptance are pending.

## ZEROCHILL 8.0.0 Beta 9 OnlyHaven content integrity

Continues owner-approved Beta 8 at `8d5f7813fbee70c74c3e0e557fb40cf205477605`
on draft PR #523. Candidate `8.0.0-beta.9` / `7999010` uses the existing
production application ID and signing identity. The signed workflow verifies
in-place upgrades from stable 7.7.2 and exact signed Beta 8
(run `47553225427`, artifact `15946891942`).

OnlyHaven uses post records for gallery admission and limits HTML recovery to
creator-scoped post evidence when the API fails. Creator galleries repair
known site assets and duplicate storage variants as their snapshots are restored.
Creator update tracking reuses existing seen history and inbox read state.
Physical-device verification of gallery and notification reports is pending.

## ZEROCHILL 8.0.0 Beta 8 final motion corrections

Continues signed Beta 7 `7fde7f196474f68a8319d4ea024dacc2b4c2744e` on
draft PR #523, retaining the test-only follow-up. Candidate
`8.0.0-beta.8` / `7999009` uses the production package and signer.
The existing workflow verifies in-place upgrades from 7.7.2 and exact
Beta 7 (run `47546324959`, artifact `15943856338`).

The gallery return waits for a fitted live frame. Creator swipes decode
bounded cached artwork before binding and share the initial tile and
banner artwork with the destination. Physical-device validation is pending.

## ZEROCHILL 8.0.0 Beta 7 motion continuity

Continues approved `a45b6ab870463c3854a9743ff073ddc621387db4` on draft PR #523.
Candidate `8.0.0-beta.7` / `7999008` uses the production package and signing
identity. The signed workflow verifies upgrades from 7.7.2 and the exact
signed Beta 6 APK (run `47540179499`, artifact `15941078973`).

The ShitTok gallery swipe prepares one selected creator from the existing
gallery index and snapshots, with bounded cache-only thumbnail binding.
Entry and return reuse the actual gallery and feed frames. Category
transitions share progress between video, labels, underline and action
controls, and preserve the existing playback sessions and player budget.
Physical acceptance, including OnePlus frame pacing, is pending.

## ZEROCHILL 8.0.0 Beta 6 active header controls

Continues owner-approved Beta 5 `4f64d3f9a4e72ff78501082f4e4e8bd8e1d4d9ce` on draft PR #523.
Candidate `8.0.0-beta.6` / `7999007` preserves the production package
and signer. Upgrade checks use published 7.7.2 and exact signed Beta 5
(run `47536386529`, artifact `15939298504`, APK SHA-256
`dd37683f0ea9ad2008c40310cb9a66d5e6fb2aef815a1820464e4915b7552147`).

Only the selected tab shows its chevron or refresh control. Invisible
slots retain the approved label geometry and cannot be tapped or focused.
A 160ms fade and small upward entrance run after a committed tab change,
respecting motion settings. Cancelled swipes retain the current control.
No changes to playback, gesture routing, preferences, backend or source
configuration. Validation pending.

## ZEROCHILL 8.0.0 Beta 5 ShitTok header refinement

Continues Beta 4 `2703bef5cda9d8ed778c1110867bb6f6eb9d6f4f` on draft PR #523.
Candidate `8.0.0-beta.5` / `7999006` preserves the existing production
package and signer. Upgrade checks use published 7.7.2 and signed Beta 4
(run `47534214602`, artifact `15938657571`, APK SHA-256
`24573321c49b0d0d7d2878e46785edd76dd030b39a35acc51c3788c2b86d29bc`).

Refine the 17sp header with stronger selected type, muted inactive labels
and chevrons, thinner artwork, a shorter underline closer to text, a
readability gradient and color interpolation during existing category
drags. Chevron rotation follows sheet visibility; refresh gets a brief
tap animation. Motion settings are respected. No changes to feed or
gesture logic, persisted settings, or backend. Validation pending.

## ZEROCHILL 8.0.0 Beta 4 ShitTok sheet polish

Continues owner-approved Beta 3 `470ec2f3df7e58c3c1e6f5e48b1fa87f824a1157` on draft PR #523.
Candidate `8.0.0-beta.4` / `7999005` uses the existing production
package and signer. Upgrade baselines are published 7.7.2 and the exact
signed Beta 3 APK (run `47528570042`, artifact `15936193485`,
APK SHA-256 `bdc529eb0b0a17421b35879e8d1be6676e7ba3328a76bd1ca6cf223e3271466e`).

Rename the ShitTok Explore tab to OnlyFap, retaining the stored selection
and original content categories. Both header chevrons use the same
native bottom-sheet presentation. Your Mix retains immediate source
switches; OnlyFap applies one category on Done. No changes to gestures,
playback, source behavior, dedicated OnlyFap, or backend. Tests, signed
candidate verification and physical acceptance are pending.

## ZEROCHILL 8.0.0 Beta 3 ShitTok interactions

Draft PR #523 continues the owner-approved Beta 2 head `9834f8ad` and includes
the prepared header commit `34fdbd7a`. Candidate `8.0.0-beta.3` / `7999004`
uses the production package and signing key. The signed workflow verifies
in-place upgrades from published 7.7.2 and the exact signed Beta 2 candidate
(Actions run `47519775002`, artifact `15932479403`).

On the video surface, horizontal drags starting in the left 75% page between
Explore, Following, and Chaos. The right-side zone keeps the creator gallery
swipe. Vertical paging works across both zones. Category drags reuse retained
frames and cached artwork while Beta 2's playback owner prepares the destination.
Physical-device acceptance is required before the OnlyFap integrity work starts.

## ZEROCHILL 8.0.0 Beta 2 ShitTok performance

Draft PR #523 continues from signed Beta 1 candidate
`80921da3c35284a5ece63e0da251e8b044446a60` on main baseline
`f9c464e11e25b9906b131ccca226358a7c1d24e5`. The candidate is
`8.0.0-beta.2` / `7999003` with the production package and signing key.
The signed workflow checks upgrades from published 7.7.2 and the exact
Beta 1 replacement candidate (Actions run `47465171998`, artifact
`15909800036`). The Beta 1 upgrade fixture includes a nondefault Your Mix
selection and the local Following tab preference.

Following uses locally prepared inventory and bounded provider acquisition
with creator rotation. ShitTok can prepare an inactive feed through its retained
category and playback infrastructure. Physical-device performance and owner
acceptance are pending.

## ZEROCHILL 8.0.0 Beta 1 Your Mix and Following

The beta starts from remote main `f9c464e11e25b9906b131ccca226358a7c1d24e5`.
Candidate `8.0.0-beta.1+2` uses code `7999002`, above published `7.7.2`
(`7007902`) and below the 8.0.0 stable version range. The candidate uses the
production Android package and existing signing key. The branch-scoped Actions
workflow records the exact build revision and verifies the signed APK and an
in-place upgrade from v7.7.2.

Your Mix saves an install-local Chaos source mask. Following uses the local
Favorite Creators catalog, prepared gallery snapshots and foreground provider
pages. Both run through ShitTok admission and playback. The beta requires no
new backend, remote source configuration, account or data migration. Physical
phone acceptance is pending. Build metadata `+2` distinguishes the replacement
candidate from the initial `7999001` build, which lacked the in-feed Following
refresh control.

## ZEROCHILL 7.7.2 native video views

7.7.2 is a patch release from PR #521, based on published 7.7.1
(`28a57184fd85eef5acba42786ffb88ac6e990d24`). Android code `7007902`
is above the signed view-count beta `7.8.0-beta.1` / `7007901` from
`b45dcfc28c7094570b197f77514bc3dc97a470fe`, Actions run `47361423733`,
artifact `15854122929`. The release retains the production package and signer.

The owner approved the additive migration, which was applied and verified
on New Zerochill under production version `20261204152753`. The file now
uses that migration version to match the production ledger. Both social
summary contracts were verified in production under the anonymous role.
The stable Android release uses the existing New Zerochill routing and
legacy analytics remains disabled.

## ZEROCHILL 7.7.1 release regression recovery

Approved Beta 4 was merged into main at
`9e1e66877a07f4f6e40481c9d3dcfd988e772a38`. Stable publish run
`47133184934` failed four of 2,339 release tests; no release was created.
Recovery starts from that merged tree. Inbox pruning and grouping now share
a single favorite-identity snapshot, including one stored-name read in catalog
group construction. The Shows test exercises the shared sheet and a valid
provider reference; account tests exercise the separate profile settings
screen rather than removed inline controls.

Beta 5 uses `7.7.1-beta.5` / `7007005` with the production signer and
full Debug and Release unit suites, plus signed upgrade checks against
stable 7.7.0 and exact Beta 4 (run `47123379657`, artifact
`15730278965`, source `b0060fa460db95c6197b2ef2c6d7bb6ae3451f39`,
archive `sha256:34de746406425175cb3c79e1b8798d3111b6177220988fd4d018600a31c6ded6`).
Validation pending. Stable 7.7.1 stays at version code 7007100. No new
backend or source configuration changes; staged ShitShow SQL remains pending.

## ZEROCHILL 7.7.1 Beta 4

Continues draft PR #519 on `fix/sharing-consistency` from signed Beta 3
`57dd11bfe9f5c9a55828a8b1a0f4a550b0905cb6`. Candidate version
`7.7.1-beta.4` / `7007004` retains the production package and signer;
the upgrade checks target stable 7.7.0 and exact Beta 3, run
`47113191333`, artifact `15723848117`, archive digest
`sha256:35be934c5e57c7c78ef6b7e2c82bc5941fd05c808257ea3b6472a4d68d27f653`.

Shows Share and player menu now use the same contextual actions. Former
action sections are consolidated into one horizontal media-specific rail.
Wide landscape sheets place recipients beside stacked sharing controls
and retain a full-width action rail; search and compact screens retain
the vertical fallback. Existing sharing, player, notification and backend
logic is retained. Regression tests and signed candidate checks are pending.
No merge, publication or backend deployment authorized.

## ZEROCHILL 7.7.1 Beta 3

Continues draft PR #519 on `fix/sharing-consistency` from signed Beta 1 source
`b56cea75d5b5af791fddb06ff412648a910b2513`. The exact baseline is Actions run
`47038467226`, artifact `15687926811`, archive digest
`sha256:43b1e4a3bee5ca4b1be52764f2eef4b42487928577f3dda1c9e7d58d301cdd80`.
The `7.7.1-beta.3` / `7007003` phone candidate uses the production package
and signing lane. Upgrade checks use published 7.7.0 and that exact Beta 1.
Release metadata reserves `7.7.1` / `7007100` for the separately approved release.

Beta 2 source `aeec53f10b96a3d9c1b72cc1ce56461bf6f6c2ac` is superseded.
Signing and upgrades passed in run `47109731924`, but both Android test
variants detected a name-only favorite compatibility regression. Beta 3
resolves those favorites against the existing catalog key and retains their
saved names when no verified profile is available.

Beta 3 uses the ShitTok share sheet for contextual actions across the app,
adds supported photo and video file sharing, and keeps mixed-source gallery
navigation from Beta 1. Segmented streams use source links. Creator updates
enter the inbox before being marked seen or announced by Android.
`20261203122948_allow_shitshow_story_shares.sql` is staged for approval.
Before deployment, the app can send validated ShitShow references through
existing direct messages if the server rejects the new URL shape.
Merge, stable publication and backend deployment require separate approval.

## ZEROCHILL 7.7 final release candidate

Continues owner-approved Beta 44 source `42abed8c6fe988e2cc7a4875ad03879cb3dff081`.
The candidate uses stable version `7.7.0` / `7007000` with production
signing. Beta 44 focused Debug, Release, signed APK, emulator upgrades
from 7.6.0 and Beta 43, offline UI smoke and backend CI passed
(run 46990321522). Its signed artifact 15664856673 is the second upgrade
baseline alongside stable 7.6.0. The owner approved Beta 44 on the phone.
No feature changes: final release copy, version metadata and test maintenance
only. Four old share-sheet assertions traversed the previous view hierarchy;
one shared-video test expected the old Shows activity instead of the approved
native gallery viewer. Corrected the test setup and asserted the new private
single-clip session; keep the layout, routing and unavailable-media checks.
The corrected tests, candidate signing and upgrade checks remain pending.
The separate eFukt provider probe still lacks canonical links; no provider
or live backend changes. Supabase migrations and push-dispatch v5 were
confirmed in production; old migration version aliases remain documented.
No merge, tag or publication without explicit owner approval.

## ZEROCHILL 7.7 Beta 44 profile setup and account UX

Continues owner-approved Beta 43 source `ce7e7b8a135d4d2f67522b796b1ee5921ec0cf5a`
on draft PR #516. Candidate `7.7.0-beta.44` / `7006944` retains the
production package and signing lane. The exact Beta 43 baseline is run
`46974354954`, artifact `15657847501`, archive digest
`sha256:aed008457b7f5e3f2c38ff3692fdb02b3832eb8f1c3e240336441868671b8ee4`.

Account and Security lives outside the profile gallery in a dedicated screen.
A four-step profile guide uses account-scoped install-local completion state;
new accounts are offered Friends-only choices, existing accounts retain their
current settings unless they explicitly change them, and skipping does not
write privacy settings. Watch Later sync remains opt-in. Follow Requests uses
a dedicated screen and an independent Accept & Follow Back action that
respects the other user's approval preference.

Backend deployment history: New Zerochill already received the contents of
`20261202205713_follow_approval_beta_43.sql` as live migration
`20261202221018_follow_approval_beta_43` and push-dispatch v5. Live phone
testing found the service-role private schema USAGE grant was missing; the
owner approved it and live migration `20261202222912_follow_approval_push_service_schema_usage`
applied it. The repository now records that exact grant. Reconcile the
original version alias before any future blanket migration push; do not
reapply the non-idempotent Beta 43 SQL. Beta 44 requires no new live backend
deployment. Owner verified request and approval push reception, acceptance,
mutual friendship and private profile protection. Decline, blocking,
automatic follows and live audience changes were not phone-verified.

Beta 44 focused Debug, Release, signing, both upgrade checks and offline UI smoke
passed in run 46990321522. Owner approved Beta 44 on device. The distinct source
contract audit continued to fail for eFukt.

## ZEROCHILL 7.7 Beta 43 follow requests and profile privacy

Continues owner-approved Beta 42 source `20252f070fc7fd1e33110f690ad8b2959dda90e0`
on draft PR #516, `feature/social-update-7.7`. Version `7.7.0-beta.43` /
`7006943` uses the production package and release signing lane. The signed
workflow checks upgrades over stable 7.6.0 and exact Beta 42 run `46924966013`,
artifact `15630378852`, archive digest
`sha256:510cecc7fba2782fdcf9df43dc5f0c04d3482648418eb3363104fe97575f398d`.

Beta 43 defaults to approval and supports automatic follows by opt-in. Pending
requests are stored separately from accepted followers. Existing friendships
and audiences are retained. Profile Privacy explains the existing audience
choices, and Notifications hosts the live request queue and approval history.

Phone testing with production accounts requires separate owner approval to
apply `20261202205713_follow_approval_beta_43.sql` and deploy the updated
`push-dispatch` Edge Function to New Zerochill. Beta 43 gates its follow
mutations on the new schema. No Smart Cache, provider or package changes are
part of this candidate.

## ZEROCHILL 7.7 Beta 42 Smart Cache reliability

Continues exact Beta 41 source `380cd761fc6064797cb334efbfd739b4a131564e` on
draft PR #516, `feature/social-update-7.7`. Candidate version
`7.7.0-beta.42` / `7006942` retains the production package and signing identity.

Pause persists before releasing preparation and keeps queued jobs, page
checkpoints, previews and pending batch targets. Notifications track live
foreground work. Persisted retry and cursor limits keep stalled galleries
browsable and let users retry from the dashboard. Completed checks use
existing media identity to limit provider pagination and look for missing
previews. Explicit verification and deep rescans remain available.
Adaptive Turbo retains its device, battery, provider and playback limits.
There is no cache format migration or backend deployment.

The signed workflow verifies upgrades over published stable 7.6.0 and exact
signed Beta 41 run `46914676541`, artifact `15624599285`, archive digest
`sha256:6fca5450d1c55a95840c12fa1a5907bab653334b8e7e84172abd4f1ab9264353`.
Beta 41 passed signing and both of its upgrade checks. Release reported three
obsolete profile expectations. Debug stopped during Robolectric fixture
preparation. Beta 42 replaces those expectations and caches verified fixtures.
Beta 42 phone acceptance is pending.

## ZEROCHILL 7.7 Beta 41 profile legacy UI retirement

Continues owner-approved Beta 40 source `5fd67121450385a646713f021d81ba210c2de534` on PR #516,
version `7.7.0-beta.41` / `7006941`. Retires the Featured creators picker,
legacy activity totals and mutual creator section from current profile UI.
Creator privacy remains authoritative for the Creators tab. Retains a
conditional revoke-only path for existing legacy disclosures, without
changing stored choices automatically. Existing legacy data, APIs, sharing
audiences, collections, sync, package, signing, animations and backend are
unchanged. Upgrade gates use stable 7.6.0 and exact Beta 40 run 46907372373,
artifact 15618999450. All Beta 40 Android jobs passed; Beta 41 CI and phone
acceptance pending.

## ZEROCHILL 7.7 Beta 40 shared video frame continuity

Continues Beta 39 source `03f631da536107854b9028f91414591ea3f6813c` on PR #516,
version `7.7.0-beta.40` / `7006940`. Rich DM shared-video return uses an
independent bounded frame image outside the pager and explicit shared-element
mapping, retaining the 280 ms return timing. The source can remap its exact
attached DM thumbnail during temporary platform visibility changes. The entry
handoff waits for platform cleanup and avoids a redundant video poster rebind.
Normal gallery navigation, player routing, data, package, signing, backend and
remote config remain unchanged. Beta 39 Debug, Release and signed jobs passed.
Upgrade gates use stable 7.6.0 and exact Beta 39 run 46897595661, artifact
15613517231. CI and phone acceptance pending.

## ZEROCHILL 7.7 Beta 39 shared video return motion

Continues Beta 38 source `46e87fc1f6600e7e181b8d99da167a299290c038` on PR #516,
version `7.7.0-beta.39` / `7006939`. Only rich DM shared-video returns use a
280 ms shrink and backdrop/chrome fade, with the last-frame snapshot held
while decoder teardown waits for stop. Conversation refreshes are deferred
briefly to preserve the thumbnail anchor. The approved entry, ordinary
non-shared returns, playback routing, persistence, package, signing, backend
and remote config remain unchanged. Signed upgrade gates target stable 7.6.0
and exact Beta 38 run 46889488380, artifact 15609270083. CI and physical
return acceptance pending.

## ZEROCHILL 7.7 Beta 38 shared video motion

Continues Beta 37 source `422c43d199a58b9e005bb803da0aee08ec15a05b`
on PR #516, version `7.7.0-beta.38` / `7006938`. Rich message cards reuse
the gallery shared-element transition with stable message-specific names,
sharp poster loading, first-frame reveal, and a bounded current-frame
return snapshot where supported. Recycled/missing anchors fall back to
ordinary gallery navigation. No message format, playback routing, backend,
remote config, package, signing or persistence changes. Signed upgrade
gates use stable 7.6.0 and exact Beta 37 run 46885882490, artifact
15606761624. Beta 37 passed signed and upgrade checks; Debug/Release were
blocked by Maven HTTP 429 while resolving Robolectric's native runtime.
Owner confirmed shared playback works but requested motion polish.
Beta 38 CI and physical animation acceptance pending.

## ZEROCHILL 7.7 Beta 37 shared video gallery playback

Continues owner-approved Beta 36 source `4639ff5e2faa2fa9a43089b6ca8b784c40c1777b`
on PR #516, version `7.7.0-beta.37` / `7006937`. Shared clips use the existing
account-scoped gallery player with one item, starting at the beginning.
The original page identity, artwork and recipient-resolved stream/referer
stay in the transient session; existing comment-notification routing and
message cards are unchanged. No backend, source configuration, package,
signing or persistence schema changes. Signed upgrade gates use stable 7.6.0
and exact Beta 36 run 46882096906, artifact 15604896042. Beta 36 passed all
three Android jobs and owner phone acceptance; its separate eFukt source
contract audit failed. Beta 37 CI and phone acceptance pending.

## ZEROCHILL 7.7 Beta 36 share recipient polish

Continues Beta 35 source `2b23040783dae5911d39bce4ced5c7ef0bf45a7d` on PR #516,
version `7.7.0-beta.36` / `7006936`. The default ShitTok share sheet keeps
recent avatars and actions visible, with an on-demand recipient search icon.
Search expands the existing picker to a vertical list, locally filters recent
names, and preserves explicit username lookup, selected recipients, note and
retry behavior. No backend, source configuration, package or signing changes.
Signed upgrade gates retain stable 7.6.0 and exact Beta 35 run 46811419365,
artifact 15571752353. Build and physical acceptance pending.

## ZEROCHILL 7.7 Beta 34 Smart Cache stability

Continues Beta 33 `bf68722f5506e3277c1ad2eebb5112b1b937dd32` on PR #516, version
`7.7.0-beta.34` / `7006934`. Retains keyed gallery views and stable
section ordering, defers structural changes during scrolling, and reserves
progress/feedback space. Adds a global stop with persistent pause and
cancellation of queued and running work, including batch admission checks.
Verify now admits supported favorites with no previous cache record.
No cache format, provider routing, backend, application ID or signing changes.
Signed upgrade gates use stable 7.6.0 and Beta 33 artifact 15566963898
from run 46802566632. Beta 34 CI and physical acceptance pending.

## ZEROCHILL 7.7 Beta 33 Smart Cache polish

Continues approved Beta 32 `8c8371ed67f41abead90e0fb94efdfc458a43bd0` on PR #516.
Version `7.7.0-beta.33` / `7006933`. Branded, theme-aware stop,
details, creator selection and mode sheets; queued rows no longer display
near-complete progress. One silent, expandable notification summary with
four-second ordinary update cadence and stable foreground worker children.
Stop opens a batch-specific confirmation; existing cache, queue and provider
behavior are unchanged. The signed workflow checks stable 7.6.0 and exact
Beta 32 run 46783910959 artifact 15565991977, which passed all three jobs.
Android notification appearance and phone acceptance remain pending.

## ZEROCHILL 7.7 Beta 32 Smart Cache dashboard

Continues Beta 31 source `03c1d33d6715342ea9d4615c9dd60aef8386fa30` on PR #516, with version
`7.7.0-beta.32` / `7006932`. One-tap favorite verification, all-favorite,
all-cached and all-creator scopes, clear scan mode descriptions, compact
batch status and optional diagnostics. Browsable cached galleries remain
visible even when full preparation coverage is incomplete. No changes
to queue persistence, stored formats, backend, package, signing or source configuration.

The signed workflow retains stable 7.6.0 and the exact Beta 30 baseline
artifact and digest from Beta 31. The Beta 31 download log showed the
artifact was extracted into an artifact-name subdirectory; use a flat
download and require the checksum and exactly one APK. This does not
waive the upgrade gate. CI and physical phone acceptance are pending.

## ZEROCHILL 7.7 Beta 31 Smart Cache reliability

Continues owner-approved Beta 30 `b149b446a87ee43e548f8aefbf4a89043ae52b6a`
on draft PR #516, `feature/social-update-7.7`, based on `main`
`ac4f90c9944a60772eef6b1920f026547289a2fc`. The candidate is
`7.7.0-beta.31`, code `7006931`, with the production package and signer.

Existing gallery index and preview filenames remain readable. Check and Deep
rescan save a separate source cursor and reconcile by existing media URL.
Verify and repair checks cached JPEGs before fetching replacements. Favorite
automation includes Pawchive and persists retry delays. The dashboard reports
favorite coverage and runs three batch rescan modes through the durable queue.
Storage cleanup protects pinned and shared artwork and prioritizes non-favorites.
The 256-record restriction is removed. A gallery retains the 10,000-item and
16 MiB snapshot bounds because the current browser restores a whole gallery
snapshot. Provider limits are surfaced as coverage gaps. Erome and BaddieHub
serve albums or clips and have no native OnlyFap creator pagination contract.

The upgrade lane uses published 7.6.0 and exact Beta 30 run `46766007407`,
artifact `15550885894`. Beta 30 passed Debug, Release and APK identity checks.
One emulator attempt preserved installation and data before an untraced app
ANR. A later attempt lost ADB while requesting root. This lane captures
transport and ANR diagnostics and seeds the existing index and both preview
tiers. Physical phone acceptance is pending. No backend deployment or stable
release is part of this candidate.

## ZEROCHILL 7.7 Beta 30 adaptive landscape thumbnails

Continues approved Beta 29 (`7bfb73fd98b22e26e4f62cb9a810f631086cd995`) on PR #516,
`feature/social-update-7.7`, with verified `main` at `ac4f90c9944a60772eef6b1920f026547289a2fc`.
Version `7.7.0-beta.30` / `7006930` keeps the 384px tier and adds a local, up-to-768px
tier for visible full-width landscape tiles after scrolling and the existing reveal settle.
Smart Cache can add a bounded set of upgrades during an already scheduled preparation
run. The same storage budget and two global upgrade slots apply. Production package,
signing, data formats and backend routing stay compatible.

The signed workflow checks upgrades over stable 7.6.0 and exact signed Beta 29 run
`46751685702`, artifact `15542467879`, APK SHA-256
`081e568db4baa1cc557b45b2eb3ee1e1cc6f58bad4b5402b1e9e8d6261203b5c`.
Beta 29's signed artifact and Debug/Release regressions passed. Its emulator system
image download failed before installation. Beta 30 retries emulator provisioning
and runs the upgrade checks against both baselines.

## ZEROCHILL 7.7 Beta 29 two-column gallery landscape experiment

Continues phone-approved Beta 28 ETA (`59bc81bae30727133d997aaae4cfafb0eeaa5a2a`) on draft PR #516, version `7.7.0-beta.29` / `7006929`. Opts creator galleries and mixed-media albums into full-width landscape tiles (ratio at least 1.15) only in two-column adaptive mode. Portrait, square, unknown, and loading tiles remain ordinary spans; confirmed late dimensions update through a layout payload without restarting artwork. Other column modes, fixed grids, search, Library, member profiles and avatar picker remain unchanged. Keeps existing gutters, item order, media interactions and pinch controls. Reversible by removing the screen-specific opt-in. No data migration, source, backend or signing changes. Exact signed Beta 28 run `46748446897`, artifact `15542188518`, APK SHA-256 `a752519a9bdaefb10798d0a4078452c9a6c0bd30bdb694f01195e835a3ef66d7` passed Debug, Release, signing and upgrade checks. Beta 29 CI and physical layout acceptance pending.

## ZEROCHILL 7.7 Beta 28 Smart Cache progress feedback candidate

Continues phone-approved Beta 27 (`5a4b98a17a37c8e8d65cb777a1ecce82ce96a817`) on draft PR #516, version `7.7.0-beta.28` / `7006928`. Adds process-local per-creator current-pass ETA after stable measured progress and known pagination, and a queue estimate only when every active gallery has a valid estimate. Dashboard and private notifications distinguish repeated network timeouts/connectivity errors from source rate limiting, pause, and unknown totals. No synthetic network traffic or changes to scheduling, Smart Cache limits, sources, data, backend, package or signing. Exact signed Beta 27 run `46738311041`, artifact `15535224419`, APK SHA-256 `4fe56ea87ea3fcbf1cc39a83d3dbed183c2e6c2f4db86f4ecea0d90baf644b45` passed signing, Release and upgrade checks. Debug fixture provisioning failed with Maven HTTP 429 before tests. Beta 28 must rerun Android checks and phone acceptance.

## ZEROCHILL 7.7 Beta 27 shared creator artwork candidate

Continues phone-approved Beta 26 (`0f3ad56d98b1a38b8ecedfec5693893826ace1d9`) on draft PR #516, version `7.7.0-beta.27` / `7006927`. Profile creator grids, Featured/Shared Creators, Library creator rail, OnlyFap creator search/list results and gallery header avatars now use the same local-cover and bounded missing-artwork resolver as Favorites, sharing its two recovery workers. Existing geometry, custom artwork treatment, profile access and Smart Cache presentation remain. Public creator cards can resolve authorized name-only rows without creating favorites, cache tasks or uploading artwork. No backend, remote-config, package, signing or data migration changes. Exact signed Beta 26 run `46689826121`, artifact `15509858639`, APK SHA-256 `15ea96ac6731a30cf813372143ffc1e736c1697726fe96c8e9524aabf067c376` passed Android checks and is the upgrade baseline alongside stable 7.6.0. Beta 27 validation and phone acceptance pending.

## ZEROCHILL 7.7 Beta 26 unopened Favorite Creator cover candidate

Continues phone-approved Beta 25 lightning bolt UI (`75be690d3fe650908672729c853dadbe15b51ecd`) on draft PR #516, version `7.7.0-beta.26` / `7006926`. Existing local cover and saved-gallery lookups remain first; a missing visible Favorite can now request a bounded first-page preview directly for its confirmed profile or use existing strict gallery identity matching for a name-only favorite. The two existing cover workers, cancellation, cooldown, local cover store and photo-first fallback remain; no Smart Cache task, full gallery session or pagination is started. No UI, backend, remote-config, signing or data migration changes. Exact signed Beta 25 run `46686563177`, artifact `15510516436`, APK SHA-256 `365e9b6853ca044a170f5ef338fb5bab2e1bed5c897a5cd42ee20055cd8896f7` passed Debug, Release, signing and upgrade checks and is the upgrade baseline alongside stable 7.6.0. Beta 26 CI and phone acceptance pending.

## ZEROCHILL 7.7 Beta 25 Favorite Creator cover recovery candidate

Continues Beta 24 (`c73625c605e09b745ae3c82cd3c7d24c6f5db76f`) on draft PR #516, version `7.7.0-beta.25` / `7006925`. Missing Favorite Creator artwork can reuse exact-session prepared photos or cached artwork, recover a bounded set of gallery stills when online, and retain a locally recovered cover without recaching galleries. Photos take precedence over video stills. Compact Favorite Creator Smart Cache status uses a muted 14dp bolt when ready, an active ring during preparation, and a dim bolt when blocked; the approved tile geometry and Recents remain unchanged. No source configuration, backend, data migration or signing changes. Exact signed Beta 24 run `46674049282`, artifact `15501738064`, APK SHA-256 `e04149237b7c6dab8eb3225d2e155b5ba8a6acce5a0c7f60283899683d930d04` passed Android checks and is the upgrade baseline alongside stable 7.6.0. Beta 25 validation and phone acceptance pending.

## ZEROCHILL 7.7 Beta 24 Favorite Creator artwork candidate

Continues Beta 23 (`7ff7f7f5524ed977a5bf4ac0bbdec5a804a067c4`) on draft PR #516 with version `7.7.0-beta.24` and code `7006924`. Favorite Creator tiles retain 3:4 artwork and resolve custom artwork, cached creator artwork, official artwork, and exact-creator cached gallery thumbnails in order. Smart Cache completion can refresh visible artwork. The signed candidate checks in-place upgrades from stable 7.6.0 and exact signed Beta 23 run `46662765798`, artifact `15495672246`, APK SHA-256 `e493cb797e2bfb9f219c3f48f2e5909e4b6132cd8fa4a4ab546909d506b55b21`. Beta 23's Release report traced the `GalleryMediaRevealTest` initialization failure to Robolectric's Maven SDK artifact fetcher. All 29 tests in that class passed locally on the exact Beta 23 source after provisioning checksummed fixtures. Candidate Debug and Release now provision those fixtures before starting test workers. The candidate retains the production package and signing identity.

## ZEROCHILL 7.7 Beta 23 borderless browsing candidate

Continues Beta 22 (`91cffa1808b1d2f7fd7cad0caa1eb11d3259b843`) on draft PR #516, version `7.7.0-beta.23` / `7006923`. Favorite creators use fixed 3:4 artwork frames, no normal stroke, bottom gradient captions and retained selection, merge, unread and Smart Cache controls. Recents remain circular. Bounded creator artwork decode target increases from 86dp to 128dp; custom focus and two-row prefetch remain. Shared gallery adapter uses 1dp margins without rounded card masks, retaining its existing adaptive masonry, ratio hints and bounded decode paths; fixed-grid modes remain fixed. Library saved/history/liked artwork uses square corners and narrower gutters; existing date sections, captions and uniform-grid preferences remain. Continue Watching keeps mixed portrait/landscape rows. No viewer, source, signing, migration or backend changes. Regression suites added to the existing candidate workflow. Exact signed Beta 22 run `46653118183`, artifact `15491736261`, APK SHA-256 `967632a2bdb523842382f12dae16b94b45dd88fa6ce76baee358f534fc0f0505` passed all Android checks and is the upgrade baseline alongside stable 7.6.0. Beta 23 CI and physical layout/performance acceptance pending.

## ZEROCHILL 7.7 Beta 22 floating photo controls candidate

Continues phone-approved Beta 21 (`298283565bf1d01113d4529592c2801d2957aee1`) on draft PR #516. Version `7.7.0-beta.22` / `7006922` restores independent floating photo close, count, favorite and overflow controls, each using the existing accent glass finish. No outer photo capsule; 48dp targets and existing context, collection and menu callbacks retained. Video dock and timeline, playback recovery and photo backdrop remain unchanged. Added photo geometry and independent-surface regression coverage. Exact signed Beta 21 run `46648248441`, artifact `15489610706`, APK SHA-256 `2f91161fac45fc6942991f2f04a3a8fa6a4174d1d60823492670018fc0ef4d46` passed Debug, Release and signed upgrade checks and is the upgrade baseline alongside stable 7.6.0. Beta 22 CI and phone acceptance pending. No backend, source, signing or data migration change. Borderless gallery and favorites layouts deferred to Beta 23.

## ZEROCHILL 7.7 Beta 21 floating timeline candidate

Continues phone-approved Beta 20 (`695ba22dca31f1a3c3a8033711877dc7845ad597`) on draft PR #516. Version `7.7.0-beta.21` / `7006921` removes the independent timeline background from the shared gallery viewer and adds subtle shadows to the time labels. The 36dp seek target, 2dp accent track, 11dp thumb, 56dp glass capsule and 52dp play button are unchanged. The existing viewer lifecycle, Library playback recovery and ambient blur are unchanged. The signed workflow checks upgrades from stable 7.6.0 and exact signed Beta 20 run `46646091225`, artifact `15487463516`, APK SHA-256 `d60288f5cfb560bbb747d65165e285de5c572fc3a058c072b6659f27db574abe`. CI and phone appearance checks pending; no backend, remote-config, signing or data migration change. Borderless gallery and favorites redesign deferred.

## ZEROCHILL 7.7 Beta 20 Library playback candidate

Continues approved Beta 19 (`551b072c3d2d70c82634d17ebfbedc69204fe30c`) on draft PR #516. Version `7.7.0-beta.20` / `7006920` shares first-frame recovery across gallery playback, including a clip reindexed when its album expands. Saved gallery videos apply a URL-bound start position before prepare and restore the selected video's play or pause state on return. Provider routes, account checks, profile queue storage, dock and GPU ambient presentation follow Beta 19. The signing workflow checks upgrades from stable 7.6.0 and exact signed Beta 19 run `46639961617`, artifact `15484103383`, APK SHA-256 `3b4fe37f9ec8ff8123614417bea3d9d351fc093ffee4718fb365a03e0e2da602`. Phone playback acceptance is pending.

## ZEROCHILL 7.7 Beta 19 gallery viewer candidate

Continues phone-approved Beta 18 (`66e3b4e0d3a37233548a3b6dba09c0916da154b1`) on draft PR #516. Version `7.7.0-beta.19` / `7006919` adopts the Beta 18 dock across native gallery image and video viewers and refines the timeline. The gallery's FIT video surface supplies an optional GPU ambient backdrop using ShitTok's sampling limits. Fullscreen, reduced-motion and unsupported-device paths use a bounded blurred still when the viewport has unused space. Profile queue ownership, resume positions, poster reveal, scrolling, submenu motion and Smart Cache behavior are retained. The workflow uses the production package and signer and checks upgrades from stable 7.6.0 and exact signed Beta 18 run `46573798686`, artifact `15451392661`, APK SHA-256 `38ac1532b0043ff64cc1dc023924c06af904fa805dab47725a51ba5968c64d59`. Physical playback and appearance acceptance are pending.

## ZEROCHILL 7.7 Beta 18 profile viewer candidate

Continues signed Beta 17 (`2ef34fe2f10ec75d077372a65090ce5fce08a77b`) on draft PR #516, version `7.7.0-beta.18` / `7006918`. Beta 17 release and signed upgrade jobs passed; Debug failed downloading Robolectric dependencies. Beta 18 introduces profile-only viewer mode using the existing gallery player, with themed static glass, separate bottom timeline and larger play/pause control. Profile media queues contain already-disclosed loaded media, use per-item history/resume positions, are not persisted to disk, and check the viewer account on launch/resume. Collection order is the disclosed UI order. Non-media routes and actual creator galleries retain original UI; original-player fallback is available for profile videos. First-frame poster recovery is targeted in profile mode; initial resume seeks are applied before prepare. Full server cursor paging in the viewer, universal creator links, provider-specific physical playback verification and exact glass appearance remain pending. No backend, data migration or signer change. CI and device approval pending. Exact signed Beta 17 baseline run `46565357236`, artifact `15448250559`, APK SHA-256 `f4aa204d62acac4105a0e00b0d1011bffa015d33650b398219ca46c64c816ba1`, alongside stable 7.6.0.

## ZEROCHILL 7.7 Beta 17 submenu motion refinement

Continues signed Beta 16 (`178f905ba966643a6d0076a6e9d1853d26625c92`) on draft PR #516, version `7.7.0-beta.17` / `7006917`. All three Beta 16 candidate jobs passed; owner requested slower motion and missing full-screen submenu coverage. Beta 17 uses 300 ms row entrances, 55 ms staggering, 14 dp travel, up to eight controls. Profile editor and shared picker pages, audience rows, Settings home, Appearance panels and social settings now use the motion system. Returning through the profile picker stack reveals the previous page from the opposite direction, without delaying navigation. Popup and profile-dialog closing transitions are slower; not a universal per-row exit. Native entrance transforms no longer write control alpha/translation properties. Recycled grids and Smart Cache cleanup remain unchanged. CI and phone testing pending. Upgrade baseline is exact signed Beta 16 run `46562049115`, artifact `15445974893`, APK SHA-256 `cd794cfa2c06980829ecafe4f7a69c256627051c7d086886d1ddedf510b9fa50`, alongside stable 7.6.0.

## ZEROCHILL 7.7 Beta 16 motion and failed Smart Cache candidate

Continues phone-approved Beta 15 (`764d2fd54a92b692a25e0df4e0db88d557516ca1`) on draft PR #516, with version `7.7.0-beta.16` / `7006916`. Beta 15 focused Debug, Release and signed upgrade jobs passed. Beta 16 adds bounded staggered entrance motion to the shared anchored menus, More, Settings subpage rows, initial profile controls and Smart Cache settings/sheets, retaining existing dismissal/navigation behavior and motion preferences. It also adds individual/bulk dismissal and manual bulk retry for empty terminal preparation jobs, marks missing-token queue records terminal, and prevents dismissed jobs from being automatically recreated by a stale scheduler decision. Prepared files, favorites, history and downloads stay; real cache removal retains its safety guards. No app ID, signing, backend or data format change. CI and phone testing pending. Upgrade baseline exact signed Beta 15 run `46559969853`, artifact `15445217631`, APK SHA-256 `72ee6a629510cbc71bcb31530e27a50c8e49413e6f89ca1d20e4f8e12746eca4`, alongside stable 7.6.0.

## ZEROCHILL 7.7 Beta 15 liked profile candidate

Continues phone-approved Beta 14 (`69e5b594dbc0e452de114f25757a456092c5f8ed`) on draft PR #516; version `7.7.0-beta.15` / `7006915`. Beta 14 focused Debug, Release and signed/upgrade jobs passed. Beta 15 hides unresolved legacy liked-video rows from the profile grid, preserves metadata-based recovery and clickable videos with missing posters, retains the original server rows, and keeps cursor pagination available on filtered-empty pages. Other profile tabs, backend, signing and stored data are unchanged. Beta 12/13 work is not included. CI and device acceptance pending. Upgrade baseline is exact signed Beta 14 run `46555525564`, artifact `15442208482`, APK SHA-256 `8ab2aac60702a824a41903a8efa412681c508ebc7d4cd02451d8e6cc62f9c308`, alongside stable 7.6.0.

## ZEROCHILL 7.7 Beta 14 profile performance candidate

Continues exact signed Beta 11 (`bf724255dd662981bb6e43f6146f937620535703`) on draft PR #516. Version `7.7.0-beta.14` / `7006914` leaves reserved Beta 12 and 13 labels alone; their work is not included in this candidate. Moves authoritative account validation after cheap pagination eligibility checks in the shared profile and collection scroll paths. Session storage, encryption, privacy, backend and package are unchanged. Focused regression checks count identity validations far from the end, at an unauthorized append and when exhausted. CI and physical acceptance pending. The workflow verifies in-place upgrades from stable 7.6.0 and exact signed Beta 11 run `46547817852`, artifact `15438889129`, SHA-256 `81fffb6a805b2579abdf95fd0e42d78451e337cd49b02b0f7914c8ad66f40582`.

## ZEROCHILL 7.7 Beta 11 candidate

Draft PR #516 continues approved Beta 10 source
`06e2c565cc9b79135b722a611fd8966bc66508ac` on `feature/social-update-7.7`.
Version `7.7.0-beta.11` / `7006911` recycles profile and collection rows,
limits tab measurement to pages in use, and records profile frame and grid
timing in Settings under Performance details. The production package, signer,
data formats and backend routing are retained. The workflow checks in-place
upgrades from stable 7.6.0 and exact signed Beta 10 run `46537792923`, artifact
`15435008892`, APK SHA-256
`3f477cebafaf8ba0383bf969c3b8a90c6863c1a3a5edc48ffdfb02409b2d7071`.
Physical OnePlus CPH2655 measurements are pending.

## ZEROCHILL 7.7 Beta 10 candidate

Continue draft PR #516 from approved Beta 9 source
`09ac973e2a0c2b28389abed5751055a564affe78` on `feature/social-update-7.7`.
`7.7.0-beta.10` / `7006910` adds the dedicated profile editor, visual appearance
pickers, searchable featured creators, collection previews, and audience controls.
Profile browsing remains on the Beta 9 implementation. The candidate uses the
production package and signer and checks in-place upgrades from stable 7.6.0 and
the signed Beta 9 APK from run `46531916975`, artifact `15431517634`. Its APK
SHA-256 is `befdb9870df7db4c5d689ce67c135eb136d106475a36c7c4244a38b733000648`.
No backend, persisted-data format, signing, or package changes.

## ZEROCHILL 7.7 Beta 9 candidate

Continue PR #516 from phone-tested Beta 8 source `d3efc44b`. Collection
galleries explicitly apply system bar and display cutout insets. Both profile
scroll containers use a shared directional gesture classifier to prevent
vertical scrolling from turning into a tab swipe. Sticky tabs pin using
untranslated panel coordinates on scroll and before draw. Infinite pagination,
album previews and bounded thumbnail preparation are retained. No backend,
provider, package, signing or persisted-data changes. Version
`7.7.0-beta.9` / `7006909` verifies upgrades from stable 7.6.0 and signed Beta 8.
CI and physical acceptance remain pending.

## ZEROCHILL 7.7 Beta 8 candidate

Continue PR #516 from phone-tested Beta 7 source `58758324`. Append profile
pages automatically near the bottom, retaining existing artwork views. Prepare
the first page of all authorized tabs and warm up to six artwork targets in
hidden tabs with one outstanding read per hidden grid; source recovery remains
visible-only. Collections have stacked four-image covers and full-screen
browsing. No backend, provider, application ID, signing or persisted data
changes. Version `7.7.0-beta.8` / `7006908` checks upgrades from stable 7.6.0
and the exact signed Beta 7 APK. CI and phone acceptance remain pending.
Beta 7 signed/upgrade and Debug jobs passed; Release failed on
SocialMediaLifecycleTest (HTTP IOException during setup).

## ZEROCHILL 7.7 Beta 7 candidate

Continue PR #516 from phone-tested Beta 6 source `6d6b451d`. Creator tiles
use 3:4 portrait artwork and readable in-image name overlays. The shared
profile header preserves its collapse position when paging; incoming content
aligns vertically, committed transitions survive rapid consecutive swipes,
and scroll restoration runs after layout rather than on each data response.
No backend, provider, package, signing, or persisted data changes.
Version `7.7.0-beta.7` / `7006907` checks in-place upgrades from stable 7.6.0
and the exact signed Beta 6 artifact. CI and phone acceptance are pending.

## ZEROCHILL 7.7 Beta 6 candidate

Continue PR #516 from approved Beta 5 source `d99bed344` on the existing
social-update feature branch. Beta 6 is a profile presentation and gesture-only
iteration, with compact right-aligned avatars, edge-to-edge grids, retained
page roots, finger-tracked swipes, animated indicator and sticky tab controls.
The existing Beta 5 production schema and push function are unchanged.
Candidate version `7.7.0-beta.6` / `7006906` uses the same production signing
identity and checks upgrades from stable 7.6.0 and the exact signed Beta 5 APK.
CI and physical acceptance remain pending until evidence is available.

## ZEROCHILL 7.7 Beta 5

PR #516 continues on `feature/social-update-7.7` from `7617184a`, retaining
Beta 4 app source `8e79cded` and remote `main` at `ac4f90c9`. Beta 5 uses
`7.7.0-beta.5` and code `7006905`. Its workflow verifies the production
certificate and tests in-place upgrades from both the published 7.6.0 APK
and the exact signed Beta 4 artifact.

The additive Beta 5 migration introduces follows, section audiences, and
opt-in Watch Later sync. Everyone means signed-in members. Existing explicit
Beta 4 creator highlights and collection publications survive until their
owners change the audience. Private video-like rows remain accessible to
their owner. The 7.6 aggregate API and popularity view retain their shapes.
Device-only Watch Later bookmarks, history, downloads, and backups are kept
out of cloud synchronization. Offline changes to a published collection
capture the owning account's selected references before queueing the update.
Production migrations and the follower push handler change remain pending
owner approval. Physical and live Firebase verification are separate from
the local fixtures and offline upgrade tests.

## ZEROCHILL 7.7 Social Update candidate

`feature/social-update-7.7` starts from verified remote `main` at
`ac4f90c9944a60772eef6b1920f026547289a2fc`, the source of the published 7.6.0
APK. The phone candidate uses `7.7.0-beta.4` and version code `7006904`. It includes
stricter share timestamp checks, recipient selection refinements, and updated
account navigation assertions.
The branch-scoped candidate workflow checks the exact PR head against current
`main`, verifies the original production package and certificate against the
published 7.6.0 APK, and tests in-place installation on an Android 15 emulator.
The signed job and full debug/release suites run on Actions `46404092830`.
The upgrade recheck reuses its signed artifact `15370659028` from source
`8e79cdedab0d7ca81123c054fb546ea2f9b06328`. It verifies the exact APK digest
before running the same offline data checks with the emulator launcher disabled.

The 7.7 migration is additive and pending owner approval. Basic profiles,
ordinary messages and external sharing continue on the unmigrated backend.
Founder assignment requires an independently verified owner Auth UUID and an
operator write. Until the migration is approved, validate new backend behavior
against disposable fixtures. Physical phone acceptance remains pending.

## ZEROCHILL 7.3.0 verified publication

The owner passed the final phone test and authorized publication of the exact signed
candidate from Actions run `44802051524`, artifact `14660134296`, built from
`d8d41d2ceb7e468e9181d19ac85d3cc3ef85ebf4`. The candidate includes approved PRs
#457 and #460 plus PR #461, which applies the active Appearance accent to seek
feedback and updates the matching release notes and bundled What's New. The app
tree and release metadata match the merged `main` commit
`77a975e5cc6fc8418983de12b9dad43ace2d2ae7`, the target of tag `v7.3.0`.

Version code `7003000` keeps the production package and signing certificate.
The candidate passed 156 focused release tests. Both Android 15 upgrade tests,
from stable `7002000` and phone-approved `7002011`, preserved the original
installation, app UID, and seeded settings, saved videos, and playback history.

Actions publication run `44805003548` verified the candidate archive and APK
checksums, production signature, and uploaded asset digests before publishing the
exact phone-tested APK. The latest stable release is
https://github.com/Addy37/ZEROCHILL/releases/tag/v7.3.0, with `ZeroChill.apk`
(233,672,096 bytes) and `SHA256SUMS.txt`. The APK SHA-256 is
`bbf0f7cb4e613d00a5eecc50f8fd0db2f01591c9eb41d807a7c7d5a18d185727`.
The standing release workflow remains manual-only.

## ZEROCHILL 7.2.0 approved publication

The user phone-tested and approved PR #451 candidate source
`83899f9c66ba083a2d2e4229d6eecd6ba97fe2d1` (signed Actions run `44107909811`,
versionCode `7001003`) and explicitly authorized merge and publication, including
both the update dialog and What's New popup. PR #451 is merged into main as
`aad94818736d961b7acc7fa835afc0caf1f21ec9`, following approved PR #450 at
`66810a58eb4e53aeaa7b301bf201813d1ff202df`. These are the current complete
approved product lineage; older pending-approval restrictions below are historical.

`release/zerochill-7.2.0` starts at that exact main commit. Release preparation
changes only version metadata, matching release/bundled highlights, their focused
regression assertion and publication wiring. Version `7.2.0` (`7002000`) upgrades
7.1.0 and every approved 7.1.1 test APK. The existing production application ID,
signing certificate, sources, backend routing and persisted user data are preserved.
No backend deployment or data migration is included.

Local update summary, What's New, update card and overflow tests: 21 passed.
PR #452 merged release preparation at
`20e4fd47dc7f23873ece2c3f1ff735b3f85b4bf0`. Tag `v7.2.0` points to that exact
commit. Its single signed release run `44111217600` started with focused tests and
fail-closed source, notes, package, certificate and upgrade checks. The standing
release workflow was restored to manual-only after this run started.

Run `44111217600` completed successfully, including focused release tests, signed
assembly, matching bundled notes, unchanged package/certificate and upgrade checks.
Public latest release: https://github.com/Addy37/ZEROCHILL/releases/tag/v7.2.0
Verified assets: `ZeroChill.apk` (23,222,568 bytes) and `SHA256SUMS.txt`.
APK SHA-256: `0814f18c5f979e6f93eccc7fc1d1d3ff5478cd7fc820d0f6d8d6aa49f7d35bfc`.
Signed Actions artifact `ZeroChill-signed` is `14341286669`. GitHub reports the
release as public, stable and latest, targeting the exact tagged source above.

## Flat comments header and search entrance test candidate

PR #450 was phone-approved and merged into `main` as
`66810a58eb4e53aeaa7b301bf201813d1ff202df`. PR #451, branch
`fix/flat-comments-header`, starts from that verified complete baseline. Its app
changes at `f23693c9ff40c9de83bfd09bbeb7171f129c99ce` flatten only the comments
header and improve on-screen search-result entrances. Candidate
`7.1.1-test.3-header-search` (`7001003`) upgrades the approved second test APK
(`7001002`) using the same production package, certificate and backend routing.
See `docs/COMMENTS_SEARCH_TEST_APK.md`. The signed artifact records exact source
branch/SHA. No merge, release, tag, updater publication, backend deployment or
source-config change is authorized. Phone testing of these two tweaks is pending.

## Five fixes plus polish, second physical-test candidate

The user requested the three agreed polish changes on top of the phone-approved
five-fixes APK: cleaner Bunkr filename titles, DM Open link / Copy link actions,
and removing ShitTok's broad lower gradient while keeping outlined, shadowed text.
Continue `feature/zerochill-five-fixes` and PR #450 from `cff34b86`, retaining
approved APK source `8f219b32da76c99bc6955826d3a786b902bf4302` as an ancestor.
Current production `main` remains `8964653bb5a25948d587d477077e8a13162548b0`.
Candidate `7.1.1-test.2-polish` (`7001002`) uses the same production application ID,
certificate and backend routing, and upgrades both 7.1.0 and the first test APK.
See `docs/FIVE_FIXES_POLISH.md` for scope and validation. One signed artifact;
the new polish awaits phone approval. No merge, tag, public release, backend or
source-config publication is authorized.

## Five fixes approved physical-test candidate

`feature/zerochill-five-fixes` starts at verified current `main`
`8964653bb5a25948d587d477077e8a13162548b0`, the complete released 7.1.0 lineage.
Fetched historical `rebrand/zerochill` (`2f9a489a`) is an ancestor of this baseline.
Candidate `7.1.1-test.1-five-fixes` (`7001001`) preserves the production package,
signing certificate and New Zerochill routing. See `docs/FIVE_FIXES_TEST_APK.md`
for the five scoped fixes, focused validation and physical-test limitations.
The single signed Actions artifact records its exact source branch/SHA and verifies
upgrade compatibility against published 7.1.0. No merge, tag, public release,
updater publication, backend/source-config change, data migration or integration
branch synchronization is authorized. On 2026-11-17 the user confirmed personal
phone testing and approved the APK built from
`8f219b32da76c99bc6955826d3a786b902bf4302` in Actions run `44020022617`.
PR preparation against current `main` is authorized; merging and publication are
separate actions. Subsequent merge-preparation changes update documentation only.

## ZEROCHILL 7.1.0 publication

User approved PR #449 after on-device review of the compact ShitTok share menu.
PR #449 was squashed onto main as `ced61d164988882dc81911458b89820b4e8f7e0d`.
Version 7.1.0 (Android versionCode 7001000) is required to upgrade Beta 5
(versionCode 7000009) as well as 7.0.5 production. The release updates the
bundled What's New copy and GitHub release notes together. The updater reads the
opening release-notes paragraph, while the installed What's New dialog reads
the matching bundled highlights. Signing identity, application ID, New Zerochill
backend and persisted user data remain unchanged.

The one-shot 7.1.0 publishing event ran at commit
`b90cfdaecd1066d8eaf7ea2e62d47b827526b3c5` (GitHub Actions run
`43973058596`). The standing release workflow was restored to manual-only
immediately after the run started. A GitHub release is not established until
the signed release job finishes successfully.

## ShitTok central share menu signed beta

`feature/shittok-share-menu` starts at current `main`
`605e85c7c58a95bb8fd91c3921040f10f472ae50` (7.0.5), verified on GitHub and by
fetching main. Historical `rebrand/zerochill` is an ancestor and is superseded by
this approved complete lineage. Candidate `7.0.6-beta.4-replay-share` (`7000008`)
retains the production application ID and signing certificate through the existing
encrypted signing bundle. Its scoped workflow records exact source SHA/branch,
tests and signing/package verification in the artifact. See
`docs/SHITTOK_SHARE_MENU.md` and the PR for actual completed evidence. No merge,
tag, release, backend deployment, source-config publication or integration-branch
change is authorized. Physical APK acceptance remains pending.

Beta 2 adds a single guard to the settled control entrance animation so prepared
or adopted Focus Mode holders keep ordinary feed chrome hidden across swipes.
Version code 7000006 is retained within the same 7.0.6 candidate series; the
production package/certificate are unchanged. Regression evidence and actual
beta artifacts are recorded in the PR; no merge or release is authorized.

Beta 3 keeps commit `4ca55c6` and its Focus Mode regressions unchanged. It removes
only the share-menu recipient picker/sending UI and compacts external/video actions
into single rows. Existing DM/card receiving, accounts and notifications remain intact.
Version code 7000007 upgrades both earlier candidates. One signed review APK; no
merge, tag or publication. Physical review remains pending.

Beta 4 continues PR #449 from exact Beta 3 source
`0a168ee0526d57317b348a1c1c2933f4ccb8cff9`. It finalizes seven menu actions,
fixes completed-clip replay within the existing player owner, and removes the
obsolete delayed replay helper. Existing Focus Mode protections remain. Version
code `7000008` upgrades Beta 3 (`7000007`) with the same production package and
certificate. The existing candidate workflow uploads one signed APK for phone
review; full Debug/Release validation and artifact identity are recorded in PR #449.
No merge, release, tag, deployment, backend or remote-config change is authorized.

Beta 5 is a presentation-only refinement of the two sharing controls on PR #449.
Share Video and Copy Link become equal-width rounded rectangular buttons with
left icons and readable text; the five video action icons and Auto Scroll ON
highlight remain unchanged. Version code `7000009` upgrades Beta 4, with the
same production package/signing identity. Only a signed review artifact is
permitted; the PR stays unmerged pending phone review.

## 7.0.5 release-readiness candidate (issue #446)

The user explicitly selected latest production `main`, freshly fetched at
`3d69cfa1d67b20cce31b2563c80e2cf775e0a651`, superseding historical candidate
baselines below. `release/zerochill-7.0.5` descends from that complete approved
lineage. Target `7.0.5` (`7000005`) preserves production package/signing identity
and New Zerochill routing. See `docs/RELEASE_7_0_5_READINESS.md` for crash/source
evidence, checks, candidate source SHA and remaining release risks. No merge, tag,
public release, deployment or integration-branch update is authorized by this pass.

This file identifies the current approved ZEROCHILL product baseline for test APKs and future feature work.

## Phase 4 visual consistency candidate

The user selected the latest development lineage containing merged PR #409.
`fix/zerochill-phase4-visual-consistency` starts at `3835f1591dd3c12d0c838310a6e6862b97ccb0b1`
on `feature/zerochill-7-shared-chrome-phase4`; it does not start from released main
or the separate V2 application. Preview 12 uses `6000014` above approved
navigation Preview 11 (`6000013`) and retains the existing production signing
identity and package. The isolated visual-consistency workflow verifies identity
and exports a branch/SHA-named signed APK. No merge, tag or release is authorized;
wait for the user's APK approval. See `docs/PHASE4_VISUAL_CONSISTENCY.md` and the
candidate PR for actual validation and artifact evidence. No backend, remote
configuration, preference migration or integration-branch synchronization is part
of this isolated development candidate.

## ZEROCHILL 7 navigation performance candidate

The user explicitly selected draft PR #408, branch
`feature/zerochill-7-shared-chrome-phase4`, verified at
`de2117512531bea2f384d8faaf231993caef95e1`, as this task's baseline.
PRs #407 and #408 remain unmerged drafts. Independent branch
`perf/zerochill-7-navigation-back` descends from that exact head and targets
#408's branch, not main. See `docs/NAVIGATION_BACK_PERFORMANCE.md`.
Preview 10 (`6000012`) passed signing/CI, but the physical recording reports
remaining delays. The follow-up keeps that lineage and moves populated-inbox
badge work off navigation dispatch, with bounded creator grouping.
The isolated signed candidate workflow now uses version code `6000013`, above
Preview 10 (`6000012`), the unchanged production package/signing identity,
and the Preview 9 Supabase client-key injection plus an APK-content guard.
No tag, public release, merge, backend deployment or data migration is authorized.
Physical acceptance on OnePlus CPH2655 / Android 16 remains pending.

## Unreleased 6.0.1 production crash hotfix

`hotfix/liquid-rift-bitmap-crash` starts from current `main`, verified locally and
on GitHub at released 6.0.0 commit `4144b9e312b90822d121af0cd396127e39525a4c`.
The historical rebrand branch is superseded by this approved release lineage.
Candidate 6.0.1 (`6000001`) preserves the stable package and production signing
identity through the existing Signed Upgrade Candidate workflow. The release
version file prepares a candidate only: do not tag, publish, or merge before the
user physically approves the signed APK. No migration, backend, Supabase, or
remote-config change is required. See `docs/LIQUID_RIFT_BITMAP_HOTFIX.md` for the
ownership trace and regression coverage. This same candidate also fixes ShitTok
stale selection during list pruning (fingerprint `308eee7e75b6`); see
`docs/SHITTOK_SELECTION_HOTFIX.md`. The LiquidRift fix remains intact. Startup
performance work in the same hero subsystem removes metadata-queue and alternate
artwork waits; see `docs/ONLYFAP_HERO_STARTUP_HOTFIX.md`.
The 3cf9c476 hero speed candidate failed OnePlus Android16 physical acceptance.
The same branch now stages normal hero identity/artwork and reuses exact display
qualification; see `docs/ONLYFAP_ATOMIC_HERO_HANDOFF.md`. Physical approval remains pending.

Current PR #401 also incorporates `main` at `f3d4b1a5` (merged DM lifecycle PR #402).
The filtered hero pool follow-up addresses bounded category backfill and original
quality; see `docs/ONLYFAP_FILTERED_HERO_POOLS.md`. Physical pool/quality acceptance
remains pending and the earlier first-hero optimization did not establish it.

## Social media, DM reactions and analytics v2 candidate

`feature/social-media-reactions-analytics-v2` starts from GitHub main verified at
`4454d965ea3285800b98592d2dcca15c071fa304`, released ZEROCHILL 5.6.2. This supersedes
historical rebrand and unmerged-candidate baseline instructions below. The next
physical candidate is 5.7.0-beta.1, using the existing branch/SHA-named signed Beta
workflow. No merge, stable release or legacy analytics cutoff is authorized.
See `docs/SOCIAL_MEDIA_ANALYTICS_V2.md` and `docs/ANALYTICS_V2_CUTOFF.md` for additive
backend rollout, compatibility, privacy, validation and later cutoff procedures.

## Supabase invocation optimization candidate

`feature/supabase-invocation-batching` starts from fetched main
`87e3378bd53913863a4282bd522c872d2f84ae60` (released 5.6.1, merged PR #378).
PR #394 independently names that same released baseline and remains an isolated,
unmerged Play Protect-safe updater candidate. Older rebrand/5.2.1 instructions
below are historical. This optimization changes neither updater nor release metadata.
See `docs/SUPABASE_INVOCATION_OPTIMIZATION.md` for backend deployment, compatibility
and validation. After approval/merge, integrate the new main baseline into PR #394
and rebuild/physically validate the combined final 5.6.2 candidate. Do not merge
or publish either candidate automatically.

## ShitTok ranking/reset feature candidate

The user selected current main, verified at merged PR #376 commit
`c1bbb7e1561703955e319eb9b2cd2cf5424603ea`, as the approved source of truth.
`feature/shittok-ranking-reset` continues it with selector presentation, ranking-only
history handling and a scoped one-time recommendation reset. PR #376 is historical
and is not modified. No release metadata, signing, provider configuration or backend
change is part of this work. A new PR must remain unmerged for physical testing.

## Unreleased filtered ShitTok hotfix candidate

GitHub `main` was verified at `1fa925f4806d21a1cfefc6d98158ca2cb7f14a51`
before starting `hotfix/5.6.1-filtered-shittok`. This is a descendant of the user's
approved 5.6.0 baseline, not the older release preparations below. Stable release
metadata stays unchanged. The existing signed-candidate workflow produces a
branch/SHA-named Beta and a release-package upgrade candidate for testing only.
See `docs/SHITTOK_FILTERED_HOTFIX.md` for architecture and compatibility.
No merge, 5.6.1 publication, backend deployment or source-config change is authorized.
Physical approval on the user's OnePlus CPH2655 is pending.
The physical-test rescue continues PR #376 from verified head
`89f2563c1457f462858bdcdd4448cd457c053a5b`; it adds the requested All/OnlyFap
candidate restriction and targeted refill/harvest/metadata scheduling fixes. Build
and artifact records on the draft PR identify the final source SHA. Do not merge
or publish 5.6.1 before the new physical Beta is approved.
The user physically rejected `33f2a3eec385516946fbf08d422a5e1ab932ac5c`
on October 31. Its targeted follow-up continues that exact PR head; passing unit or
emulator checks do not supersede the failed device acceptance. See the hotfix document.

## Current release preparation: 5.2.1

- Source-of-truth branch: `main`
- Approved application baseline: `779e3752a4b2c76c0b2e8dc60aebd2a1a66eb85c` (merged PR #339)
- Release preparation branch: `release/zerochill-5.2.1`
- Previous stable release: `v5.2.0` (`5002000`)
- Release target: `5.2.1` (`5002001`)
- User publication authorization: 2026-10-24

The user approved and merged the Search visual candidate from
`bb7d1387f68c301acaaa6b47923560997d6086d6`, then authorized public release.
Current main carries the same application tree. This release also includes the
approved XMegaDrive integration/lifecycle/quality work and scoped Search/playback
changes from PRs #333 and #335 through #339 since stable 5.2.0.

Signed Upgrade Candidate #987 passed focused Search/material/geometry/scope/overlay
regressions, full debug and release unit tests, both APK builds, production signing
checks, and an Android 15 in-place upgrade from stable 5.2.0 with its first-install
record preserved. The directly inspected signed Beta matches the final source SHA,
CI checksum, production certificate, and prior approved Beta package/version.
The separate automatic build and performance workflows were still running when
publication was requested; no quantitative performance result is claimed.

This preparation changes only release version, notes, and this lineage record.
The existing production release workflow rebuilds and tests the approved code,
verifies package `com.addy37.crazyshitunofficial`, the stable certificate, and a
higher version code, then publishes `ZeroChill.apk` and `SHA256SUMS.txt` as `v5.2.1`.
Use the successful publication run, tag, and checksum as the final release record.
No data migration, backend deployment, Supabase, or remote-config change is needed.

## Prior release preparation: 5.0.1

- Source-of-truth branch: `main`
- Integration branch: `main`
- Approved product baseline commit: `c1a9e486988c99c67839670c9da120fae745c897`
- Release preparation branch: `release/zerochill-5.0.1`
- Latest approved feature PRs: #314 (creator/gallery handoff), #315 (OnlyFap Library creator context), #316 (BaddieHub titles), and #317 (search results and recent searches)
- Approval and publication authorization date: 2026-10-19
- Previous stable release: `v5.0.0`
- Release target: `5.0.1` (`5000001`)

The user physically approved the search candidate at `0860f0e4574e79e072526075e4059852843d9c26` and approved its merge through PR #317. Main at `c1a9e486` has the identical application tree and includes all approved work since 5.0.0. The candidate passed 44 focused search/source/geometry checks, 871 tests per debug/release variant (zero failures/errors, one skipped each), both APK builds, production signing checks, and an Android 15 in-place upgrade from stable 5.0.0. Physical testing and publication are authorized. The existing non-blocking lint audit reports 321 errors and 418 warnings.

The 5.0.1 preparation changes release metadata and this lineage record only. The production release workflow rebuilds and tests the approved application code, verifies the package and stable signing certificate, checks that version code `5000001` upgrades from 5.0.0 (`5000000`), and publishes `ZeroChill.apk` plus `SHA256SUMS.txt`. Use the successful production workflow, final `v5.0.1` tag, and its published checksum as the authoritative release record. No existing data migration, backend deployment, or remote-config change is required; recent searches use a new optional local preference file.

ZeroChill v5.0.0 was published on 2026-10-18 with production APK SHA-256 `bc8e6d481b9e7e4e0c67a66cddbb0bb3664b241b0260c29e155d7c638acd520b`.

## Unreleased native 5.1.0 development

`feature/zerochill-5.1.0` / draft PR #321 starts from approved main
`da9b00588e6ecc370327cad75209e757475c2370` (the released 5.0.1 merge).
The user abandoned the 6.0 Compose migration experiment; PR #320 and its feature
branch are not a source for this work. The approved product baseline remains 5.0.1.
See `ZEROCHILL_5_1_NATIVE.md` for native feature behavior and validation scope.
Signed testing uses the existing Beta artifact convention, with branch and source
SHA in the APK filename. No production release, tag or merge is authorized.

## Prior release preparation: 5.0.0

The 5.0.0 candidate preserves the physically approved application tree at `2f9a489a`. PRs #311 and #312 were closed CI-only drafts and are excluded from release lineage. Main-only history changes README and historical lineage documentation; the README already matches the approved branch, and obsolete 3.1.0 lineage instructions are superseded by this current record. The release branch merges main history without changing approved application code. No backend, remote-config, schema, or data migration is introduced. Signed candidate validation and artifact checks are recorded in the release PR. This is preparation only: no final tag or GitHub release has been created. `rebrand/zerochill` remains the source of truth until the approved integration into main.

ZeroChill v4.3.8 contains the device-approved temporary ShitTok pinch from PR #291, primary-tab activation cleanup from PR #292, and notification-entry fix from PR #293. The complete approved functional baseline is `ec1dda86`; release metadata adds version 4.3.8 and plain-language notes without changing the approved application code. The final device-tested candidate `2fd5f0c2` passed 576 debug and 576 release tests with one skipped in each, both APK builds, production signing/package verification, and an Android 15 in-place upgrade from stable 4.3.7 to preview 4.3.8. The user approved publication on October 13. The release workflow rebuilds, verifies, and publishes the stable APK with version code `4003008`, the existing application ID and signing identity, and a checksum. Use tag `v4.3.8` and its successful publication run as the authoritative stable release source and checksum. No data migration, backend, Supabase, or remote-config change is required. Lint remains an audit with 291 errors and 385 warnings; the new warning concerns translating the loading text. No quantitative performance improvement is claimed from the failed emulator comparisons. Keep `integration/zerochill-current` synchronized with the stable release source after successful publication.

Previous stable release: v4.3.7, source `d46516d8b9319d32a926bff9e13332841e0d094f`, published October 12 in the user's timezone. Its production APK checksum is `7750e56e57c93aaa5cb58090ed88ca0ed326a657b3841444b9fc47f97aed8799`.

ZeroChill v4.3.4 was published from `02215d6` after release PR #277. This release includes the device-approved app-wide ZEROCHILL UI consistency polish from PR #271, optional ShitTok Auto Scroll and cleaner fullscreen controls from PR #272, the landscape timed scrubber and fullscreen spacing/readability polish from PR #273, Search no-results/fallback cleanup from PR #274, Shows fullscreen parity with ShitTok from PR #275, and the final performance/stability pass from PR #276. The ShitTok optimization removed duplicate selected-video preparation, reducing the controlled cached-selection dispatch count from 200 to 100 per 100 selections without changing persisted playback behavior. Build Android APK #1811 and Signed Upgrade Candidate #683 passed before publication. The production release workflow #119 ran `:app:testReleaseUnitTest :app:assembleRelease`, rebuilt and signed `ZeroChill.apk`, verified package `com.addy37.crazyshitunofficial`, production signing certificate SHA-256 `04abf84b3d468cbb1a562dea83b0007e686b2e56018cce911223963faea51356`, version code `4003004`, and upgrade compatibility from v4.3.3, then published tag `v4.3.4` with `SHA256SUMS.txt`. The published APK SHA-256 is `d86d81c8ba2588f8dc9c05a963187ebd5f8f7782af1d8dbf03630c28c8d20938`. The final long ShitTok benchmark passed and nine of ten final performance/profile jobs passed; `shows-scroll-motion` lost its CI emulator rather than recording an app crash or ANR. The release was physically approved on the OnePlus 13 / Android 16. No Supabase migration, backend security-boundary change, or remote-config/content-source change was required for this release. The previous v4.3.3 release source is preserved at `checkpoint/zerochill-approved-323cc13`.

ZeroChill v4.3.3 was published from `323cc13` after release PR #269. This account/social polish release includes CI analytics isolation from PR #265, the device-approved profile avatar crop/upload/refresh and Messages/Notifications cleanup from PR #266, merged-creator identification from PR #267, and the signed-in header avatar, personal social hub, and multi-select conversation cleanup from PR #268. The production `conversation_cleanup` Supabase migration was already applied before release. The production workflow rebuilt and signed `ZeroChill.apk`, verified package `com.addy37.crazyshitunofficial`, production signing identity, version code `4003003`, and upgrade compatibility from v4.3.2, then published tag `v4.3.3` with `SHA256SUMS.txt`. The published APK SHA-256 is `0460614ab0353e5a28091c74dc61d26eae7ab19757110dffca176a7012d05da8`. The final device-tested beta came from `0c1bbfd`; the release PR changed only release metadata. Build Android APK #1766 and Signed Upgrade Candidate #647 passed before publication, and production release workflow #118 completed successfully. Two PR #268 performance jobs lost their emulators and produced no usable result; the related release behavior was approved on the OnePlus 13 and does not change those playback paths. The previous v4.3.2 release source is preserved at `checkpoint/zerochill-approved-fde995d`.

ZeroChill v4.3.2 was published from `fde995d` after release PR #263. This maintenance polish release carries the device-approved floating-navbar inset/alignment fixes from PRs #257 and #258, the OnlyFap gallery expansion, Android rotation-policy, blurred-preview/media-fitting, and electric-blue video-loading work from PRs #259 through #261, and the app-wide scroll-aware thumbnail/avatar fade from PR #262. The production release workflow rebuilt and signed `ZeroChill.apk`, verified package `com.addy37.crazyshitunofficial`, production signing identity, version code `4003002`, and upgrade compatibility from v4.3.1, then published tag `v4.3.2` with `SHA256SUMS.txt`. The published APK SHA-256 is `3a2bfeca1b28b48566b3b71efdb24c98d8ca3530aa536f15bed8fdd7fc28cb0b`. The final device-tested functional tree came from `c1ec6ca`; the release PR changed only release metadata. Build Android APK #1739 and Signed Upgrade Candidate #631 passed before publication, and production release workflow #117 completed successfully. Earlier gallery/animation performance jobs that lost their emulator remain documented as validation limitations; physical-device tests were approved before merge. The previous v4.3.1 release source is preserved at `checkpoint/zerochill-approved-afae804`.

ZeroChill v4.3.1 was published from `afae804` after release PR #255. This maintenance release adds ShitTok comment counts, the compact in-app update experience, the merged OnlyFap favorite-gallery fix, and the device-approved Shows manual fullscreen/landscape behavior from PRs #250 through #254. The production release workflow rebuilt and signed `ZeroChill.apk`, verified package `com.addy37.crazyshitunofficial`, production signing identity, version code `4003001`, and upgrade compatibility from v4.3.0, then published tag `v4.3.1` with `SHA256SUMS.txt`. The published APK SHA-256 is `b73c9313e69f0229b222b41ce8cab826109424098f28efc56598a70d3c2a5142`. The final functional device-tested tree came from `64f25ea`; the release PR then changed only release metadata. Build Android APK #1667 and Signed Upgrade Candidate #568 passed before publication, and production release workflow #116 completed successfully. The previous v4.3.0 release source is preserved at `checkpoint/zerochill-approved-794b5d7`.

ZeroChill v4.3.0 was published from `794b5d7` after device-approved release PR #247. This major account and social release adds ZEROCHILL ID account creation/sign-in, public profiles, avatars and bios, account-scoped creator favorites, comment replies and likes, video likes, direct messages with unread/read state, the Library social hub, native social notifications with deep return into content, Profile + Account 2.0 security controls, Shared Creators, the optional startup-wizard account entry, and the one-time ZEROCHILL ID announcement for existing users upgrading into 4.3. Branded account/security email delivery is live through the authenticated ZEROCHILL mail domain, while the deployed Profile + Account 2.0 Supabase migrations and account-delete Edge Function remain the backend baseline. The production workflow rebuilt and signed `ZeroChill.apk`, verified package `com.addy37.crazyshitunofficial`, production signing identity, version code `4003000`, and upgrade compatibility from v4.2.1, then published tag `v4.3.0` with `SHA256SUMS.txt`. The published APK SHA-256 is `ad07c8962368df443ce5b2c16f2263d0e34f5328869a6f96b73c74bb698a4e63`. The signed device-tested candidate came from `95da876`, passed 349 debug and 349 release unit tests with one skipped in each suite and no failures/errors, all six performance jobs, and Android 15 in-place upgrade verification. The previous v4.2.1 release source is preserved at `checkpoint/zerochill-approved-48c14a8`.

ZeroChill v4.2.1 was published from `48c14a8` after release PR #231. It includes the device-approved OnlyFap Discover lifecycle/refill fix from PR #230 and the cleared-storage startup-wizard routing and no-blink transitions from PR #229. Discover now waits for final regular-shelf results, refills shortages from deeper configured Fapello listings, and publishes once while retaining randomized selection, duplicate protection, and cached fallback. The production workflow passed release unit tests, rebuilt and signed `ZeroChill.apk`, verified the package and production certificate, confirmed version code `4002001` upgrades from v4.2.0, and published tag `v4.2.1` with `SHA256SUMS.txt`. The device-tested candidate `08c8e02` also passed full debug/release unit tests and APK builds, all six performance CI jobs, and Android 15 in-place upgrade verification. Lint diagnostics match the prior approved baseline with no added findings. The previous v4.2.0 release source is preserved at `checkpoint/zerochill-approved-fc9c01e`.

ZeroChill v4.2.0 was published from `fc9c01e` after release PR #227. This release adds the device-approved full-screen startup wizard for new installs, the holographic OnlyFap creator-gallery grid morph, Fapello-backed Discover with deeper duplicate-free creator selection, threaded feedback conversations with read receipts, compact Shows portrait shelves, tapped-video autoplay in creator galleries, corrected custom avatar framing on compact shelves, and the approved ShitTok swipe-start fixes that move history and anti-repeat persistence off the active swipe path. The production workflow rebuilt and signed `ZeroChill.apk`, verified the package and production signing certificate, confirmed a higher version code and upgrade compatibility from v4.1.1, and published tag `v4.2.0` with `SHA256SUMS.txt`. The previous v4.1.1 rollback baseline is preserved at `checkpoint/zerochill-approved-024faa0`.

ZeroChill v4.1.1 was published from `024faa0` after release PR #211. This focused ShitTok update preserves the current clip position across tab switches, rebalances the warm feed toward Kaotic, Shit Show, and OnlyFap, reduces EFukt presence, removes unstable Bunkr content from ShitTok, and carries the device-approved swipe-smoothness work from PRs #209 and #210. Player preparation and cleanup are moved out of the active swipe path, RecyclerView no longer synchronously destroys players while paging, decoder cleanup is staggered while idle, and warm players are prepared one at a time. The production workflow built and signed `ZeroChill.apk`, verified the package and signing certificate, confirmed a higher Android version code and upgrade compatibility from v4.1.0, and published tag `v4.1.1` with `SHA256SUMS.txt`. The previous v4.1.0 rollback baseline is preserved at `checkpoint/zerochill-approved-e905d77`.

ZeroChill v4.1.0 was published from `e905d77` after release PR #205. This release adds reviewed and manual creator grouping, merged creator galleries, custom creator avatars with persistent pinch/drag crop framing, Favorite Creator unread-content count badges, adaptive ShitTok portrait-first ordering and creator-flow polish, OnlyFap search/gallery performance improvements, direct gallery downloads, and the approved swipeable full-width Shows hero with protected low-resolution artwork and mirrored top/bottom fades. The production workflow built and signed `ZeroChill.apk`, verified the package and signing certificate, confirmed a higher Android version code and upgrade compatibility from v4.0.0, and published tag `v4.1.0` with `SHA256SUMS.txt`. The previous v4.0.0 rollback baseline is preserved at `checkpoint/zerochill-approved-eb30d10`.

ZeroChill v4.0.0 was published from `eb30d10` after release PR #183. This major release promotes Library to primary navigation, keeps ShitTok as the main landing tab, rebuilds Shows and OnlyFap as cinematic media hubs, adds the collapsing glass bottom navigation, refreshes Library search and playback, simplifies More and Settings, standardizes section branding, and includes the accumulated device-approved playback, loading, thumbnail, and navigation polish through PR #182. The production workflow built and signed `ZeroChill.apk`, verified the package and signing certificate, confirmed a higher Android version code and upgrade compatibility from v3.1.6, and published tag `v4.0.0`. The v3.1.6 rollback baseline is preserved at `checkpoint/zerochill-approved-afd270e`.

The approved baseline contains the complete current ZEROCHILL stack, including Home/Collections glass UI, OnlyFap and OnlyHaven work, ShitTok all-source/fullscreen and preload work, creator search and bundled catalog, release orientation and action-sheet cleanup, Account Coming Soon, Memes removal from the release UI, product-level notification consolidation, aggregate device and Android adoption analytics, and the approved OnlyFap creator-gallery optimizations from PR #115.

PR #137 was device-approved and merged as `b1e48ed`. The current approved product baseline now includes the in-app More → Updates inbox, favorite-creator-only OnlyFap tracking, direct creator-gallery routing, compact cyan fresh-content markers, the approved animated loading mascot rollout from PR #135, and transition-safe update endpoints that prefer `Addy37/ZEROCHILL` while retaining the legacy `Addy37/CrazyShitAndroid` fallback for installed versions.

The approved gallery behavior includes progressive creator results, ZEROCHILL loading treatment and skeletons, fluid pinch density changes, refresh suppression during pinch, full-screen media resolution five items ahead and one behind, image warm-up, and bounded video preloading.

ZeroChill v3.1.6 was published from `afd270e` after PR #148. It includes the device-approved OnlyFap maximum-speed work from PR #146, including race-to-first-media loading, persistent hot-gallery sessions, smarter creator prewarming, and the fullscreen gallery status-bar fix. It also includes the compact Settings redesign and final status-bar fade treatment from PR #147. The signed candidate and Android 15 in-place upgrade checks passed before release, and production tag `v3.1.6` points to `afd270e`.

ZeroChill v3.1.5 was published from `e45402a` after PR #143. It includes the device-approved OnlyFap creator hero/collapsing-header work from PR #141 and the bounded creator-gallery prewarming from PR #142 across OnlyFap shelves, creator search, favorites, global search, and ShitTok creator links. The production release workflow verified the signed package and certificate, confirmed upgrade compatibility from v3.1.4, and published only `ZeroChill.apk` plus `SHA256SUMS.txt`.

ZeroChill v3.1.4 was published from `65bddfb` after PR #138 under the renamed public repository `Addy37/ZEROCHILL`. It includes the device-approved favorite-creator Updates inbox from PR #137, direct creator-gallery routing with cyan fresh-content markers, the approved animated loading mascot rollout, and transition-safe update endpoints that prefer `Addy37/ZEROCHILL` while retaining the legacy `Addy37/CrazyShitAndroid` fallback for installed versions. The release workflow verified the signed package, certificate, and upgrade path from v3.1.3 and published only `ZeroChill.apk` plus `SHA256SUMS.txt`.

ZeroChill v3.1.3 was published from `0a061a0` after PR #134. It includes PR #133's ShitTok speed and preload pass, OnlyFap creator-name/gallery warmup, pinch-to-clear-display gesture, and the phone fullscreen orientation restore fix. The production release workflow verified the signed package, certificate, and upgrade path from v3.1.2. New releases now publish one public install APK, `ZeroChill.apk`, plus `SHA256SUMS.txt` instead of duplicate APK aliases.

ZeroChill v3.1.2 was published from `ca95579e` after PR #132. Compared with v3.1.1, the main app adds fast source failover for Home and ShitTok from PR #131. The repository also contains the distinct ZeroChill Admin launcher icon from PR #130. The v3.1.2 release workflow built and signed the stable APK, verified the package and certificate, and verified upgrade compatibility from the previous stable release.

The previous gallery and release baseline was built from `b1a6107` and merged through PR #119 as `ed07f23`.

The approved portrait navigation icons are Home, Shows, a phone and downward feed arrow for ShitTok, a seated devil woman silhouette for OnlyFap, and the ZEROCHILL mascot for More. The device-tested signed APK was built at `02d7a5a`. PR #122 merged those icons into `rebrand/zerochill` as `95d8fa4`.

The approved devil-head launcher and themed icons and DEVIL WAKE splash came from the signed test APK built at `fcc454d`. PR #123 merged that product tree into `rebrand/zerochill` as `5035f48`. The previous approved product tree remains on the checkpoint branch for rollback.

## APK rule

Before producing or sharing a ZEROCHILL test APK:

1. Fetch `origin/main` and verify with `tools/verify-android-build-lineage.sh` that the exact APK source contains that commit.
2. Target `main` in the feature PR and start new feature work from the current tip.
3. Record the base and build commit SHAs in the Actions summary and APK artifact.
4. Include the source branch and short build SHA in the APK filename.
5. Preserve the application ID, production signing identity, existing installs, and saved data.
6. Record subsequent approved baselines and production release evidence here without replacing historical release records.

## PR 412 Library header ownership follow-up (Preview 21)

The user selected `feature/zerochill-7-library-destinations`, Preview 20 head
`f61b8578e9a90dfa385d49f914d3c5a7b85b7c6c`, after failed physical header-spacing
acceptance. Continue this exact lineage, which includes merged PR 411 / approved
main `b5020604`. Preview 21 uses `6000023`, the same production package and signing
identity. Remove FavoritesActivity's resume-time duplicate inset installation and
the Preview 20 inset cap; preserve the gallery design and Downloads layout.
See `docs/LIBRARY_HEADER_INSET_OWNERSHIP.md`. The scoped Actions workflow produces
one branch/SHA-named signed APK and validation report. No merge, publication,
backend deployment, data migration or integration-branch synchronization is part
of this physical candidate. Physical OnePlus Android 16 acceptance remains pending.

## PR 412 Library thumbnail fit follow-up (Preview 22)

The user physically approved Preview 21's header fix at `480e3d41`, then asked
for thumbnails to fit perfectly and an intelligent Library visual check. Continue
`feature/zerochill-7-library-destinations` from that exact source. Preserve its
inset fix and mixed portrait/landscape gallery. Preview 22 (`6000024`) fills photo
tiles proportionally, retains contained fallback icons and removes the nested
Downloads corner surface. See `docs/LIBRARY_THUMBNAIL_FIT.md`. One signed APK uses
the existing production package/signing identity. Keep PR 412 draft and unmerged;
no public release, backend change or data migration. Thumbnail crop acceptance
still needs physical testing.

## PR 412 Favorite Creators avatar menu follow-up (Preview 23)

The user accepted Preview 22's thumbnail fitting at `b4de0fcc` and supplied a
recording, clarifying that a favorite creator's avatar dots do not open its menu.
Continue the exact `feature/zerochill-7-library-destinations` lineage. The real
creator-grid touch regression reproduces a missing ViewTreeLifecycleOwner in the
Compose popup host on API 35/36. Scope the fix to CreatorsActivity's existing
native Library popup call; preserve approved headers, thumbnails and galleries.
See `docs/CREATOR_AVATAR_MENU.md`. Preview 23 (`6000025`) produces one signed APK
with the original production package/certificate. No merge, release publication,
backend deployment or data migration. Physical avatar-menu acceptance is pending.

## PR 412 Library liquid-glass submenu follow-up (Preview 24)

The user provided a new saved-photo viewer overflow failure and requested liquid
glass for avatar and other Library menus. Continue Preview 23 `08588a9c` on
`feature/zerochill-7-library-destinations`. Repair lifecycle/saved-state ownership
at the shared popup window root before Compose attaches, then restore Library's
existing liquid-glass menu path. Preserve the approved headers, thumbnail fitting,
gallery and all menu actions/data. See `docs/LIBRARY_GLASS_SUBMENUS.md`.
Preview 24 (`6000026`) produces one signed APK with the existing production
package/certificate. No merge, publication, backend deployment or migration.
Physical submenu behavior and hardware liquid-glass acceptance remain pending.

## PR 412 favorited-image creator navigation follow-up (Preview 25)

The user requests native creator-gallery navigation from favorited images, with
Open gallery / Remove from favorites and clickable creator names, after testing
Preview 24 `79bf8414`. Continue the same Library branch and retain the corrected
liquid-glass popup host, headers and thumbnail layout. Pass saved gallery context
through the singleton favorite-image viewer, preserve merged creator seeds and
independent Watch Later membership. See `docs/FAVORITE_IMAGE_GALLERY_NAVIGATION.md`.
Preview 25 (`6000027`) builds one signed APK with the same production package and
certificate. No migration, backend or remote-config changes. Keep PR 412 draft;
no merge or public release. Physical gallery-route acceptance remains pending.

## Phase 6 OnlyFap V2 motion candidate (Preview 26)

The user selected the latest approved production lineage including merged PR #412.
Verified fetched main at `7269d41e37732a4744ef6d23927e223017caa7bb`, the #412 merge.
`feature/zerochill-7-onlyfap-motion` descends from that complete baseline. V2 main
`9ce121f` supplies visual reference only. See `docs/ONLYFAP_V2_MOTION.md` for actual
reference differences and ownership/navigation scope. Preview 26 uses `6000028`,
above Preview 25 `6000027`, with the existing production package and certificate.
One scoped signed-candidate workflow produces a branch/SHA-named test APK. No
merge, release, publication, backend change, migration or integration synchronization
is authorized. Physical OnePlus Android 16 acceptance remains pending.

## PR 413 whole-gallery ripple follow-up (Preview 27)

The user tested Preview 26 at `f1f3daa4` and supplied a recording. They request
replacing gallery opening's image morph with the same hero-style ripple revealing
the whole gallery, plus View Gallery following the saved accent. Continue the
same `feature/zerochill-7-onlyfap-motion` branch and draft PR #413. Preview 27 uses
`6000029`, above Preview 26 `6000028`, with the original production package and
signing certificate. No gallery data, preference, backend or source changes.
See `docs/ONLYFAP_V2_MOTION.md`. One signed test APK; no merge or publication.


## PR 413 tap-origin reverse ripple follow-up (Preview 28)

The user approved Preview 27's full-gallery reveal at `51c7c2bd`, supplied a new
recording and requests opening from the actual tap and Back reversing to that
origin. Continue the same branch and PR #413. Preview 28 uses `6000030`, above
Preview 27 `6000029`, with the original production package/certificate. Persist
origin metadata only; no screenshot, source-image morph, data or backend changes.
Physical OnePlus Android 16 acceptance remains pending. One signed test APK;
no merge, tag, release or publication authorized.


## PR 413 live return backdrop and centered picker (Preview 29)

The user tested Preview 28 `bfbc58be` and supplied a recording showing black
outside the closing circle. Continue the same branch/PR #413; the manifest now
declares a private translucent OnlyFapGalleryActivity host rather than swapping an
opaque browser's theme after launch. The gender panel is centered in the available
screen area. Preview 29 uses `6000031`, above Preview 28 `6000030`, with original
production package/certificate. No screenshots, data, preferences or backend
migration. Physical OnePlus Android 16 backdrop/menu acceptance remains pending.
One signed test APK; no merge, tag, publication or release authorized.

## Approved PR 413 merge and new gallery polish candidate (Preview 30)

The user physically approved Preview 29 `88684adf` and explicitly requested merge.
PR #413 merged at `8e8c7c55a84328db61e6de8f92667f8444bfecdf`; its signed candidate
and 239 focused local tests passed. New branch `feature/zerochill-onlyfap-gallery-polish`
starts at that exact main merge and preserves all approved motion, backdrop and
centered-menu work. The new request extends the creator hero below the status bar,
rotates loaded creator photos and adapts V2 media controls. Preview 30 uses `6000032`,
above Preview 29 `6000031`, with original production package/signing identity.
See `docs/ONLYFAP_GALLERY_POLISH.md`. One new draft PR and signed test APK; do not
merge this follow-up, publish or release before new physical approval. No backend,
source configuration, data migration or integration-branch change is authorized.


## PR 414 Preview 31: media overflow placement correction

Physical feedback on Preview 30 reported malfunctioning image/video More menus.
The same unmerged `feature/zerochill-onlyfap-gallery-polish` branch and draft PR
#414 now place media menus above their bottom-dock anchors instead of relying on
an unmeasured Compose dropdown beneath the dock. Native fallback uses the same
placement. Preview 31 uses version `7.0-preview.31-viewer-menu`, code `6000033`,
above Preview 30 `6000032`; production package and signing certificate are retained.
A single updated signed candidate workflow runs after local focused validation.
No merge, release, backend change, data migration or integration-branch change.


## PR 414 Preview 32: taller creator gallery hero

The user requested approximately 20 percent more header height. On the same
unmerged PR #414 branch, the creator hero increases from 280dp to 336dp, preserving
safe status-bar insets, compact collapse chrome and the Preview 31 menu fix.
Preview 32 uses `7.0-preview.32-gallery-header`, code `6000034`, above Preview 31
`6000033`, with unchanged production package and signing certificate. One updated
signed test candidate; no merge, release, migration or backend change.


## PR 414 Preview 33: quicker gallery closing ripple

The user accepted the taller gallery hero and requested slightly quicker closing.
On the same unmerged PR #414 branch, reverse reveal duration decreases from 650ms
to 550ms while opening remains 650ms. Native clip/rings share the shorter duration,
including progress-scaled interrupted entry. Preview 33 uses
`7.0-preview.33-gallery-close`, code `6000035`, above Preview 32 `6000034`, with
unchanged production package/certificate. One signed test candidate; no merge,
release, migration or backend change.


## PR 414 Preview 34: requested 350ms gallery close

The user specified 350ms closing. The same unmerged PR #414 branch sets reverse
reveal to 350ms while retaining 650ms opening, synchronized rings and the existing
progress/system-scale handling. Preview 34 uses `7.0-preview.34-close-350ms`, code
`6000036`, above Preview 33 `6000035`, with the production package/certificate.
One signed test candidate; no merge, release, migration or backend change.


## ShitTok visual polish candidate (Preview 35)

The user's request selects the latest complete approved product baseline including
Library and OnlyFap. Fetched main is `5f24b294a0e2c3155a7b395894c931608be93dd9`,
the merged PR #414 lineage, including Library #412 and OnlyFap #413. The historical
`rebrand/zerochill` branch is superseded by this complete lineage under the APK rule.
`feature/zerochill-shittok-visual-polish` starts from that exact main commit.
Preview 35 uses `7.0-preview.35-shittok`, code `6000037`, above Preview 34 `6000036`,
with the production package and signing certificate. One scoped signed candidate
workflow verifies lineage, focused tests, package, certificate and upgrade version.
See `docs/SHITTOK_VISUAL_POLISH.md` and the PR for actual validation evidence.
No merge before physical APK approval. No release, tag, backend deployment, remote
source change, preference/data migration or integration synchronization is authorized.


## PR 415 attached-avatar and icon follow-up (Preview 36)

The user tested Preview 35 `1d6b3fa260c8745f2a73d4f058ba62414a33fae3`, supplied
16118.jpg and TikTok reference 16121.jpg, and rejected the detached creator plus
and unchanged icon artwork. Continue the same unmerged PR #415 branch from that
exact head, retaining the complete approved main/Library/OnlyFap baseline. Restore
the attached avatar badge and distinct gallery/favorite taps, introduce scoped bold
white icon assets, and replace the Auto Scroll rail slot with Download and the
More rail slot with Share. Additional actions remain in the shared glass menu.
Preview 36 uses `7.0-preview.36-shittok-buttons`, code `6000038`, above Preview 35
`6000037`, with the existing production package and certificate. One signed test
APK; no merge, tag, public release, backend/source change or data migration.
Physical approval remains pending. See `docs/SHITTOK_VISUAL_POLISH.md`.


## PR 415 comments-sheet follow-up (Preview 37)

The user tested Preview 36 `45355fe44e4520d9045ad4eccdbe068c0dac25f4`, supplied
16129.jpg, and approved the proposed comments-sheet redesign plus a nicer comment
heart. Continue the same unmerged PR #415 lineage with the attached avatar and
Download/Share rail retained. The shared native comments sheet receives near-black
rows, grouped identity/time, a vector heart/count column, compact composer/header,
collapsible replies with focused-thread expansion, and keyboard-aware draggable
height. Keep existing comment/reply/edit/delete/media/auth and playback callbacks.
Preview 37 uses `7.0-preview.37-comments`, code `6000039`, above Preview 36 `6000038`,
with original production package/certificate. One signed test APK; no merge, tag,
public release, backend/source change or migration. Physical acceptance is pending.
See `docs/SHITTOK_VISUAL_POLISH.md` and PR #415 for actual validation evidence.


## PR 415 attachment viewer correction (Preview 38)

The user approved Preview 37's comments design (`4104b736`) and supplied a screen
recording showing the enlarged attachment surrounded by a tall glass alert card.
Continue the same draft PR from that head, replacing only the shared attachment
viewer shell with a black full-window canvas and an inset-safe Close target.
Keep original image/GIF loading, authorization, memory caching and dismissal cleanup.
This also corrects the same shared viewer in direct messages. Preview 38 uses
`7.0-preview.38-image-viewer`, code `6000040`, above Preview 37 `6000039`, retaining
the production package/certificate. One signed candidate; no merge, tag, publication,
backend/source change or data migration. Physical acceptance of the fix is pending.

## PR 423 new-message signed Beta candidate

Draft PR #423 `feature/zerochill-7-new-message-compose` descends from the
approved New Zerochill traffic candidate PR #422 (head `8005767600a381101a01ec04c539d5e2ed5f7132`).
The new-message change adds an explicit inbox action and a bounded username search
without changing the social backend or existing DM thread. Its isolated CI APK uses
`7.0-traffic-test.2`, code `6000047`, the current production signing identity,
and the existing `.dev` side-by-side application ID. All New Supabase and no-analytics
gates from PR #422 apply. The workflow is **manual dispatch only** to avoid automatic GitHub Actions charges.
Future manual previews run one focused DM unit test plus a signed Debug APK,
while full Debug/Release suites remain required for release readiness.
The old automatic run #43344195686 must be canceled separately through GitHub;
committing this workflow update does not cancel an already-running job.
It must not merge PR #423, replace the
stable app, publish, or issue a new backend migration. Real device acceptance and
GitHub Actions results must be checked before claiming this Beta passed.

## PR 422 isolated New Zerochill traffic candidate

The user explicitly selected `feature/zerochill-7-social-traffic-reduction`, draft PR #422,
from approved main `88b60e38a9516bfa52b277e7f079d2eda9337780`. The test candidate uses
`7.0-traffic-test.1`, code `6000046`, the existing side-by-side `.dev` package and
production signing certificate. Stable application ID/signing/release versions remain
unchanged. All candidate Supabase endpoints use New Zerochill `aavjpykssueavbseqdlf`;
analytics is disabled. The artifact records source branch/SHA in its filename and validation
report. See `docs/ZEROCHILL_7_ANDROID_TRAFFIC_REDUCTION.md` and PR #422 for actual results.
No backend PR merge, deployment, data migration, tag or release is authorized. Physical
OnePlus Android 16 acceptance, live Auth/DM/Firebase and live traffic savings remain pending.

## ZEROCHILL 7.0 startup personalization and What's New

`feature/zerochill-7-startup-personalization` starts at verified PR #423 head
`b3b7973247dd2124f5443a2e18747aa4025792c8`, preserving the complete approved
PR #422/current-main lineage and #423 New Message work. Its separate draft PR
targets `feature/zerochill-7-new-message-compose`; PR #423 remains untouched.
See `docs/STARTUP_PERSONALIZATION_WHATS_NEW.md`. This task changes local Android
UI and install-local acknowledgement only. No application ID, signing, release
version, launcher icon, workflow, Supabase, endpoint or migration changes.
Local focused unit tests only: do not trigger Actions or build an APK. No merge,
publish, release or integration synchronization is authorized.
