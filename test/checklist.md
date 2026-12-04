# exact-glass: checks by hand

`test/web.test.mjs` and `test/kotlin.sh` check what runs without a device. This
list covers the drawing. Record the date, the device, the OS version and what
happened beside each step.

## Android (an app with a map or a list under a `GlassSheet`)

1. **The copy.** Open the sheet over a map. Its ground shows the map beneath it
   blurred and dimmed, under the tint; the handle's zone above the route is
   glass too; nothing beneath shows sharp. The log has no `glass-view:` line.
2. **It holds still.** Drag the sheet to its tallest detent and back. The
   blurred map stays where the map is; it does not slide with the sheet.
3. **Liquid Glass (13+).** The top edge bends what is beneath it and shows a
   light line, brightest at the top-left corner.
4. **Dark.** Switch the app dark and open the sheet again: the dark tint, the
   dark map beneath.
5. **Fallback.** On a device where the first frame is slow, the log says
   `PixelCopy refused the window` and the sheet is the solid `fallback`.
6. **Touches.** Taps on the sheet's content and drags on its empty ground and
   handle work as without the glass.

2026-12-05, Android 15 emulator (API 35, x86_64, SwiftShader), VoltAI dev
build: 1–4 and 6 seen; 5 seen twice while the emulator's render thread was
stalled uploading map textures.

## iOS

1. A `Glass` over a list: UIKit's material, live as the list scrolls.
2. `material="glass"` on iOS 26: Liquid Glass, tinted by `tint`.

Not yet run on a device: the iOS half was compiled into VoltAI's iPhone build
(2026-12-05), which uses no `Glass` on iOS.
