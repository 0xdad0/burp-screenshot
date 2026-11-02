# Burp Screenshot

Burp Suite extension (Montoya API) that renders an HTTP request and/or response into a PNG or JPG for pentest reports.
Selected headers are removed automatically, chosen fields get a red (configurable) border, and everything is configurable
from the "Burp Screenshot" tab. The image is drawn with Java2D into a `BufferedImage`; no screen capture is involved.

## Build

Requires JDK 21 and Gradle (tested with 9.x). The Montoya API is `compileOnly`; the only bundled library is the Brotli
decoder `org.brotli:dec` (MIT licensed upstream), copied into the single output jar by the `jar` task (no shadow plugin).

```bash
JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-21.0.6.7-hotspot" gradle build
# jar: build/libs/burp-screenshot-1.1.0.jar  (drop-in, self-contained)
```

`gradle test` runs headless self-checks of the Burp-free core (filtering, rule spans, wrapping, file names, JSON round
trips, profiles migration, JSON pretty-print and span mapping, exact selection mapping, brotli, shared headers file,
Obsidian embed, rendering). To also dump sample images: `gradle test -Dshot.sample.out=/some/folder`.

## Load in Burp

Extensions > Installed > Add > Extension type Java > select `build/libs/burp-screenshot-1.1.0.jar`.

## Use

Right-click a Proxy HTTP history row (multi-select works, max 25), a Repeater request/response, or any message
editor/viewer and choose:

- **Screenshot request/response**: dialog with profile selector, output mode, PNG/JPG, light/dark theme, clipboard,
  save to file, save to Obsidian, highlight current editor selection, "remember these choices in the profile". The chosen
  profile becomes the active one.
- **Screenshot request/response (quick, defaults)**: no dialog; uses the active profile's defaults.
- **Screenshot (edit highlights...)**: interactive editor window, see below.

The result of each capture is reported in the Burp event log; warnings (unreadable shared headers file, selection that
could not be mapped) go to the extension output; failures also to the error output.

Modes: request only, response only, side by side, stacked. If the response is missing (for example an unsent Repeater tab)
the request is rendered alone in the two-pane modes; "response only" then fails with an error event.

### Exact selection highlight

With text selected in a message editor and "highlight the current editor selection" on, exactly the selected characters
are boxed (not every occurrence). The selection byte range is mapped to the displayed text, accounting for removed
headers, tab expansion, multibyte characters and JSON pretty-printing; wrapping is handled by the per-row boxes. If the
range cannot be mapped (selection inside a removed header, a decoded gzip/deflate/br body, out of range), the extension
logs "editor selection could not be mapped ..." and falls back to a literal case-insensitive highlight of each selected
line (every occurrence in that message).

## Edit and capture window

Menu item **Screenshot (edit highlights...)** (or the "Edit highlights..." button of the capture dialog) opens a window for
one message. With several rows selected it opens for the first row only and says so in the extension output. It is
non-modal; all its state is per capture and not persisted, except rules you save explicitly.

- **Panes**: request and response in read-only, selectable monospace panes (font from the active profile) showing the text
  that will be rendered: headers removed, JSON pretty-printed (if on), tabs expanded, masking applied, profile rule
  highlights as translucent rule-colored backgrounds. The layout (request only, response only, side by side, stacked) is a
  combo in the window, initialised from the profile; the live preview honors it.
- **Manual highlights**: select text with the mouse and press "Highlight selection" (Ctrl+H, or the right-click menu), or
  tick "Double-click highlights word". Color and border width are chosen in the toolbar (defaults from the profile). A
  selection over several lines is ONE highlight (one list entry, removed and undone as a unit). They appear immediately as
  colored rounded borders drawn as one shape in the chosen multi-line style, are listed in the side panel (pane, lines,
  text, color, width) with Remove, Clear all, Undo and Redo, and clicking one in a pane selects it in the list. The toolbar
  has a "Multi-line highlights" combo for this capture. They are independent of the rules; untick "Also apply profile rules" to render only the
  manual ones. A Burp editor selection that started the capture becomes the first manual highlight (exactly the selected
  characters), instead of the literal fallback rule.
- **Header toggles**: right-click a header line, "Remove this header for this capture" or "Restore ...". Removed lines stay
  visible, struck through in red with the removing entry; restored lines are marked `+` in green. "Reset header toggles"
  clears them. The window also has per-capture switches for masking and JSON pretty-print.
- **Live preview**: the real renderer output below the panes (about 250 ms debounce, zoom fit width, 100%, 50%).
- **Save as rule...**: for the selected manual highlight (or the current pane selection) it opens a pre-filled rule form:
  a header-value rule when the whole value of a header is selected, a cookie rule for a whole cookie value, a JSON field rule
  for a whole JSON value (with or without the quotes), a parameter rule for a query/form value, otherwise a literal text
  rule (for a multi-line highlight the suggestion uses its first line only, and the form says so). After confirmation the rule is added to the active profile and saved. With masking on, the suggestion is computed
  on the masked text, so switch masking off first.
