# Shows artwork inventory

[Catalog and evidence](catalog.json) · [Lettering and compositions](direction.txt) · [Packaged WebPs](../../app/src/main/res/drawable-nodpi) · [Native lookup](../../app/src/main/java/com/webapp/crazyshit/ShowsArtCatalog.java)

This inventory covers the Beta 18 recording checklist and entries found in the repository. Directory reads for all six sections returned a proxy 403. Live spelling, availability, media and additional entries remain unverified.

| Section key | App provider and kind | Local pairs | Entries with route evidence | Unresolved routes |
| --- | --- | ---: | ---: | ---: |
| cs_show | crazyshit · series | official at runtime | 45 | 0 |
| cs | crazyshit · category | 34 | 34 | 0 |
| efukt | efukt · series | 13 | 0 | 13 |
| kaotic | kaotic · category | 15 | 2 | 13 |
| baddiehub | baddiehub · category | 26 | 4 | 22 |
| xmega | xmegadrive · category | 33 | 5 | 28 |

## Reading the manifest

- Each row gives the section, display string, observed URL, evidence, verification status, notes and artwork key. The full provider URL is the collection identifier. Each custom asset also has a stable, provider-scoped local key. An empty URL means only the recorded wording is available. The local key never supplies an invented navigation URL.
- For the 121 custom pairs, the thumbnail is `<asset>.webp` and both the detail heading and hero use `<asset>_wide.webp` in `app/src/main/res/drawable-nodpi`. A valid provider route and matching normalized text are required. CrazyShit category slugs must match the artwork index. The other providers can use a provisional label match within that provider's route when the site ID is unknown. Conflicts with a known route, renamed titles, unknown providers and unavailable artwork fall back to native text. No source label is rewritten for search or accessibility.
- CrazyShit Shows use the source poster on the shelf and the source logo in details and heroes. The old series images in `browse_artwork.json` were captured by list position and are excluded from presentation. Those keys only establish route evidence. For 44 route-only entries the manifest lists the app's URL-derived fallback spelling. A live title wins. The owner-supplied PNG for Always Be Prepared is scoped to `always-be-prepared_30`. Its secondary local fallback is `show_prepared_wide.webp`. Other unavailable logos use the live title as text. No official assets were replaced.
- The inventory is historical. BrowseRepository excludes Memes and CS Productions by their section routes and ignores page navigation links. It merges split cards by category slug and preserves valid entries with missing images. Popular without a series ID is navigation. A real numbered Popular series remains eligible. Gallery Dumps is plural. Week in Crazy [Archived] is separate from the This Week feed. This Week keeps its existing masthead (`show_weekly_wide.webp`). Video headlines, source badges and playback targets remain data-driven.
- Favorites requires an EFukt series route. BaddieHub's `only-fans` fixture supports the recorded Only Fans spelling. The lookup also accepts OnlyFans. XMegaDrive fixtures use both FemDom and Femdom. Tickling is fixture-only, outside the recording. Its empty-image fixture stays on the shelf with a fallback while artwork is unavailable.

## Reproducing the lettering

No generation tooling runs in Gradle, Android or CI. The committed transparent images are the production inputs. To regenerate locally from the repository root with Node, use `node tools/shows/press.js` followed by `node tools/shows/map.js`. The first command validates the exact wording of both layouts, renders the ink and updates artwork keys. It takes an optional regex for a partial rerender. The second validates the catalog and emits the Java switch. The authoring environment used @napi-rs/canvas 0.1.100, sharp 0.35.5, Open Sans ExtraBold and URW Base35 at the Linux paths in press.js. Only the rendered lettering is distributed. No fonts, image crops from the reference sheet or remote generator are used by the app.

A vertical bar marks a line break. The equals sign reuses the break points with wider proportions. The fields after the composition select lettering construction, glyph master, ink, depth, accent, angle, shear and decoration. The hand-drawn block alphabet and the cuts for Funny and WTF are stored as paths. Clipping, edge contrast, spacing and texture need inspection at 192 × 108 and 148 × 206 dp.

## Home shelf headings

`ShowsShelfHeading` pairs the eight fixed shelf names with their marks. This Week keeps the original lettering. Run `node tools/shows/shelf-marks.js` to render the other seven transparent WebPs with the same offline dependencies as the title artwork, plus URW Z003 Medium Italic. The program draws the symbols and lettering locally. It uses no downloaded logos or provider requests. The marked text remains available as an Android accessibility heading. Large system font settings above 1.3 use wrapping native text.

Review the 288 dp heading sheet and the complete shelf view with the [Roborazzi checks](../../docs/engineering/developer-toolkit.md). Changing a heading does not change how a card, detail or hero selects its title.

## Verification

- ShowsArtCatalogTest checks every resource pair, the named exceptions, route isolation and unknown titles.
- ShowsSurfaceTest and ShowsPosterGalleryTest render native Android views with synthetic backgrounds. Their PNGs appear under `app/build/reports/visual-tests/`. The contact sheets use one pixel per dp for review. The comparison fixtures do not access provider pages.
- ShowsBaddieCoversTest isolates direct directory loading, a missing cover and a warm rebind. It excludes independent hero requests. On the same SDK 35 native graphics fixture, Beta 17 requested two first pages and made one image fetch, leaving the valid landscape directory image blank after 1,500 simulated ms. Beta 18 requested zero first pages, made one image fetch and filled the same portrait bounds. A warm rebind reused the bitmap without another fetch. These are controlled request counts, with no live network or physical-device timing.
- On hardware, check fast flings, low memory, font scaling, rotations, portrait crops, live category labels and official logos. Open an episode and use Back to check rail position and playback continuity.
