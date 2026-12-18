# README artwork and previews

These files belong to the GitHub README. They do not ship in the Android APK.

## Branding

- `hero.svg` and `hero-mobile.svg` reuse the path geometry from [the existing official insignia](../zerochill-hero.svg). This is the compact devil insignia, not the full character mascot. Text remains vector text; there are no scripts, animations or remote fonts.
- `download.svg` and `releases.svg` are linked image buttons. Their actual destinations are ordinary links in the root README.
- `appearance-wide.svg` is the editable source for `appearance-wide.png`. Its only image dependency is the adjacent `appearance.png`. Use the PNG in the README because image loading inside an SVG is not consistent across image proxies.
- All graphics have their own dark background so they remain legible in GitHub light and dark modes. The root README uses a narrow-screen hero and a full-width app capture for the mobile Appearance preview.

## Actual app renders

The PNG captures are unmodified copies of the repository's Android toolkit screenshots at **9.1 candidate commit `8847def37b848fb0649c06f23abf6fddf65dd407`**. The Android views are real; the artwork and sample identities come from offline fixtures. They do not contain live provider media, account data or private messages.

| README asset | Original capture |
| :--- | :--- |
| `appearance.png` | [appearance-overdrive.png](https://github.com/Addy37/ZEROCHILL/blob/8847def37b848fb0649c06f23abf6fddf65dd407/app/src/toolkitTest/screenshots/appearance-overdrive.png) |
| `appearance-fonts.png` | [appearance-expressive-editor.png](https://github.com/Addy37/ZEROCHILL/blob/8847def37b848fb0649c06f23abf6fddf65dd407/app/src/toolkitTest/screenshots/appearance-expressive-editor.png) |
| `shows-zerochill.png` | [interface-shows-zerochill.png](https://github.com/Addy37/ZEROCHILL/blob/8847def37b848fb0649c06f23abf6fddf65dd407/app/src/toolkitTest/screenshots/interface-shows-zerochill.png) |
| `shows-classic.png` | [interface-shows-classic.png](https://github.com/Addy37/ZEROCHILL/blob/8847def37b848fb0649c06f23abf6fddf65dd407/app/src/toolkitTest/screenshots/interface-shows-classic.png) |
| `shows-material-3.png` | [interface-shows-material-3.png](https://github.com/Addy37/ZEROCHILL/blob/8847def37b848fb0649c06f23abf6fddf65dd407/app/src/toolkitTest/screenshots/interface-shows-material-3.png) |

The wide Appearance graphic places the same `appearance.png` capture in a decorative frame. The theme swatch colors match `DockTheme.presets()` and `AppearanceTheme.roles()` at the same commit. It does not invent app controls or change the capture's contents.

## Updating this page

1. Check the latest public release and active development branch before changing feature claims. The main download and release badge use GitHub's latest stable endpoints. A candidate's version is not proof of publication.
2. After 9.1 is published, replace the root README's preview status and candidate link with its verified public release link. Keep the sample-artwork label.
3. Capture future previews with the existing Android Developer Toolkit. Copy the original PNGs here, record their source commit in this table, and keep the Android test references unchanged.
4. If the Appearance capture or headline changes, render `appearance-wide.svg` to its PNG at 1400 × 880. Inkscape can resolve the adjacent image: `inkscape appearance-wide.svg --export-type=png --export-filename=appearance-wide.png`. An SVG renderer with the image embedded in memory is also suitable. Do not load remote fonts or media while rendering.
5. Check the rendered README at narrow and desktop widths, in both GitHub color modes. Open the disclosure sections, follow local links, and confirm the APK link still points to the latest published stable asset.

The README intentionally uses standard GitHub Markdown, supported HTML, static images and disclosure sections. It has no custom CSS, JavaScript, tracking scripts or third-party layout service.
