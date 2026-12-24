# iOS keyboard reference measurements (iPhone 17, 402×874 pt @3x)

> Measured on the iOS **27.0** simulator. The user later asked to use ONLY one simulator: iPhone 17 / **iOS 26.5**
> (UDID A09A069D-DAA5-4B22-A3F9-AE78A6500653). Re-verify the numbers below against 26.5 once; never boot several devices.

All numbers below were measured from simulator screenshots / video (`tools/ios-reference/analysis/*`).
Points (pt) are iOS points; 1 pt = 3 px in the PNGs. Keyboard frame = (0, 546, 402, 328) pt.
The Android port stores geometry in pt and scales by `screenWidthDp / 402`.

## Colours (light / dark)
| item | light | dark |
|---|---|---|
| keyboard background | #E2E3E8 (226,227,232) | (32,32,32) |
| key fill (letters, numbers) | #FFFFFF | (67,67,67) |
| key glyph | black | white |
| key pressed fill | ≈ (221,222,224) | n/a yet |
| suggestion text | (74,74,76) | (162,162,162) |
| suggestion pressed text | ≈ (38,38,40) | |
| suggestion pressed pill | ≈ (235,237,241) | |
| separators (3 px wide) | (211,212,217) | (49,49,51) |
| blue return key | system blue ≈ (0,122,255), white glyph | same |
Keys have NO shadow. Keyboard has a 1px-ish top hairline (≈(220,221,223)) + ~1.3pt top highlight (242→228).

## Container
- top corners radius ≈ 24 pt; bottom corners follow the device display radius (≈ 60 pt on iPhone 17)
- QuickType bar: 0..44 pt tall. Dividers at x = 133.5 and 267.5 pt, ≈ 23 pt tall, centred vertically (y≈11..34).
- candidate slot centres x = 67, 201, 335 pt; text cap-height 12 pt; baseline 31 pt below keyboard top.
- pressed candidate: stadium pill, x 134..267.7 (full slot width) × y 6..44 pt (h 38, r 19).

## Letter page
- key w 33.5, gap 6 (pitch 39.5), side margin 6.5; row2 left margin 26.25; row3 Z..M block left 65.75
- shift x 6.5..52 (w 45.5), delete x 350..395.5 (w 45.5); row 4: 123 w 92.75, space w 191.5 (x 105.25..296.75), return w 92.75
- key height 43; row tops (rel. keyboard top): 52, 106, 160, 214
- key corner radius 8 pt, continuous corners (Figma smoothing 0.6, fitted r=7.83)
- letter cap height 15.33 pt, baseline 28 pt below key top, Regular weight (~22pt SF)
- shift glyph 20×17.3 (y 13.3..30.7); delete glyph 20.4×17.1; return glyph 19.7×17; "123" digit h 13.33 baseline 27.33
- emoji icon ≈27×27 centred (42.5, 287.8) rel. kb top; mic ≈18.7×28, centre x 359.3, y 273..301
- Shift: off = outline arrow, on = filled arrow. Initial state at sentence start = on.
- emoji key hidden on 123 page; mic stays.

## Layout variants
123 page: `1234567890` / `-/:;()$&@"` / `#+=` + `.,?!'` (wide) + delete / ABC space return.
Email: 123, space(short), @, ., return. URL: 123, ., /, .com, return. Twitter: 123, space, @, #. WebSearch: 123, space, ., blue go.
Number/phone/decimal pads: 3×4 white keys, no QuickType bar, letter sublabels.

## Key press / long-press
- key down: white callout (≈57.5 × 66.7 pt, 2.7 pt above key top, centred) appears in ~1 frame, soft shadow; key fills grey
- hold ≈0.53 s → accent panel above the row; first item highlighted; slide to select (blue + white glyph)
- commit on release

## Suggestion bar (QuickType) content rules
- empty field at sentence start: `I` · `The` · `I’m` (typographic apostrophe)
- typing a word: left = literal in curly quotes `“wo”`, centre/right = completions (`world`, `worst`)
- after space: next-word predictions (`first · only · most` after “The ”)
- IMPORTANT sim quirk: HID typing (`control text`) disables completions; use touch taps for real behaviour.
  If completions vanish: `xcrun simctl spawn $U launchctl stop com.apple.TextInput.kbd` then relaunch the app.

## Suggestion animation model (measured at ~60 Hz; t=0 = first changed frame)
Glyphs are individual layers (per-glyph alpha).
1. APPEAR (slot empty → text): per glyph left→right, delay ≈ 0/35/100 ms for `“` / letter / `”`
   (≈45 ms per glyph for plain words), each glyph fades in ≈ 200 ms, ease-out (quad).
   Completions (slot 2/3) arrive ≈ 215 ms after the literal slot on the first letter of a word.
2. DISAPPEAR (text → empty): per glyph right→left, delay ≈ 8 + k·Δ ms (k=0 last glyph),
   Δ = min(30, 90/n) ms, each glyph fades out in ≈ 90 ms, ease-out (quad).
   (“The”: half-points 36/65/96 ms; “hello” literal: total ≈170 ms.)
3. EDIT (word typed char by char): glyphs with same index & char persist; new glyph fades in ≈ 130–150 ms
   ease-out; the whole label re-centres: existing glyphs slide ≈ 290 ms, ease-out quad, delay ≈ 15 ms.
   Removed glyphs vanish almost immediately (<60 ms). Differing glyphs cross-fade in place,
   fade-in left→right stagger ≈ 45–50 ms/glyph.
4. SET SWAP (space / suggestion tap / punctuation → whole candidate set replaced): new labels appear
   almost instantly (≤ 40 ms fade), old labels (snapshot) fade out over ≈ 150 ms
   (alpha: 89% @15 ms, 74% @35, 56% @49, 40% @65, 24% @82, 13% @99, 6% @115, 2% @132).
   Tapped candidate disappears within 1 frame, new set fades in 25% @15 ms, 100% @30 ms.
5. Keyboard show: slides up ≈ 0.25 s (curve not extracted).

## Scratch locations (session scratchpad, may be wiped)
`scratchpad/ref/*.png` stills, `type4/5/6.mp4` + `.pts` videos, `bar4/5/6` frame crops.
