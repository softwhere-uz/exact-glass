// exact-glass on iOS: the package's one extension, which serves the `glass-view` view.
//
// On iOS the glass is UIKit's own and live: a UIVisualEffectView blurs whatever the window shows beneath it (Exact's
// views and layers, a Metal map, another app's content in a sheet), so nothing is copied as on Android. `material`
// picks the effect: `glass` and `glass-clear` are iOS 26's Liquid Glass (`UIGlassEffect`, tinted by `tint`),
// `ultraThin`, `thin`, `regular`, `thick` and `chrome` UIKit's adaptive materials (`UIBlurEffect.Style.system…`).
// Before iOS 26 the glass ones fall back to `regular`. `blurRadius` scales a material's strength (24 or more is the
// material as UIKit draws it, 0 none), through a paused UIViewPropertyAnimator, the documented way to stop an
// effect part-way. `saturation` is UIKit's own and not settable. A modal sheet keeps its own glass on iOS: present a
// route as a sheet and leave its background unset rather than put a glass-view in it.
import ExactPackage
import Foundation
import UIKit

public final class GlassModule: NSObject, ExactPackage {
    let context: ExactPackageContext

    public init(context: ExactPackageContext) {
        self.context = context
        super.init()
    }

    public func later(_ name: String, _ args: [String: Any], preferred: Any?, reply: @escaping ([String: Any]) -> Void) {
        reply(["error": "NotSupportedError"])
    }

    public func view(_ tag: String, id: String, props: [String: String], events: ExactPackageEvents) throws -> ExactPackageView {
        guard tag == "glass-view" else { throw ExactPackageRefusal("no view \(tag)") }
        let node = GlassNode()
        try node.setProps(props)
        return node
    }
}

/// What a `glass-view`'s props say, with the README's defaults.
struct GlassProps: Equatable {
    var blur: CGFloat = 24
    var tint: UIColor? = nil
    var dim: CGFloat = 0
    var cornerRadius: CGFloat = 0
    var corners = "all"
    var rim: UIColor? = nil
    var rimWidth: CGFloat = 1
    var material = "regular"

    init() {}

    init(_ props: [String: String]) {
        func number(_ key: String) -> CGFloat? {
            guard let text = props[key]?.trimmingCharacters(in: .whitespaces), let n = Double(text), n.isFinite else { return nil }
            return CGFloat(n)
        }
        blur = min(max(number("blurRadius") ?? blur, 0), 200)
        tint = GlassColor.parse(props["tint"])
        dim = min(max(number("dim") ?? 0, 0), 1)
        cornerRadius = max(number("cornerRadius") ?? 0, 0)
        corners = ["top", "bottom"].contains(props["corners"]?.lowercased() ?? "") ? props["corners"]!.lowercased() : "all"
        rim = GlassColor.parse(props["rim"])
        rimWidth = min(max(number("rimWidth") ?? 1, 0), 16)
        let m = props["material"]?.trimmingCharacters(in: .whitespaces) ?? ""
        material = m.isEmpty ? "regular" : m
    }
}

/// CSS colours: #rgb, #rgba, #rrggbb, #rrggbbaa, rgb()/rgba(), transparent.
enum GlassColor {
    static func parse(_ text: String?) -> UIColor? {
        guard let s = text?.trimmingCharacters(in: .whitespaces).lowercased(), !s.isEmpty else { return nil }
        if s == "transparent" { return .clear }
        if s.hasPrefix("#") {
            let h = Array(s.dropFirst())
            guard h.allSatisfy({ $0.isHexDigit }) else { return nil }
            func v(_ a: Int, _ b: Int) -> CGFloat { CGFloat(Int(String(h[a...b]), radix: 16)!) / 255 }
            func n(_ i: Int) -> CGFloat { CGFloat(Int(String(h[i]), radix: 16)! * 17) / 255 }
            switch h.count {
            case 3, 4: return UIColor(red: n(0), green: n(1), blue: n(2), alpha: h.count == 4 ? n(3) : 1)
            case 6, 8: return UIColor(red: v(0, 1), green: v(2, 3), blue: v(4, 5), alpha: h.count == 8 ? v(6, 7) : 1)
            default: return nil
            }
        }
        guard s.hasPrefix("rgb"), let open = s.firstIndex(of: "("), s.hasSuffix(")") else { return nil }
        let parts = s[s.index(after: open)..<s.index(before: s.endIndex)]
            .split(whereSeparator: { $0 == "," || $0 == " " || $0 == "/" }).map(String.init)
        guard parts.count == 3 || parts.count == 4 else { return nil }
        func channel(_ p: String) -> CGFloat? {
            if p.hasSuffix("%") { return Double(p.dropLast()).map { CGFloat($0) / 100 } }
            return Double(p).map { CGFloat($0) / 255 }
        }
        guard let r = channel(parts[0]), let g = channel(parts[1]), let b = channel(parts[2]) else { return nil }
        var a: CGFloat = 1
        if parts.count == 4 {
            let p = parts[3]
            guard let x = p.hasSuffix("%") ? Double(p.dropLast()).map({ $0 / 100 }) : Double(p) else { return nil }
            a = CGFloat(x)
        }
        return UIColor(red: r, green: g, blue: b, alpha: min(max(a, 0), 1))
    }
}