- **Save / Copy / Save to Obsidian / Cancel**: use the same delivery code as the menu actions (output folder and file name
  template, clipboard, Obsidian attachments folder, note embed, caption and figure counter). The window stays open after a
  delivery so you can produce several outputs.

Technically, a manual highlight runs from (line, column) to (line, column) in displayed coordinates and is also anchored to
the source offsets, so it survives header toggles and pretty-print changes (a highlight on a removed header is hidden, not
lost). The renderer receives it as explicit per-line pieces that share one group id, so wrapped and multi-line highlights are
drawn as a single shape.

## Profiles

The settings tab starts with a profile bar: select, New, Duplicate, Rename, Delete. "Save settings" writes the form into
the selected profile; selecting a profile makes it active (the quick action and the dialog default use it); switching
profiles discards unsaved form edits. "Export this profile..." writes its JSON; "Import as new profile..." adds a profile
named after the file. Profiles are stored in Burp preferences under `profiles.json`. An existing single-profile install
(`settings.json`, versions 1.0.x) is migrated into a profile called "Default" on first start; the old key is left untouched.

## Settings tab

Sections, top to bottom: Profiles, Output (layout mode as radio buttons with small pictograms, format, theme, clipboard,
file, folder, file name template, caption), Layout, Side by side, JSON and labels, Headers (removal list and shared
headers file), Highlights, Masking, Regex tester (collapsible), Obsidian. The action bar (Save settings, Reset to
defaults, Import, Export) stays visible below the scroll area.

### Highlight rule table

Columns: On, Name, Target, Scope, Regex, Literal, Color, Width, Matches. Cells are edited inline; the color cell opens a
color chooser (or use "Default color" to clear it). Buttons: Add, Quick add, Duplicate, Delete, Move up, Move down.

- **Literal**: tick it and the Regex cell is matched verbatim (escaped for you), no regex syntax needed.
- **Validation**: an invalid regex gets a red border on the cell, a tooltip with the error and an inline message under
  the table. Invalid rules are skipped in the preview and in the output, never fatal. Saving is refused until fixed.
- **Matches**: number of matches of each rule in the tester samples, updated live.
- **Quick add** presets (each creates an ordinary, editable rule): header value by name, entire header line by name, cookie
  value by cookie name, JSON field value by key, form or query parameter by name, literal text, Bearer / JWT token, URL
  path (request line), status line. Names you type are regex-escaped.

### Regex tester and live preview

Expand "Regex tester and live preview" at the bottom of the Highlights/Masking area. It works on the current unsaved
form values of the active profile and refreshes about 350 ms after any edit.

- Two editable areas hold a sample request and response (realistic defaults). Buttons: "Load from last captured message"
  (the last request/response seen by the capture action in this session, disabled until there is one), "Paste from
  clipboard" (goes to the response area when the text starts with `HTTP/`, else to the request area) and "Reset sample".
- Tab "Headers and highlights": every header line is shown as kept, or as removed (red, struck through) with the entry
  that removed it (`profile list: Sec-Fetch-*` or `shared headers file: ...`). Highlighted spans have the rule color as
  background, masked spans are solid bars, and a legend lists each rule with its match count or its regex error.
- Tab "Rendered preview": the real renderer output (same code path as a capture), with zoom (fit width, 100%, 50%). It
  honors the layout mode and all profile settings; notes such as a missing shared headers file or the stacked
  fallback are shown above the image.

### Layout mode and side by side

The layout mode (request only, response only, side by side, stacked) is a per-profile setting. It is the default of the
capture dialog, drives the quick action and the tester preview. Side by side adds:

| Setting | Meaning |
|---|---|
| Request pane share | Percent of `2 x width` given to the request pane (20 to 80, default 50 = equal). The response pane gets the rest. |
| Gap | Pixels between the panes (default 1); a thin divider is drawn in it. |
| Same height | On: one shared divider and equal-height panes. Off: each pane is drawn as a separate card of its natural height. |
| Fall back to stacked above | If the image width (`2 x width + gap`) would exceed this many pixels, the capture is rendered stacked instead and a note is logged. 0 disables the fallback. Default 2400. |

## Configuration reference (per profile)

"Preview" renders a built-in sample message with the unsaved form values.

