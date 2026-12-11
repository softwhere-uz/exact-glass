# exact-glass

Frosted and liquid glass for [Expo Exact](https://github.com/expo/exact),
including where Exact's own `backdrop-filter` cannot reach. Above all that is
the modal bottom sheet on Android. Exact draws it in the page's own surface, as
a layer of its own, and a `backdrop-filter` there blurs only what that layer
drew. A translucent sheet therefore shows the map or list beneath it sharp.
`GlassSheet` gives the sheet a ground that blurs what was beneath it, on every
Android version Exact runs on, with a Liquid Glass edge on Android 13 and later.

[![npm](https://img.shields.io/npm/v/exact-glass.svg)](https://www.npmjs.com/package/exact-glass)
[![license: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](./LICENSE)

Two components, one per job:

- **`Glass`**: a frosted surface over live content (a pill, a bar, a card).
- **`GlassSheet`**: a modal sheet's frosted ground.

| Android 15: `GlassSheet` | Android: the sheet's edge, 3× | Android: the lens (`refraction=36`), 3× | iOS 27: `Glass` card and tab bar, UIKit sheet |
|---|---|---|---|
| ![Android sheet](docs/android-sheet.png) | ![Android sheet edge](docs/android-sheet-edge.png) | ![Android lens edge](docs/android-lens-edge.png) | ![iOS](docs/ios-sheet.png) |

| Android: `Glass` card (rose tint, blur 40) | iOS: `Glass` card, live | Web: `GlassSheet` | Linux: `GlassSheet` |
|---|---|---|---|
| ![Android card](docs/android-card.png) | ![iOS card](docs/ios-card.png) | ![Web sheet](docs/web-sheet.png) | ![Linux sheet](docs/linux-sheet.png) |

The screenshots are of the example app in `example/` (below).

## What each host draws

| Host | `Glass` | `GlassSheet` |
|---|---|---|
| Android 13+ | Exact's `backdrop-filter` (live blur, RenderEffect) and the tint | The screen beneath, blurred, through an AGSL lens at the edge, with the light the edge catches, the dim, the tint and the rim |
| Android 12 | Exact's `backdrop-filter` (live blur) and the tint | The same without the lens: flat frosted glass |
| Android 10–11 | The tint (Exact draws no backdrop blur before 12) | Flat frosted glass: the blur is the package's own, on the CPU, so it works here too |
| iOS 15+ | `glass-view`: UIKit's material, live; Liquid Glass (`UIGlassEffect`) with `material="glass"` on iOS 26 | Nothing: UIKit's sheet has its own material (Liquid Glass on iOS 26). Set the route's background to `"unset"`. |
| Web | `glass-view`: CSS `backdrop-filter: blur() saturate()`, live; the solid `fallback` where the browser has none | `glass-view` filling the sheet: the browser blurs the page beneath live |
| Linux, Windows | Exact's `backdrop-filter`: the painted host blurs the page beneath in-app (`host/painted`, Ink and the CPU painter) | Exact's `backdrop-filter` under the tint, filling the route (a desktop `modal` route is a page over the page, not a sheet) |
| macOS | Exact's `backdrop-filter` (it samples the parent's subtree: keep the glass a sibling of what it covers) | The solid `fallback` |

## What was checked, and where

On 2026-12-05, with the example app (`example/`) on Exact `main` at `94c10cb93`:

| Host | How | Result |
|---|---|---|
| Android 15 (API 35, x86_64 emulator, host GPU) | Release APK; light and dark; the sheet opened and closed seven times; dragged to its large detent; close-ups at 2–3× | `GlassSheet` blurs the page beneath (not a tint); the copy was taken every time (no `PixelCopy` failure in the log); the backdrop stays put as the sheet moves; the AGSL edge light is visible and the lens visibly bends stripes and letters at the edge (`refraction=36` in the example's Lens sheet; at the default 14 dp over a 24 dp blur it is subtle). `Glass`: Exact's live blur. |
| iOS 27.2 (iPhone 12 Pro, USB) | Development build signed on Linux; light and dark | `Glass` is UIKit's material, live (blurred letters and colours move under it); the sheet is UIKit's own Liquid Glass sheet. |
| Web (headless Chromium) | `bun exact.mjs test web` (3 tests) and screenshots, light and dark | `Glass` and `GlassSheet` blur live. |
| Linux (painted host, headless) | `bun exact.mjs test linux` (3 tests) and screenshots, light and dark | `Glass` and `GlassSheet` blur live. |
| Android 10–12 | Not run | The CPU blur path is the same code as on 15; the lens is skipped below 13. |
| Windows, macOS | Not run (no build host here) | Same Contract as Linux (Windows) or a solid sheet ground (macOS). |

Window-level glass (the desktop showing through the window: Windows 11's Mica
or Acrylic, KDE's blur-behind) is not offered. It needs the window's own handle
and a page drawn with a clear background, and Exact gives a package neither: a
Windows or Linux package reaches the window only through
`exact_painted::desktop::Services` (hotkeys, attention, login items). See
"Desktop window glass" below.

## Install

```sh
bun add exact-glass
```

The package needs no configuration, permission or Maven library. Native
builds (`bun exact.mjs android`, `ios`) compile its Kotlin and Swift with the
app.

## Use

```
use Glass, GlassSheet from "exact-glass/glass"
```

### `Glass`

Put it in the box it frosts, give that box a clear ground, and it fills the box
under the box's content (`position="absolute" inset=0 z-index=-1`). Give the
box a `z-index` of its own (any, `0` is enough): without one the glass's
`z-index=-1` sinks below the page the box floats over, and on the web nothing
of it shows.

```
row position="relative" z-index=1 border-radius=20 overflow="hidden" padding="8px 14px"
  Glass(blur=24, tint="rgba(250,250,252,0.62)", fallback="#F4F4F6", dim=0, radius=20, corners="all",
    rim="rgba(255,255,255,0.5)", testId="pill-glass")
  text "Search chargers"
```

Props, all required: `blur` (the Gaussian's σ in points, as CSS `blur()`; 0 for
none), `tint`, `fallback` (drawn where there is no blur), `dim` (black under the
tint, 0–1), `radius`, `corners` (`all`, `top`, `bottom`), `rim` (a 1-point
border's colour, `""` for none), `testId`.

### `GlassSheet`

Put it in a modal route's box and clear the route's ground: `"unset"` on iOS
(UIKit's sheet then shows its own material) and `"transparent"` everywhere else
(GlassSheet is the ground there):

```
column navigationKey=`${e.id}` navigationPresentation="modal" navigationDetent="medium large"
  position="absolute" inset=0 display="flex" flex-direction="column"
  background-color=(page.platform == "ios" ? "unset" : "transparent")
  GlassSheet(tint=(dark ? "#1E2229C7" : "#ECEEF2B3"), fallback=(dark ? "#1E2229" : "#ECEEF2"),
    rim=(dark ? "#FFFFFF2E" : "#FFFFFFE6"), testId="sheet-glass")
  header …
  list … background-color=(page.platform == "ios" ? "unset" : "transparent")
```

`"unset"` is a clear ground on the web and Linux too, so a route written
`(page.platform == "android" ? "transparent" : "unset")` shows its text over the
page there unless GlassSheet draws under it (it does from this release).

On Android it is measured to Exact's Material sheet. The route is laid out 48 dp below the
sheet's top (the drag handle's zone) and the sheet's top corners are rounded at
28 dp, so the glass reaches 48 dp up over the handle's zone and rounds with the
sheet. It runs 120 dp past the route's bottom, under the gesture bar, to the
sheet's foot. `dim` is 0.32, Material's scrim.

### `glass-view`

The package view itself, for full control (Android, iOS and the web). Guard it
by platform where you write it, and place it yourself (`position="absolute"
inset=0`, or the box you want): the glass fills the view.

| Prop | Default | Meaning |
|---|---|---|
| `blurRadius` | 24 | The blur's σ in points. On iOS, 24 or more is the material as UIKit draws it; less weakens it. |
| `saturation` | 1.8 | CSS `saturate()` of what is beneath (Android, web; iOS's materials have their own). |
| `tint` | white at 55 % | Over the blur. Hex (`#rgb`, `#rgba`, `#rrggbb`, `#rrggbbaa`), `rgb()`/`rgba()`, `transparent`. |
| `fallback` | the tint at 95 % alpha | Drawn instead of the blur where there is none: before the first copy, if the copy failed, or on an Exact whose placement the package cannot read (Android); a browser without `backdrop-filter`. |
| `dim` | 0 | Black over the blur and under the tint, 0 to 1. |
| `cornerRadius` | 0 | In points. |
| `corners` | `all` | `all`, `top` or `bottom`. |
| `rim` | none | A border's colour. |
| `rimWidth` | 1 | In points. |
| `refraction` | 0 | Android 13+: how far in from the edge, in dp, the glass bends what is beneath. |
| `highlight` | 0 | Android 13+ and the web: the light the edge catches, 0 to 1. |
| `material` | `regular` | iOS: `ultraThin`, `thin`, `regular`, `thick`, `chrome`, `glass`, `glass-clear`. |
| `snapshotKey` | `""` | Android: a new value copies the screen beneath again. |
| `magnify` | 1 | Android 13+: how much larger the copy shows, about the glass's centre (a lifted lens). |
| `clear` | 0 | Android: 1 draws only the refraction band and its light, and leaves the middle clear, so live content beneath shows through (a lens over content that changes). |

On Android the view is the copy-of-the-screen glass described below: use it for
modal surfaces, not over content that moves. It takes no touches (they go to
what is above and around it) and is hidden from screen readers.

### `GlassLens`

A lens of clear glass over live content, such as a tab bar's selection lifted under a
finger (iOS 26's): on Android a `glass-view` with `clear=1`, whose middle shows the page
beneath as it changes while its rim bends a magnified copy of what was beneath when it
appeared and catches the light. Mount it when the lens lifts and move it with a
transform (the view reads where Exact drew it each frame). Off Android it draws the rim.

```contract
if held
  GlassLens(radius=27, refraction=10, highlight=0.9, magnify=1.15, rim="rgba(255,255,255,0.7)", testId="lens")
```

### `LiveGlass`

A pane of clear glass over live content, as iOS 26's Liquid Glass tab bar is (a
floating bar, a pill, a held selection). On Android (`glass-view` with `clear=1`,
`outside=1`, `live`): what is beneath shows through sharp and live under a light
`tint`, the rim (`refraction` dp) bends what lies just outside the glass into its
edge, compressed and mirrored, and a thin line of light (`highlight`) runs along
it. The rim reads a copy of the rows around the glass, kept fresh while `live`
(after a window frame that drew; over a SurfaceView, a native map, which the copy
reads too, only where the map shows through the window, at most 30 times a second
while it moves and 2 to 4 times a second while it is still; never while the app is
in the background) and never read inside the glass, so the
glass's own content never shows in its rim. A copy that changed nothing is
dropped. Pause `live` while the glass grows or moves past its box. Before
Android 13 it is the tint alone; elsewhere a box of the tint with `rim`.

```contract
row position="relative" border-radius=31
  LiveGlass(tint="rgba(255,255,255,0.45)", fallback="#F4F4F6", radius=31, refraction=12, highlight=0.85, rim="", live=true, testId="bar-glass")
  … the bar's content …
```

Cost: each copy is a GPU read-back (`PixelCopy`) of a band of rows at half size,
plus one of the SurfaceView beneath, served on the app's RenderThread ahead of its
next frame. 0.3.1 takes them only when something they hold can have changed (see
CHANGELOG): on an Android 15 emulator over VoltAI's map, none while the page
stands still, where 0.3.0 took 18 a second. 0.4.2 parks glass over a native map
that was left alone (no touch, no move, no new props for 5 s, or ~4.5 s of
unchanged copies): VoltAI's idle map went from 98 copies in 30 s (two MapGlass on
the pan clock, 222 ms of RenderThread) to none; a pan takes copies again from its
first touch until ~5 s after it settles.

## Why a copy, on Android

What does not work, and why:

- **Exact's `backdrop-filter` on the sheet.** The Android reader replays a
  backdrop from the start of the stream it is in (`Player.backdrop`). The sheet
  is a layer, so its stream starts at the sheet: it blurs the sheet's own
  drawing, not the page.
- **Android's window blurs** (`FLAG_BLUR_BEHIND` with `blurBehindRadius`,
  `Window.setBackgroundBlurRadius`, Android 12+). They blur what is behind a
  *window*. Exact's sheet is not a window: it is drawn in the activity's own
  surface (Exact's Android README, "Sheets and route motion"). They also depend
  on `WindowManager.isCrossWindowBlurEnabled`, which a device or battery saver
  can turn off. Nothing here uses them.
- **A live capture of the page inside the sheet** (BlurView's approach: draw the
  root view into a bitmap or a RenderNode). The page's display list holds the
  sheet, and so this view: drawing it here draws the view into itself. A
  software canvas also drops Exact's RenderNodes and any TextureView, so a map
  would come out blank.

What a modal sheet covers stands still while it is up (the page under it is
inert), so one copy taken as the sheet arrives is what is beneath it. The view
asks `PixelCopy` for the window as the view is attached, which is before Exact
draws the first frame that holds the sheet. The copy holds what HWUI composited:
Exact's canvas and a TextureView map (exact-yandex-mapkit's `texture`), but not
a SurfaceView, which composites below the window. The copy is taken at up to a
twelfth of the window's size, saturated and blurred once on the CPU (three box
passes each way, a Gaussian's approximation), then drawn scaled up with
bilinear filtering. Nothing is blurred again while the sheet moves.

Exact places a module view's drawing itself, so the View's own position is not
where it shows. The package reads Exact's placement from
`dev.exact.canvas.Natives.transform(View, Matrix)`, the one Exact maps touches
with, on each window frame. It is `internal` to Exact's canvas module, so it is
found by name (`transform$<module>`, kept by the canvas's ProGuard rules). If a
future Exact renames it, the view draws its `fallback` colour, never a
misplaced backdrop.

### Liquid Glass on Android 13+

`Liquid.kt` draws the copy through one AGSL `RuntimeShader`. Within `refraction`
dp of the rounded edge (by the shape's signed distance), each pixel samples the
backdrop pulled in along the edge's normal, more the nearer the edge, as a thick
pane bends what lies under its rim. Deeper in, the glass is flat. The edge then
catches light: brightest where it faces the top left, fainter opposite. The
code is written here from the geometry; no shader code was borrowed. If the
device's AGSL refuses the shader, the view logs it once and draws flat glass.

## Desktop window glass

Windows 11 can put Mica or Acrylic behind a window
(`DwmSetWindowAttribute(DWMWA_SYSTEMBACKDROP_TYPE, DWMSBT_MAINWINDOW | DWMSBT_TRANSIENTWINDOW)`);
KDE blurs behind a window that asks (`org_kde_kwin_blur` or
`ext-background-effect-v1` on Wayland, `_KDE_NET_WM_BLUR_BEHIND_REGION` on
X11). Either needs two things only Exact's host has: the window's handle, and a
page drawn with a clear background where the glass should show. Exact's
Windows host sets DWM attributes of its own (cloaking, corner preference) but
no system backdrop, and its package seam gives no window handle. This belongs
in Exact as an app-level option (a window material, as macOS's
`NSVisualEffectView`), not in a package.

## Limits

- **Android: the copy is still.** What changes beneath an open sheet (a live
  status, a tile that loads late) is not seen until `snapshotKey` changes.
- **Android: a slow first frame.** `PixelCopy` gives up after about a second
  when the render thread is busy (seen on a software-rendered emulator). The
  view then draws `fallback`, solid, and says so in the log. It does not copy
  again, because by then the copy would hold the sheet.
- **Android: the scrim.** The copy is taken before Exact draws the sheet's scrim:
  `dim` stands in for it.
- **Android: a route pushed inside a sheet** is drawn in the same sheet; a
  glass-view in it would copy the sheet beneath. Keep glass to the sheet's own
  route.
- **Android: a SurfaceView** beneath (a map without `texture`, a video) is not in
  the copy: it shows as the window's background there.
- **Android: placement lags a frame.** The view learns that the sheet moved when
  the window next draws, so the backdrop is drawn one frame behind a fast drag.
- **Android: Exact-internal placement.** The view finds where Exact drew it
  through `Natives.transform`, an `internal` of Exact's canvas module, by
  name. Checked against Exact `94c10cb93`; a later Exact that renames it gets
  the solid `fallback`, never a misplaced backdrop.
- **Android: `Glass` is Exact's blur.** Its strength is Exact's; on the
  Android 15 emulator a 24-point blur left fine stripes faintly visible where
  the web smooths them out. The package does not change it.
- **Android: never put `Glass` inside a transformed box.** Exact's Android
  reader draws a box with a `scale`, `translate` or `rotate` (or a transition
  on one) as a layer of its own, and a `backdrop-filter` blurs only what its
  own layer drew beneath it: inside a transformed box that is nothing, so
  `Glass` shows its tint over the page unblurred. Keep the glass box and its
  ancestors untransformed and animate a sibling layer instead (VoltAI's tab bar
  swells a sibling highlight, not the capsule). Seen on Exact `96a0dbf06`.
- **Web: no lens.** CSS cannot bend a backdrop; `highlight` is drawn as inset
  shadows.
- **iOS: `saturation`, `dim` and Liquid Glass.** UIKit's materials fix their own
  saturation; Liquid Glass takes `tint` as its `tintColor`, with no layer over it.

## Tests

```sh
bun test/web.test.mjs   # the web view on a fake DOM; the manifests, halves and components agree
sh test/kotlin.sh       # the Android half's props, colours and blur on a plain JVM
```

`test/kotlin.sh` compiles with the Kotlin compiler an Exact Android build has
already put in Gradle's cache. The drawing itself is checked on devices
(test/checklist.md).

## Example

`example/` is an Exact app over a busy, colourful page: a `Glass` card with
switches for its radius, tint and blur, a floating `Glass` tab bar, a
`GlassSheet` (the bar's middle button) and, on Android, a Lens sheet that
draws `glass-view` with almost no blur and a wide lens (the search button). To
run it:

```sh
cd example
bun tools/pack-package.mjs   # packs the package into vendor/ and installs it
bun exact.mjs web            # or: test web, linux, android, ios --device
```

## Compatibility

| exact-glass | Exact |
|---|---|
| 0.1.x | `main` at `94c10cb93` (December 2026) |

Exact has no releases or tags. A later `main` will probably work; the Android
placement lookup is the part most likely to need a release when Exact changes.

## Licence

MIT, © softwhere.uz.
