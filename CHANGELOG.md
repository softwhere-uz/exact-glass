# Changelog

## 0.1.0 (unreleased)

- `glass-view` package view: Android (a blurred copy of the screen beneath, held
  still as the view moves; AGSL Liquid Glass lens and edge light on Android 13+),
  iOS (UIKit materials, `UIGlassEffect` on iOS 26), web (CSS `backdrop-filter`).
- `Glass` component: the right glass per host; Exact's own `backdrop-filter` on
  Android, Linux, Windows and macOS.
- `GlassSheet` component: an Android modal sheet's frosted ground, measured to
  Exact's Material sheet (handle zone, corners, gesture bar, scrim).
- Tests: the web view and manifests (`test/web.test.mjs`), the Android half's
  props, colours and blur on a JVM (`test/kotlin.sh`).