| Setting | Meaning |
|---|---|
| Image width | Pixel width of one message panel. Side by side doubles it (plus a 1 px divider). |
| Font family / size | Falls back to `Monospaced` if the family is not installed. Default Consolas 13. |
| Padding | Inner margin in px (minimum 8 so borders are never clipped). |
| Wrap / truncate | Wrap breaks after a space when possible, else at the character that overflows. Truncate cuts each logical line and appends `...`. |
| Max body lines | Visual body lines kept (0 = unlimited). The rest is replaced by `[... truncated ...]`. Bodies above 256 KiB are cut before decoding. |
| Default highlight color / border width | Used when a rule has no color/width (default `#E02020`, 2 px). |
| Rounded borders | Rounded or square highlight rectangles. |
| Multi-line highlight style | How a highlight that occupies several rows (a match wrapped over rows, a multi-line manual selection or editor selection) is drawn. "Continuous rectangle" (default): one rectangle, the bounding box of all its rows. "Contour outline": one stepped closed outline that hugs the rows with no inner lines. "One box per line": the old behavior. Single-row highlights are identical in all styles. Adjacent non-overlapping highlights are never merged. Can be overridden per capture in the editor window; the tester and live previews follow it. Profiles saved before this setting use the default. |
| Caption / watermark | Small grey text at the bottom right; supports the file name placeholders. |
| Pretty-print JSON | Bodies starting with `{` or `[` that parse as valid JSON are re-indented (2 spaces); invalid JSON stays raw. Highlight rules, masking and selection mapping operate on the displayed text. |
| Color JSON tokens | Keys, strings, numbers and `true/false/null` get distinct colors (valid JSON bodies only; works with or without pretty-print). |
| Pane title bars | Optional "Request" / "Response" bars above each pane; labels are configurable. |
| Status line | Shown right-aligned on the response bar. Template placeholders: `{status}` (for example `HTTP 200 OK`), `{size}` (response body bytes as received, for example `1.2 KB`), `{elapsed}` (for example `85 ms`, only when Burp has timing data; empty parts and their commas vanish). Default `{status}, {size}, {elapsed}`. |
| Output defaults | Mode, format, theme, clipboard, save, save to Obsidian, selection highlight. These pre-fill the dialog and drive the quick action. |
| Output folder | Created if missing. Default `~/burp-screenshots`. Existing files are never overwritten (`-1`, `-2` suffix). |
| File name template | Placeholders `{date}` (yyyy-MM-dd), `{time}` (HHmmss), `{host}`, `{method}`, `{path}` (without query). Values are sanitised to `[A-Za-z0-9._-]`. Extension is added from the format. |
| Headers to remove | One entry per line, case-insensitive, whole header name. Plain names support `*` (`Sec-Fetch-*`); prefix `re:` for a regex (`re:^X-(Forwarded\|Real)-.*$`); `#` starts a comment. Defaults: Cookie, Authorization, User-Agent, Accept, Accept-Encoding, Accept-Language, Connection, Upgrade-Insecure-Requests, Sec-Fetch-*, Sec-Ch-Ua*. The start line is never removed. |
| Shared headers file | Optional path to `{"headers": ["Cookie", "Authorization", "Sec-Fetch-*"]}` (same contract as burp2obsidian). Names are case-insensitive with `*` wildcard. Read again for every screenshot (no caching); a missing or invalid file is logged as a warning and ignored. Removed in addition to the profile's own list. The tab has a button that creates a sample file at the chosen path if it does not exist. |
| Highlight rules | Fields: enabled, name, target (REQUEST / RESPONSE / BOTH), scope, regex (or literal text), color `#RRGGBB`, width. Scopes: `LINE` (start line and header lines), `NAME` (header name), `VALUE` (header value), `BODY`, `ANY` (everything). Matching is case-insensitive and per logical line. A match that wraps gets one box per visual row. |
| Masking | Off by default. Regex matches in the whole message are replaced by a solid bar of the same length before drawing, so the secret is not present in the image. Highlight rules are evaluated on the unmasked text. |

Body handling: binary bodies (NUL or many control bytes) become `[binary N bytes]`. `Content-Encoding` values `gzip`,
`deflate` and `br` (Brotli) are decoded first, comma-separated chains right to left; if decoding fails the body is shown
as binary. Tabs become four spaces; other control characters are shown as `.`.

## Obsidian embed

Per profile: "Save to Obsidian" (also a checkbox in the dialog), attachments folder (absolute, for example
`<vault>/attachments`), optional note (absolute path of a `.md` file), caption template and the next figure number.

When on, the image is written into the attachments folder (same file name template, collision-safe `-1`, `-2` suffix).
If a note is set, this block is appended to it (the note and its folders are created if absent; a blank line separates
it from existing content):

```
![[2026-10-30_140509_shop.example.com_POST_api_login.png]]
*Figure 7 – POST /api/login*
```

The caption comes from the template (default `*Figure {fig} – {method} {path}*`; placeholders `{fig}`, `{date}`,
`{time}`, `{host}`, `{method}`, `{path}`; empty template = no caption line). `{fig}` is a counter stored in the profile
and incremented after every embed that was appended to a note; edit "Next figure number" to reset it. With no note set,
only the image is saved and the counter is untouched. This is independent of "Save to file".

## Layout of the code

- `shot.core`: Burp-free logic (`Profiles`, `Settings`, `Rule`, `RulePresets`, `HeaderFilter`, `Highlighter`, `Prep`, `JsonFmt`, `Layout`, `Plan`, `Tester`, `Overrides`, `Manual`, `ManualModel`, `Display`, `Promote`, `Shapes`, `Names`, `Obsidian`, `Json`, `ShotRenderer`, `Output`).
- `shot.burp`: Montoya glue (`ScreenshotExtension`, `Menu`, `CaptureDialog`, `SettingsPanel`, `RulesPanel`, `TesterPanel`, `EditorWindow`).
