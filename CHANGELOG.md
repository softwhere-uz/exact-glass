# Changelog

All notable changes to this package are recorded here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the package uses
[Semantic Versioning](https://semver.org/).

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
