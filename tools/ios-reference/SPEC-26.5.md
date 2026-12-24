# dboard – iOS 26.5 reference measurements and project status

Reference device: iPhone 17, iOS 26.5 simulator, 402 × 874 pt @3x (screenshots 1206 × 2622 px).
The older `SPEC.md` was measured on iOS 27.0 and is **superseded** by this file wherever they differ.
Reference stills (light + dark, 42 variants) are in `ref-26.5/`; comparison scripts are in `../android-compare/`
(they still contain absolute paths of the old scratchpad – adjust `SC=` at the top of each script).

## Geometry (pt, relative to the keyboard frame top)

| item | value |
|---|---|
| letters frame | y 539, height **335** (27.0 had 328); key rows at 52 / 106 / 160 / 214, key h 43, bar h 44 |
| dock (emoji / mic) centres | y 294.8 / 294.0 (7 pt lower than on 27.0) |
| pad frame (number / phone / decimal) | top 566, height **308**; keys top 24, pitch 54, h 48; margins L 4.667 / R 6, gaps 6 |
| container top corners | radius 27, smoothing 0.8 (squircle); bottom corners follow the device display radius |
| phone pad `+ * #` key | text glyphs: `+` centre (-14.4, -0.6), `*` small, raised (+0.3, -6.4), `#` slanted 10.5° (+14.67, -2.23) from key centre |
| `#+=` label | about 0.72 × the size of `123` / `ABC`; `.` and `,` on the number page sit 3 pt lower, `-` 1.6 pt higher than Inter's default |

## Colours (sRGB, composited over white / black app background)

| | light | dark |
|---|---|---|
| background | 226,228,232 | 23,23,23 |
| key | 255,255,255 | 61,61,61 |
| held function key (shift, delete) | 197,197,200 | 125,125,125 |
| separator | 208,210,215 | 50,50,52 |
| bar text / pill text | 54,56,60 / 43,46,49 | 172 / white |
| pill fill | 235,237,240 | 115,115,115 |
| return key blue | 0,122,255 | 0,122,255 |
| selected accent cell | 0,136,255 + white text | 0,145,255 + white text |
| top edge rows (3 px) | 249,250,253 · 243,245,248 · 236,238,241 | 59,59,62 · 50,50,52 · 41,41,41 |
| side glow | white α≈0.09 (1 px) and 0.12 (2 px) | none |

`123` / `ABC` keys show no pressed colour (they switch on release).

## Key callout (26.5 is a balloon, not the floating rect of 27.0)

Head 58 pt wide (clamped to 55.6 pt at the screen edges, margins 6.67 / 6.33), top at key top − 65.5; full width until about −14.5, S-shaped
neck down to key width at +5, shaft = key rect with 7.8 pt bottom corners. Dark fill is a vertical grey gradient
(75 → 84 → 82 → 85, stops in `KeyboardView.CALLOUT_GRAD_Y`), light is white. Glyph 34.2 pt.

## Accent (long-press) panel

Height 67.67, 5 pt above the key, inner padding 10.67 / 10.33, cell height 47.33 (radius 12), **cell width = key width + 4** (shrinks to fit when the
list is long), panel kept inside x 4.67 … 399.67, the key's own glyph is centred above the key and pre-selected.
Fill: white (light) / grey gradient 69 → 83 (dark). Lists and base index are in `Layouts.ACCENTS`
(captured one by one from the simulator; letters w q p f j x v b m and most symbols have none).

## Behaviour notes

* `'` typed on the numbers or symbols page returns to the letters page; space on the numbers page does too.
* Tapped `'` / `"` become curly quotes (smart punctuation); picking them from the long-press panel inserts the straight ones.
* `numbersAndPunctuation` keyboard type has no emoji key (dock shows the mic only).
* Complete valid word in the bar: `“word” | completion | completion` (the word itself excluded).

## Persian (fa) – measured on the same simulator (`fa@sw=Persian`, globe key)

The iOS Persian keyboard has **no QuickType bar**; its frame is 308 pt (top 566) and row 1 starts 25.33 pt below it, i.e. at the same
absolute y (591.3 pt) as row 1 of our 335 pt frame (52 pt below its top). dboard therefore keeps the English frame and row tops
(52 / 106 / 160 / 214) and puts its own bar into the strip above; the Persian bar is **not** measured (see "Own design" below).

