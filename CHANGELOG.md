# Changelog

All notable changes to this package are recorded here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the package uses
[Semantic Versioning](https://semver.org/).

## [0.4.2] - 2026-12-12

### Fixed

- Android: live glass over a native map kept copying it while it stood still: frosted map glass (`MapGlass`,
  `MapSheet`) once a second and clear glass over it (`LiveGlass`) twice a second, each a `PixelCopy` on the
  RenderThread (VoltAI's idle map: ~100 copies in 30 s, 7-10 ms of RenderThread a
  second). Glass over a SurfaceView now parks once its copies have come back unchanged for ~4.5 s
  (`LivePlan.SURFACE_PARK`, `LivePlan.MAP_PARK`) and takes no copies until something can have moved the map: a finger
  going down or moving in the window (the window's callback is wrapped once and passes every call on), the glass
  moving or new props (a window frame that drew takes one copy). Glass that nothing woke for 5 s (`LivePlan.LIVE_PARK_MS`) parks too,
  even over a map that never quite settles (VoltAI's idle map kept its two MapGlass in the pan clock, a copy each
  0.6 s, as its pixels never matched twice). A map left alone costs no copies however long it shows.
  Measured on an Android 15 emulator over VoltAI's idle map (30 s Perfetto): 98 `copySurfaceInto` and 231 ms of
  RenderThread before, none after; a three-swipe pan took 46 copies over 7 s, then none.

## [0.4.1] - 2026-12-11

- `MapSheet` `inset` opens out like iOS 26's sheet: raised from its medium detent toward the large one, the
  floating card's side and foot margins follow the sheet's top to the screen's edges (no jump at the detent), and
  the new `tintOpen` is mixed in on the way (iOS's large detent is denser than its clear medium card).

### Added

- `glass-view` `card`, `cardFoot`, `tintOpen` (Android): the glass drawn as a card `card` dp in from the view's sides
  and `cardFoot` + `card` dp above its foot while its sheet rests low, opening out to the whole view as the sheet's top
  nears the status bar (Card.open: from 42 % of the screen below the status bar up), the tint mixed toward `tintOpen`.

### Fixed

- Android: a glass placed but not drawn (in a closed dialog), or drawing its fallback, asked for a new frame on every
  frame, so the window never went idle (seen as taps a test drive made right after it not landing). A frame is now
  asked for only when the glass moves.

## [0.4.0] - 2026-12-11

- `MapSheet`: a modal sheet's glass over a native map. On Android it frosts the map's SurfaceView beneath the sheet
  live, like MapGlass, though the sheet sits in its own window (`surface` glass now works in screen coordinates);
  GlassSheet, which copies the window, saw only the map's hole there and drew its fallback. `inset` (dp) makes it
  iOS 26's floating medium-detent sheet: a card in from the sides and foot, every corner round.

### Added

- `glass-view` `surface` (with `live`): frosted glass over a native map on Android. Only the map's SurfaceView
  beneath the glass is copied, already downscaled for the blur, so the copy holds none of the window's drawing (no
  ghost of the glass's own content) and needs no window readback; it is blurred, saturated and tinted, and kept fresh
  every `live` ms while the map moves (MapGlass: 66, so the window redraws at most 15 times a second for it), 500
  then 500 ms, then 1 s once it is still (LivePlan.mapGap), and at once when the glass moves. While a pan
  moves the map under still glass, the frost shown stays and the map is only sampled every 120 ms; it frosts
  again once the pan settles (no window frame per copy mid-pan); a map that keeps moving (a pulsing location dot)
  is sampled and frosted every 600 ms after the first second (LivePlan.panGap), so the glass never stays stale.
- `MapGlass`: that glass as a component (a box of the tint off Android).

## [0.3.1] - 2026-12-11

### Fixed

- Android: the app could abort ("Error, cannot access an invalid/free'd
  bitmap here!" on the RenderThread, in `CopyRequestAdapter::getDestinationBitmap`)
  when a live `glass-view` went away while one of its copies was being taken
  (VoltAI's tab-bar lens does at every lift of a drag). `PixelCopy` writes into
  its bitmap later, on the RenderThread; the view recycled it at once. Bitmaps
  a copy is writing into are now recycled only once the copy is done.
- Android: live glass over a native map made the app lag and, on slow GPUs
  (an emulator's), not respond. Every copy is a `PixelCopy` the RenderThread
  serves between the app's frames, and the glass took two (the window band and
  the map's SurfaceView) every 100 ms for as long as it was shown, and every
  frame while anything moved, even where an opaque sheet hid the map: on an
  emulator 18 copies a second with nothing on screen moving (about 55 ms of
  RenderThread time a second) and frames waiting up to 129 ms behind one. Now
  the window band is copied only after a window frame that drew; the
  SurfaceView only where it shows through the window's copy, at most 30 times a
  second while it changes, 4 then 2 a second once it is still; and nothing
  while the window is hidden (the app in the background). The decisions are in
  `android/Live.kt`, checked by `test/kotlin.sh`.

## [0.3.0] - 2026-12-08

### Added

- `glass-view` prop `live` (Android): the copy of what is beneath is kept fresh,
  at most every `live` ms: after a window frame that changed the page, and every
  few frames while a SurfaceView (a native map) lies beneath, which the copy now
  reads too (`PixelCopy` of the SurfaceView under the window's copy). A copy that
  changed nothing outside the glass is dropped, so an idle page costs no frames.
- `glass-view` prop `outside` (Android 13+): the rim bends what lies just outside
  the glass into its edge (mirrored, as a pane's rounded edge
  shows what is around it) instead of what is under it, with a thin line of
  light along the edge. The copy is never read inside the glass, so its own
  content (a tab bar's icons) never shows in the rim.
- `LiveGlass` component: a pane of clear, live glass on Android (a floating tab
  bar, a pill, a held selection), as iOS 26's Liquid Glass tab bar is: what is
  beneath shows sharp under a light tint, the rim refracts and catches the light.
  A box of the tint elsewhere.

### Changed

- Clear glass (`clear` 1) draws its `tint` over the live page, in the middle and
  before the copy lands (it drew nothing there), and before Android 13.

## [0.2.0] - 2026-12-06

### Added

- `glass-view` props `magnify` (Android 13+: the copy magnified about the glass's
  centre) and `clear` (Android: only the refraction band and its light draw, the
  middle shows the live page), for a lens lifted over content that changes.
- `GlassLens` component: that lens on Android (clear middle, refracted and lit
  rim); a plain rim elsewhere. Made for VoltAI's Android tab bar, whose held
  selection lifts into a glass lens as iOS 26's does.

## [0.1.0] - 2026-12-05

First release.

### Added

- `glass-view` package view: Android (a blurred copy of the screen beneath, held
  still as the view moves; AGSL Liquid Glass lens and edge light on Android 13+),
  iOS (UIKit materials, `UIGlassEffect` on iOS 26), web (CSS `backdrop-filter`).
- `Glass` component: the right glass per host; Exact's own `backdrop-filter` on
  Android, Linux, Windows and macOS.
- `GlassSheet` component: a modal sheet's frosted ground. On Android it is
  measured to Exact's Material sheet (handle zone, corners, gesture bar, scrim);
  on the web the browser's live blur; on Linux and Windows Exact's
  `backdrop-filter`; on macOS the solid `fallback`; nothing on iOS, whose UIKit
  sheet has its own material.
- `example/`: an Exact app over a busy page with a `Glass` card (radius, tint and
  blur switches), a `Glass` tab bar, a `GlassSheet` and an Android lens sheet.
- Tests: the web view and manifests (`test/web.test.mjs`), the Android half's
  props, colours and blur on a JVM (`test/kotlin.sh`), the example's
  `app.test.contract` (web and Linux).

### Fixed (before the first release, found with the example)

- Web: a `glass-view` drew nothing in an Exact app. The view set an inline
  `position: relative` on its element, which overrode the `position="absolute"`
  the components write, so the element was laid out in the flow at no size.
- `Glass` ignored its `blur` prop on Android, Linux, Windows and macOS (it always
  wrote `blur(24px)`).
- `GlassSheet` drew nothing on the web and Linux, where the documented
  `background-color="unset"` is a clear ground: the sheet's text lay over the
  page, sharp. It now draws glass there, and the README's route ground is
  `"unset"` on iOS and `"transparent"` elsewhere.