/// One `glass-view`: a clipped container with the effect, a dim and the tint, and the rim on its layer.
final class GlassNode: ExactPackageView {
    private let box = UIView(frame: .zero)
    private let effect = UIVisualEffectView(effect: nil)
    private let dimming = UIView(frame: .zero)
    private let tinting = UIView(frame: .zero)
    private var animator: UIViewPropertyAnimator?
    private var props: GlassProps?

    init() {
        box.isUserInteractionEnabled = false
        box.isAccessibilityElement = false
        box.accessibilityElementsHidden = true
        box.clipsToBounds = true
        for v in [effect, dimming, tinting] {
            v.frame = box.bounds
            v.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            v.isUserInteractionEnabled = false
            box.addSubview(v)
        }
        dimming.backgroundColor = .black
    }

    deinit { stop() }

    var view: ExactPackagePlatformView { box }

    func setProps(_ raw: [String: String]) throws {
        let next = GlassProps(raw)
        let old = props
        props = next
        box.layer.cornerRadius = next.cornerRadius
        if #available(iOS 13.0, *) { box.layer.cornerCurve = .continuous }
        switch next.corners {
        case "top": box.layer.maskedCorners = [.layerMinXMinYCorner, .layerMaxXMinYCorner]
        case "bottom": box.layer.maskedCorners = [.layerMinXMaxYCorner, .layerMaxXMaxYCorner]
        default: box.layer.maskedCorners = [.layerMinXMinYCorner, .layerMaxXMinYCorner, .layerMinXMaxYCorner, .layerMaxXMaxYCorner]
        }
        box.layer.borderColor = next.rim?.cgColor
        box.layer.borderWidth = next.rim == nil ? 0 : next.rimWidth
        dimming.alpha = next.dim
        dimming.isHidden = next.dim <= 0
        if old?.material != next.material || old?.blur != next.blur || old?.tint != next.tint { apply(next) }
    }

    func destroy() { stop() }

    private func apply(_ p: GlassProps) {
        stop()
        effect.effect = nil
        tinting.backgroundColor = p.tint
        tinting.isHidden = p.tint == nil
        if p.blur <= 0 { return }
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), p.material == "glass" || p.material == "glass-clear" {
            let glass = UIGlassEffect(style: p.material == "glass-clear" ? .clear : .regular)
            glass.tintColor = p.tint
            // Liquid Glass carries its own tint: no layer over it.
            tinting.isHidden = true
            effect.effect = glass
            return
        }
        #endif
        let blur = UIBlurEffect(style: GlassNode.style(p.material))
        let strength = min(p.blur / 24, 1)
        if strength >= 1 { effect.effect = blur; return }
        let a = UIViewPropertyAnimator(duration: 1, curve: .linear) { [effect] in effect.effect = blur }
        a.pausesOnCompletion = true
        a.fractionComplete = strength
        animator = a
    }

    private func stop() {
        guard let a = animator else { return }
        animator = nil
        a.stopAnimation(true)
    }

    static func style(_ material: String) -> UIBlurEffect.Style {
        switch material {
        case "ultraThin": return .systemUltraThinMaterial
        case "thin": return .systemThinMaterial
        case "thick": return .systemThickMaterial
        case "chrome": return .systemChromeMaterial
        default: return .systemMaterial
        }
    }
}
