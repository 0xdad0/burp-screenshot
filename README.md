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
- **Screenshot mode...**: interactive window, see below.
- **Hotkey** (default `Ctrl+Alt+S`): opens the screenshot mode for the message in the focused editor or the selected row, in
  Proxy history, Repeater, Organizer, Site map and Intruder results. Change it in the Burp Screenshot tab (Screenshot mode hotkey: click the field, press the combination, Apply); it is also listed in Burp > Settings > Hotkeys.
- **Copy as text**: Copy request, Copy response, or both, as Markdown (fenced `http` blocks) or raw. By default the text gets
  the same header removal, masking and JSON pretty-print as the image. Several rows are separated by `---`.

Layouts: request only, response only, side by side (default), stacked. Panes are drawn like Burp's message editor (grey Request/Response bar with Pretty/Raw/Hex tabs, orange active tab; Burp-like light and dark colors; "Title bars" turns the bar off). If the message was selected in an editor, the selected text
is boxed exactly (not every occurrence).

## Screenshot mode window

Right-click > **Screenshot mode...**. Laid out like the Caido screenshot mode; per capture, nothing is saved unless you press **Update**.

- **Top bar**: **Save Screenshot**, **Copy To Clipboard**, **Preview** (rendered image under the panes, off by default) and Close.
- **Panes**: URL bar, request and response with line numbers (long lines wrap at any character, nothing is cut off), footer with `2,027 bytes | 1270ms`. Right-click a header line to
  remove or restore it for this capture only.
- **Template**: the active profile. **Update** saves width, layout, multi-line style, headers, masking, pretty-print and response
  info into it; the refresh button goes back to the profile values.
- **Headers to Hide**: one per line (`Name`, `Sec-Fetch-*`, `re:<regex>`), for **Both**, **Request** or **Response** only.
  Prefix with `!` to always show a header (also works in the profile list). A line under the box counts the hidden and shown headers of each side. **Reset header toggles** undoes the right-click choices.
- **Rows to Display**: number of body rows in the image (0 = all); longer bodies are cut around the highlights. Changing it shows the preview, because the panes always show the whole message.
- **Layout** (side by side, stacked, request only, response only) and **Content Width** (px per message).
- **Image Quality**: 1x to 4x, shown as the output width and DPI (96 x scale).
- **Metadata**: **Show Full URL** (a bar above the panes with the complete URL: scheme, host, port, path and query; wraps when long),
  **Show Timestamp** (capture time in the image caption), **Show Response Info** (status, size, time on the
  response bar), JSON/XML/HTML pretty-print.
- **Highlights** (+ or Ctrl+H): select text in a pane; a multi-line selection is one shape. Color, border width, multi-line
  style, **Apply profile rules** off renders only your manual highlights, Undo/Redo, Remove, **Save as rule...** turns one into a profile rule.
- **Redactions** (+ = mask): replaces the selection with a solid bar, **Collapse** replaces its lines with `[... N lines omitted ...]`.
  Masked text is never echoed in the list, both are undoable and also apply to Copy as text. **Apply profile masking** toggles the profile regexes.
- **Copy as Text**: request, response or both.

## Settings

A fixed bar manages profiles (select, New, Duplicate, Rename, Delete, Import, Export, Save, Reset). Profiles live in Burp
preferences. Four sub-tabs:

- **Output**: layout, format, theme, copy/save, folder, file name (`{date}` `{time}` `{host}` `{method}` `{path}`), image
  options (width, quick widths, font, wrapping, max body lines, JSON pretty-print and colors, title bars, status line, complete URL bar), side-by-side
  options, text copy options.
- **Header**: headers to remove, one per line (`Name`, `Sec-Fetch-*` wildcard or `re:<regex>`, `#` comment), plus an
  optional shared file `{"headers": ["Cookie", "Sec-Fetch-*"]}` applied in addition and re-read on every use.
- **Highlight**: rule table (target, scope, regex or literal, color, width, match count) with **Quick add** presets
  (header value, cookie, JSON field, parameter, Bearer/JWT, URL path, literal text...), border style for multi-line
  highlights (continuous rectangle, contour, one box per line) and masking regexes that replace secrets with a solid bar.
- **Test Preview**: paste or load a sample request/response to see which headers are kept or removed, what gets
  highlighted per rule, and the rendered image, using the unsaved form values.

Width: the profile width can be overridden per capture (dialog, quick-width menu, screenshot mode window; clamped to 200..6000 px).
The side-by-side maximum-width fallback to stacked is checked on the resulting total width (2 x width + gap). "Quick widths"
is a comma-separated list (default 600, 900, 1200, 1600); invalid entries are ignored.

Masking is **on by default** (new profiles; saved profiles keep their own choice) with presets for `Authorization`, Bearer
tokens, JWTs, `Set-Cookie`/`Cookie` values, `api_key` and `password=`/JSON secrets. A mask or rule regex that takes longer than
250 ms on one line is aborted: a rule is skipped with a note, a mask hides the whole line (fail closed).

Pretty-print covers JSON, XML and HTML (script/style/pre/textarea and comments are kept verbatim; HTML is indented heuristically).

- **Image scale** (1 to 4, default 2): same layout, N times the pixels, for crisp images in Word/PDF. The file carries the
  matching DPI (96 x scale; PNG pHYs, JPEG JFIF) so Word and PDF tools size it correctly. Profiles saved at 1x before this
  default are raised to 2x once. A capture that would exceed 60 megapixels is rendered at a lower scale, with a note.
- **Numbered badges** on every highlight, optionally with a **legend strip** (rule name or selection text per badge, masked text stays masked).
- **Notes embed**: with "Save image to file" and the embed option on, the clipboard gets `![[file.png]]` and a caption
  (`Notes caption`, `{n}` = figure counter kept in the profile, Reset in Settings) instead of the image. Point the folder at the
  vault attachments folder. With several rows selected the clipboard keeps the last one.

Long bodies (more rows than "Max body lines") are cut, but never past a highlight: when a selection, a manual highlight or a rule
match would fall in the cut part, the image shows a window of 3 rows around each highlight with `[... truncated ...]` before,
between and after. If they do not all fit, rule matches stop counting, then the window starts at the first selection or manual
highlight. Headers are always shown.

Binary bodies are shown as `[binary N bytes]`; gzip, deflate and Brotli bodies are decoded; bodies over 256 KiB are cut.

`gradle test` runs the Burp-free tests; add `-Dshot.sample.out=<folder>` to also write sample images.
