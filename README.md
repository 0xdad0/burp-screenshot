# Burp Screenshot

Burp Suite extension (Montoya API) that turns an HTTP request and/or response into a PNG or JPG for pentest reports, or
copies it as text. Noisy headers are removed, chosen fields get a colored border, everything is configurable per profile
from the "Burp Screenshot" tab. Images are drawn with Java2D, no screen capture.

## Build and load

Requires JDK 21 and Gradle.

```bash
JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-21.0.6.7-hotspot" gradle build
# build/libs/burp-screenshot-1.3.0.jar (single drop-in jar)
```

Releases: push a tag `vX.Y.Z`; CI builds and tests with `-Pver=X.Y.Z` and publishes the jar. Pushes and PRs to master only build and test.

Burp: Extensions > Installed > Add > Java > select the jar.

## Use

Right-click a Proxy history row (multi-select up to 25), a Repeater message or any message editor:

- **Screenshot request/response**: dialog (profile, layout, format, theme, width, copy/save), then render.
- **Screenshot request/response (quick, defaults)**: no dialog, uses the active profile (one click).
- **Screenshot (quick width)**: submenu with the profile width and the profile's preset widths (setting "Quick widths"), one
  click each, no dialog.
- **Screenshot (edit highlights...)**: interactive window, see below.
- **Copy as text**: Copy request, Copy response, or both, as Markdown (fenced `http` blocks) or raw. By default the text gets
  the same header removal, masking and JSON pretty-print as the image. Several rows are separated by `---`.

Layouts: request only, response only, side by side (default), stacked. Panes are drawn like Burp's message editor (grey Request/Response bar with Pretty/Raw/Hex tabs, orange active tab; Burp-like light and dark colors; "Title bars" turns the bar off). If the message was selected in an editor, the selected text
is boxed exactly (not every occurrence).

## Edit and capture window

Per capture, nothing is saved unless you choose so.

- Select text in the request or response and press **Highlight selection** (Ctrl+H). A multi-line selection is one shape.
- Right-click a header line to remove or restore it for this capture only. Mask and JSON pretty-print can be toggled too.
- **Mask selection** (button or right-click) replaces the selected text with a solid bar for this capture only, without a rule;
  **Collapse lines** replaces the lines of the selection with `[... N lines omitted ...]`. Both are listed (masked text is never
  echoed in the list), undoable, and also apply to Copy as text.
- **Also apply profile rules** off renders only your manual highlights.
- **Image width** spinner (starts at the profile width; per pane in side by side) with the resulting total width shown, **Reset**
  and **Save width in profile**.
- Live preview of the real image; Undo/Redo and Remove for highlights.
- **Save as rule...** turns a highlight into a profile rule.
- Buttons: Save image, Copy image, Copy request/response/both as text.

## Settings

A fixed bar manages profiles (select, New, Duplicate, Rename, Delete, Import, Export, Save, Reset). Profiles live in Burp
preferences. Four sub-tabs:

- **Output**: layout, format, theme, copy/save, folder, file name (`{date}` `{time}` `{host}` `{method}` `{path}`), image
  options (width, quick widths, font, wrapping, max body lines, JSON pretty-print and colors, title bars, status line), side-by-side
  options, text copy options.
- **Header**: headers to remove, one per line (`Name`, `Sec-Fetch-*` wildcard or `re:<regex>`, `#` comment), plus an
  optional shared file `{"headers": ["Cookie", "Sec-Fetch-*"]}` applied in addition and re-read on every use.
- **Highlight**: rule table (target, scope, regex or literal, color, width, match count) with **Quick add** presets
  (header value, cookie, JSON field, parameter, Bearer/JWT, URL path, literal text...), border style for multi-line
  highlights (continuous rectangle, contour, one box per line) and masking regexes that replace secrets with a solid bar.
- **Test Preview**: paste or load a sample request/response to see which headers are kept or removed, what gets
  highlighted per rule, and the rendered image, using the unsaved form values.

Width: the profile width can be overridden per capture (dialog, quick-width menu, editor window; clamped to 200..6000 px).
The side-by-side maximum-width fallback to stacked is checked on the resulting total width (2 x width + gap). "Quick widths"
is a comma-separated list (default 600, 900, 1200, 1600); invalid entries are ignored.

Masking is **on by default** (new profiles; saved profiles keep their own choice) with presets for `Authorization`, Bearer
tokens, JWTs, `Set-Cookie`/`Cookie` values, `api_key` and `password=`/JSON secrets. A mask or rule regex that takes longer than
250 ms on one line is aborted: a rule is skipped with a note, a mask hides the whole line (fail closed).

Pretty-print covers JSON, XML and HTML (script/style/pre/textarea and comments are kept verbatim; HTML is indented heuristically).

- **Image scale** (1 to 3): same layout, N times the pixels, for crisp images in Word/PDF.
- **Numbered badges** on every highlight, optionally with a **legend strip** (rule name or selection text per badge, masked text stays masked).
- **Notes embed**: with "Save image to file" and the embed option on, the clipboard gets `![[file.png]]` and a caption
  (`Notes caption`, `{n}` = figure counter kept in the profile, Reset in Settings) instead of the image. Point the folder at the
  vault attachments folder. With several rows selected the clipboard keeps the last one.

Binary bodies are shown as `[binary N bytes]`; gzip, deflate and Brotli bodies are decoded; bodies over 256 KiB are cut.

`gradle test` runs the Burp-free tests; add `-Dshot.sample.out=<folder>` to also write sample images.