| item | value |
|---|---|
| letters page | 11 columns `ضصقفغعهخحجچ / شسیبلاتنمکگ / ظطژزرذدپوث` (**dboard uses Gboard's arrangement on request: `ضصثقفغعهخحج / شسیبلاتنمکگ / ظطژزرذدپوچ`**, `PERSIAN_ROWS` in `Lang.kt`), margins 7.5, gaps 6, key w 29.73, key h **41.33** (English 43); no shift – delete (w 29.73) closes row 3 |
| numbers / symbols pages | 10 columns, key w 33.3; row 3 = side key (`#+=` / `۱۲۳`, 44.33) · 5 punctuation keys (block inset 14.33 from the side keys) · delete (44.33) |
| bottom row | mode 42.67 · emoji 43.33 · space (to the ZWNJ key) · ZWNJ 42.67 (`ً` on the numbers pages) · return 92; with several languages the dock shows globe + mic |
| digits / signs | `۱۲۳۴۵۶۷۸۹۰`; zero is a small diamond, `٫` (numbers page) a small comma, `٬` (symbols page) a tapered slash 2.0 → 1.2 pt wide, `٪` two diamonds + flat-ended slash |
| bracket mirroring | the `(` key inserts `)` and `)` inserts `(` (same for `«` `»`) – the glyphs are drawn as on the key |
| smart quotes | `'` `"` on the symbols page insert `‘` `“` (after `(`) and stay on the page |
| double space | two quick spaces give `. ` on the English keyboard but stay **two spaces** on the Persian one (same two-call probe on both) – dboard's "." shortcut is English-only |
| back to letters | after typing `ً`, `٫`, `٬` or `'` the keyboard returns to the letters page (like English `'`); ZWNJ (U+200C) stays on the letters page |

Persian colours: accent cell **0,122,255 in both themes** (English dark: 0,145,255); light panel / callout white; dark accent panel is a grey
gradient `75 77 80 82 83 84 84 83 81 81` (top → bottom) and the dark callout `73 74 77 80 81 81 81 80 79 79 79 80 80 79`
(`Theme.panelLevelsFa`, `calloutLevelsFa`). Key, background and function-key colours are the English ones.

Persian callout: head = key + 25.8 pt (corner and neck profiles in `FA_TOP_D/FA_TOP_HW`, `FA_NECK_Y/FA_NECK_F`), glyph 39.6 pt, 5.95 pt higher
than the English centring. Persian accent panel: one merged outline (rounded top, key stem, concave fillet on the far side, profile tables
`FA_PROFILE_DY/U`), height 59.33, cell 38.67 × (key + 6), cell radius 7.83, glyph 22.4 pt, panel gap to the key 6 pt; the key's own letter is
pre-selected like in English. The accent lists (`Layouts.ACCENTS_FA`) were captured key by key.

Persian typeface: by default **the phone's own font** (`Typeface.DEFAULT`, so whatever the phone uses for Persian: Noto Naskh Arabic UI on the AOSP / Pixel emulator image) – the
settings page has a switch ("Persian in the phone's own font") to go back to the bundled Vazirmatn (SIL OFL), which is what the iOS comparison below was done with.
All Persian sizes and baselines were calibrated with Vazirmatn against the iOS glyph boxes (`Layouts.FA_TWEAK` holds the per-glyph scale / x / y corrections, mean |Δ| of the box
edges ≈ 0.6 pt on the letters page, < 0.35 pt on the number pages), so the phone's font is fitted to Vazirmatn's *average* ink at run time (`KeyboardView.applyFaFont`): one size
factor, the geometric mean of the width and the height ratio over the 33 letters (1.01 for Noto Naskh Arabic UI), and a baseline shift that lines the average vertical centres up
(+0.12 em). The per-glyph corrections and the hand-drawn shapes (the diamond zero, `٪`, `٬`) belong to Vazirmatn and are not used with the phone's font; ASCII punctuation on the
Persian pages stays in Inter.

Own design (not measured, because iOS shows nothing there): the Persian suggestion bar – RTL slot order (slot 0 on the right), the literal
word is shown as `«word»` instead of `“word”`, same animations (appear / disappear / type-through / swap) and timings as English; the half-space
(ZWNJ) is ignored when looking words up and restored in the suggestions; words come from a frequency list, next words from OpenSubtitles counts
(`tools/lexicon/build_fa.py`, `NOTICE`).

The type-through animation in joined-up script (`ui/SlotLabel.kt`; drawing letter by letter as for Latin breaks the shaping): a layer is a
letter with its marks, lam + alef is one layer; every layer is drawn with the whole word as shaping context, so it keeps its joining form;
only the common *start* of two words survives (the right end); surviving letters slide, a letter whose form changes (final → medial when the
word goes on) cross-fades between the two forms while sliding, new and dying letters travel with their neighbours instead of appearing at their
final place; at rest the word is one `drawTextRun`. Which font draws a word is decided by the Arabic-script ranges (`SlotLabel.isArabic`) –
a test for "above U+0600" also caught the English “ ” ’.

Comparison (Android emulator, Pixel_8 1206 × 2622, vs the iOS stills in `ref-26.5/fa/` (light + dark letters / numbers / symbols, accent panels, callout); tool `android-compare/facmp.py`): mean |Δ| of the
glyph-box edges L / T / R / B in pt – letters light 0.57 / 0.71 / 0.43 / 0.37, dark 0.59 / 0.66 / 0.47 / 0.41; numbers dark 0.32 / 0.30 / 0.27 / 0.17;
symbols light 0.23 / 0.23 / 0.20 / 0.13, dark 0.17 / 0.18 / 0.25 / 0.14. Accent panels (ا, ی, ه) within 0.4–0.7 pt, callout silhouette ≤ 0.4 pt.
`android-compare/panelglyphs.py` compares the glyph boxes inside a panel.

## Liquid Glass (the translucent material) – measured with `KBRef -bg RRGGBB | -stripes 1 | -edge 1`, `capture_glass.sh`

The solid colours above are what the keyboard composites to over a white (light) / black (dark) app background. Over anything else the
iOS 26.5 keyboard looks different, because it is glass. Captured over 11 flat backgrounds (gray ramp 0…255 and the primaries / secondaries),
over 14 pt stripes and over a black | white edge, light and dark (the shots are in `ref-26.5/glass/`, scripts in `../android-compare/glass-*`):

| layer | model (per channel, B = what is behind it, blurred) | light | dark |
|---|---|---|---|
| container (bar, row gaps, dock) | out = k·B + t | k 0.274, t 156 / 158 / 161 → α 0.725 over tint (215, 218, 222) | k 0.169, t 22.6 → α 0.831 over tint 27 |
| key caps (letter **and** function keys alike) | a glass layer of their own on the same backdrop, *not* on the container | k 0.083, t 234.6 / 235.8 / 238.2 → α 0.917 | k 0.138, t 60.6 → α 0.862 over grey 70.8 |
| blur | Gaussian, σ ≈ 8.1 pt (edge fits 8.0 – 8.25 pt, 10–90 % width 22 pt) | | |
| backdrop saturation | the blurred backdrop is saturated ×1.8 (container) / ×3.3 (keys) before the tint: pure red behind gives (255,146,150) | | |
| separators of the QuickType bar | a constant step off the container: −18 (light) / +27 (dark), same over every backdrop | | |
| lit top edge (3 rows) | over white (light) 249/243/236, over black (dark) 59/50/41; elsewhere more of the backdrop shows through the edge (refraction) | | |
| key balloon / accent panel | translucent over the keyboard (key outlines show through), blurred over the app | α 0.87 / 0.90 over white | α 0.37 / 0.36 over grey ≈ 164 / 181 |

(dboard keeps the balloon and the panel **solid** on purpose – a held key's bubble must not show through.)

Sample points (pt from the frame top): bar (40, 6), row gap (200, 101), dock (200, 267), q key (20, 56), g key (172, 110), shift (12, 168), delete (392, 168),
123 (10, 222), space (150, 222), return (385, 222).

### dboard (Settings → "Liquid Glass", on by default)

`GlassPalette` (`ui/Glass.kt`) turns every solid theme colour into a layer (colour + alpha) that composites to *exactly* that colour over the reference
background and shows what is behind it everywhere else: container α 0.725 / 0.831 over the blurred backdrop, key caps drawn with `PorterDuff.SRC` (they replace
the tint and sit on the backdrop, like on iOS) with α 0.917 / 0.862, hairlines as the least opaque white / black layer. The balloon and the accent panel stay solid.

Two sliders in the settings page (live, 0…100, **50 = the iOS look**): *Transparency* scales the container and key alphas – 0 is the solid look, 100 the most
see-through the theme allows (container α 0.35 / 0.45, keys 0.70 / 0.60) – and *Blur* scales σ (0 = no blur, 100 = twice the iOS σ). *Reset* puts both at 50.

The lit top edge and the side glow are the measured iOS ones, as translucent layers (`GlassPalette.edge`), and the keys have no outline, like on iOS.
(A Rasa-style edge – sheen, hairline rim and an angle highlight on the container and on every key – was tried and taken out again at the user's request.
Rasa's lens refraction and vibrancy read the pixels behind the glass, which an input method cannot do – only the compositor can blur for it – so they were never possible.)

The blur comes from the compositor: `GlassBackdrop` puts an empty sub-window of the keyboard window (`TYPE_APPLICATION_MEDIA`, stacked behind its parent, never touchable or
focusable) exactly over the keyboard proper and gives it `Window.setBackgroundBlurRadius` (σ_px = radius / 2, so radius = 2 · 8.6 pt · px/pt · slider / 50; 8.6 because Android's kernel
measures ~6 % narrower than the nominal σ). The transparent strip above the keyboard (room for the balloons) stays sharp. The system rounds a blur region with **one** radius for all four
corners (a per-corner list is ignored – the blur then showed as square wedges outside the container's rounded top corners), so the window gets the circular radius closest to the container's
smooth corner (28.1 pt, max. deviation 0.46 pt) and runs two radii past the bottom of the screen to hide its lower corners. Where blur is not available (Android < 12, blur switched off by
battery saver or the vendor) the container is a flatter tint (α 0.96 / 0.97, keys 0.96 / 0.94) and the blur slider is disabled.

Verified on the Pixel_8 emulator (1206 × 2622, API 34) against the shots in `ref-26.5/glass/`, gray ramp 0 / 64 / 128 / 192 / 255:

| | light | dark |
|---|---|---|
| container, largest difference | 2 levels (0 over white) | 1 level |
| key caps, largest difference | 5 levels (iOS keys are slightly blue over mid-greys; 0 over white) | 1 level |
| blur σ | 8.0 pt (iOS 8.0 – 8.25) | 8.0 pt |
| lit top edge over the reference backdrop | 249/242/236 (iOS 249/243/236) | 59/50/41 (exact) |
| top corners | blur follows the rounded corners (no wedge outside the container) | same |

Not reproduced: the saturation boost of the backdrop (red behind the glass comes out (226,157,162) instead of (255,146,150)) and the edge refraction (Rasa's lens), the dock /
language-label tints over coloured backdrops. 

Test pages: `adb shell am start -n com.therafsh.dboard/.MainActivity --es pattern flat:RRGGBB|stripes|edge [--es kind email|number|…]` shows the pattern edge to edge
with the keyboard on top (start with `am force-stop` + `ime set` first: a stopped app resets the keyboard choice).

## Persian suggestions and spell checking (dboard's own – iOS has no reference for these)

Two complaints led here: every Persian word got a red underline, and the suggestions were not smart.

**Red underlines** are drawn by the phone's *selected spell checker*, not by the keyboard. The stock one (Gboard's on the AVD) has no Persian
dictionary there and answers "typo" for every Persian word (`--es spelltest fa` prints what a checker says). dboard therefore ships its own
`SpellCheckerService` (`DboardSpellChecker`, engine/Spell.kt): it picks Persian or English from the *script of the word* (so a Persian word in a
field the system thinks is English is still checked as Persian) and marks a word only when it is not listed, is no listed word with endings
(see below) and is one slip away from a common word (two for words of 8+ letters). Unknown names and formal words stay unmarked. It has to be chosen
once by the user: Settings → Languages & input → Spell checker (the app's settings page has a "Spelling" card with the state and a button that
opens that screen). Android shows a standard warning for any third-party checker; dboard has no internet permission. Also, the keyboard tells the
system which language it is typing (`announceLanguage`), which makes checkers that follow the keyboard language check Persian as Persian.

**Suggestions** (engine/Lexicon.kt, Ngram.kt, Suggestions.kt; data built by tools/lexicon/build_fa.py):
* *n-gram table* `ngrams_fa.bin` (3.2 MB): which words follow one word (kept followers: 60 / 40 / 20 / 12 by how common the word is) or two words (contexts seen ≥ 10 times, 8 followers),
  with a "sentence starts here" context. Completions, corrections and the next-word row rank by `ln(1 + Σ λ·P(w|context) / (λ₁·P(w)))` added to the word's own frequency; the
  weights (0.5 / 0.35 / 0.15) are `Tune.l3 / l2`.
* *word endings* (`derivedEvidence`): a word that is not listed but is a listed word + endings (ها، های، ی، ه، م، ت، ش، مان/مون، تر، ام …, up to three) or a verb whose
  sibling with another person ending is listed counts as known – with an evidence score (stem frequency + ln of how often the ending follows a word, measured on the list)
  that is compared with the evidence for "a slip of a common word"; the better explanation wins. Without this, 63 % of unknown but correct words were "corrected" into other words.
* *autocorrect* (Persian): only one slip (two for words of 8+ letters, `Tune.reach1/2`) is corrected on its own; costs per slip are keyboard-aware: beside 0.6, above / below 0.6,
  diagonal 0.75 (the Persian keys are not staggered), any other letter 1.2 (so are the sound-alike ones, ز ذ ض ظ / س ص ث / ت ط / ق غ / ح ه / ا آ – a lower `Tune.homo` changed nothing
  on the benchmark, which has few such slips; they do count as "the same first letter" in the candidate filter), a letter left out 0.85, two swapped 0.6; a candidate scores its frequency − 4 per unit of cost + 0.5 for the same first letter.
* *names* (`names_fa.txt`, original list: cities, countries, given names, brands) are valid words, never autocorrect targets.
* *personal*: every pair of words you type is counted on the phone (`user_bigrams_fa`, ≤ 3000 pairs, nothing leaves the phone); a pair seen twice becomes the first
  next-word suggestion, and pairs you used boost the completions.

Benchmark (`tools/lexicon/bench`: `mkbench.py` builds 12,000 cases from the last 20,000 sentences of the corpus, which the n-gram counts never see; `run.sh` runs them
in the app on the emulator through `--es bench fa`, `score.py` scores them; `sweep.sh "dw=4,fb=0.5"` runs a tuning string; `valid.sh` checks 75 hand-picked correct words):

| | before | now |
|---|---|---|
| next word is among the 3 shown | 19.9 % | 21.3 % (first: 11.1 → 12.9 %) |
| the 1st completion is the word being typed | 14.0 % | 21.5 % (among the 2 completions: 21.9 → 30.5 %) |
| typo → autocorrected to the right word | 66.3 % | 68.3 % |
| typo → autocorrected to a *wrong* word | 29.0 % | 11.3 % |
| a correct word the list lacks gets replaced | 63.3 % | 11.6 % (of which many are real typos in the subtitles) |
| hand-picked correct names / formal words replaced | – | 0 of 75 |

The synthetic typos (neighbour key 55 %, letter left out 14 %, extra letter 19 %, swap 9 %, sound-alike 3 %) are the benchmark's own assumption, so the typo rows are indicative only.
Limits: the text behind the lists is film subtitles (colloquial Persian, many foreign names); formal and technical vocabulary is thin (more text, e.g. Persian Wikipedia, would help and needs
a download); words typed only once are not learnt as words (twice); not tried on a physical phone.

## Emoji keyboard – measured on the same simulator (`ui/EmojiPanel.kt`, `emoji/EmojiData.kt`)

The emoji and emoji-search keyboards are **53 pt taller** than the letters frame (top 486 instead of 539, height 388). All values in pt from that top.

| item | value |
|---|---|
| search field | x 9.33 … 392.67, y 10 … 49.7, radius 12, text at x 52.7 |
| section header | baseline 72.7, 13 pt semibold, (165,166,169); the current one stays pinned at the left |
| grid | 5 rows at y 99 + 38.5·r, column pitch 46, first centre x 26, 60 pt from a section's last column to the next section's first; horizontal scroll with momentum |
| category bar | `ABC` (x 27.7) · 9 icons (frequently used + 8 categories), pitch 33.25, centre y 293, circle behind the current one · delete |
| skin-tone panel | long press; one person: 287 × 57, cells 44; two people / 🤝: 254 × 200, a row of tones for each and a preview. The choice is remembered per emoji |
| search | field on top, one row of results (y 76.7, first x 28.3, pitch 53), then the letter keys in lower case: no emoji key, wide `123`, blue ✓ (back to letters) |
| colours | field / icons / circle are translucent layers that composite to the iOS solids; dark over black: background 23, field 48, icon 87/88, selected circle 37 |

Behaviour: the panel reopens at the category it was left on (iOS does too); `ABC` returns to the letters; typing in search goes to the search field, not the app.
Dock mic, dark theme: filled only when it is the only dock icon; next to the globe it is an outline (the same on the letters keyboard).

Data: `tools/emoji/build_emoji.py` builds `assets/emoji.txt` (1873 emoji) from `ios-26.5-order.json` (`KBRef -emojidump 1`), Unicode `emoji-test-15.0.txt`,
`names_extra.py` and `fa-keywords.txt` (`NOTICE`). Emoji the phone's font cannot draw are left out (`Paint.hasGlyph`).

Own design / different from iOS: the artwork is the phone's emoji font; the two-person panel shows person / hand emoji where iOS has half-grey art; search
ranking is dboard's (exact word before prefix, popular emoji first, English and Persian words, flags by country name in both); no stickers / Genmoji.
Landscape is not measured: 3 rows (pitch 44) so the keyboard is no taller than the letters, and a skin-tone panel without room above moves down over the grid.

## Voice typing (Persian, English) – dboard's own; the iOS dictation look was not measured

The engine and the Persian model are the Rasa app's: Vosk (`vosk-android` 0.3.75, JNA) with `vosk-model-small-fa-0.42` (53 MB zipped); English is
`vosk-model-small-en-us-0.15` (41 MB zipped, sha256 `30f26242…2498`). Both are in `assets/stt/` and run on the phone; the app has no internet
permission. `stt/SpeechModel.kt` unpacks and loads the model of the language being dictated (~0.3–3 s on the emulator), keeps only one in memory
(the keyboard: ~290 MB PSS with Persian, ~240 MB with English) and frees it a minute after the keyboard is hidden; `stt/Dictation.kt` is Rasa's
`LiveDictation` (16 kHz mono, partials and finished phrases, the words said while the model loads are kept).

* The mic in the Persian and English keyboards starts it. In password fields it goes to the phone's voice input, as before (Google's refuses them).
* English: capitals as the field asks (sentence start, words or all), "i" → "I", curly apostrophes with Smart Punctuation. Persian: ي ك → ی ک.
  Neither model writes punctuation.
* The keys stay. The bar says what is happening (with a level meter), the dock mic turns into a white-on-blue disc with a ring that follows the voice.
* Words appear in the field as composing text and are committed phrase by phrase; a space is added before / after where needed.
* It ends on the mic or the bar (the last words are finished), after 30 s without a new word, or at once on any other action (a key, delete, emoji,
  the globe, the field being cleared, hiding the keyboard, moving the cursor while words are underlined); what is written stays. Between phrases a
  cursor move keeps it on: the next words go where the cursor is.
* A keyboard cannot ask for permissions: `MicPermissionActivity` asks for the microphone, and dictation starts when the keyboard is back.
* The level meter is redrawn only while the voice changes (≤ 30 fps): continuous redraws re-blur the glass and starved the model load on the emulator.

Testing: debug builds read `files/dictation_test.wav` (16 kHz mono) instead of the microphone, e.g. the model zip's `test/test.wav` converted with
`afconvert -f WAVE -d LEI16@16000 -c 1`, pushed with `run-as`. It gives «من عرضه این کار رو ندارم». English: macOS
`say -v Samantha -o a.aiff "hello, how are you today [[slnc 2000]] i think i'm ready to go"`, converted the same way.

## Status

Done: 26.5 colours / container / callout / accent panel / dock / pad frame / phone-pad glyphs / number-page labels; emoji keyboard with search and skin tones; Persian and English voice typing; compared on the
Android emulator (AVD Pixel_8, 1206 × 2622) – mean per-pixel difference 1.2–1.6 (pads), 2.3–2.9 (letters / numbers; remainder is glyph shape Inter vs SF).
Persian layout, language switching (globe key, system subtype sync), Persian suggestions and their animations – see above.

Open:
0. Saturation boost / refraction of the glass (see above) and the blur behind the part of a balloon that sticks out above the keyboard.
1. Dark-theme callout / accent panel on the English numbers and symbols pages, caps-lock visuals, landscape, delete / trackpad behaviour retest.
2. The pad key `+*#` long-press behaviour on iOS was not captured.
3. The `#+=` label is ~1.5 pt taller than on iOS (Inter vs SF); `٪` / Persian bar glyph size have no pixel reference.
4. Never run more than one iOS simulator (iPhone 17 / iOS 26.5, UDID in `tools/ios-reference/build.sh` usage); shut it down when done.
