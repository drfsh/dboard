// KBRef — a tiny iOS host app used ONLY to study the system keyboard in the Simulator.
//
// It shows one full-screen UITextView, raises the keyboard, and on a Darwin notification
// (`com.kbref.dump`) writes the whole window/view/layer tree (frames, fonts, colours, corner radii,
// shadows …) to JSON so the Android replica can be built from measured values, not guesses.
//
// Launch arguments (UserDefaults style, e.g. `-kbtype email -style dark`):
//   -kbtype   default|ascii|numbers|url|number|phone|namephone|email|decimal|twitter|websearch|asciinum
//   -ret      default|go|google|join|next|route|search|send|yahoo|done|emergency|continue
//   -style    light|dark            (interface style of the app => keyboard follows it)
//   -kbapp    light|dark|default    (UITextInputTraits.keyboardAppearance)
//   -autocap  none|words|sentences|all
//   -autocorrect yes|no
//   -text     initial text
import UIKit

func arg(_ k: String) -> String? { UserDefaults.standard.string(forKey: k) }

@objc(AppDelegate)
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(_ application: UIApplication,
                     configurationForConnecting session: UISceneSession,
                     options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let cfg = UISceneConfiguration(name: "Default", sessionRole: session.role)
        cfg.delegateClass = SceneDelegate.self
        return cfg
    }
}

@objc(SceneDelegate)
final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let ws = scene as? UIWindowScene else { return }
        let w = UIWindow(windowScene: ws)
        w.rootViewController = RefViewController()
        switch arg("style") {
        case "dark": w.overrideUserInterfaceStyle = .dark
        case "light": w.overrideUserInterfaceStyle = .light
        default: break
        }
        w.makeKeyAndVisible()
        window = w
    }
}

// MARK: - JSON helpers

func n(_ x: CGFloat) -> Double { x.isFinite ? (Double(x) * 1000).rounded() / 1000 : 0 }
func rect(_ r: CGRect) -> [Double] { [n(r.origin.x), n(r.origin.y), n(r.size.width), n(r.size.height)] }
func rgba(_ c: CGColor?) -> [Double]? {
    guard let c = c else { return nil }
    let sp = CGColorSpace(name: CGColorSpace.sRGB)!
    guard let cc = c.converted(to: sp, intent: .defaultIntent, options: nil), let comps = cc.components else { return nil }
    return comps.map { (Double($0) * 1000).rounded() / 1000 }
}

func dumpLayer(_ l: CALayer, depth: Int) -> [String: Any] {
    var d: [String: Any] = ["class": String(describing: type(of: l)), "frame": rect(l.frame)]
    if l.opacity != 1 { d["opacity"] = Double(l.opacity) }
    if l.isHidden { d["hidden"] = true }
    if l.cornerRadius != 0 { d["cornerRadius"] = n(l.cornerRadius); d["cornerCurve"] = l.cornerCurve.rawValue }
    if l.masksToBounds { d["masksToBounds"] = true }
    if let bg = rgba(l.backgroundColor) { d["bg"] = bg }
    if l.shadowOpacity > 0 {
        d["shadow"] = ["opacity": Double(l.shadowOpacity), "radius": n(l.shadowRadius),
                       "offset": [n(l.shadowOffset.width), n(l.shadowOffset.height)],
                       "color": rgba(l.shadowColor) ?? []]
    }
    if l.borderWidth > 0 { d["border"] = ["w": n(l.borderWidth), "color": rgba(l.borderColor) ?? []] }
    if let c = l.contents {
        let cf = c as CFTypeRef
        if CFGetTypeID(cf) == CGImage.typeID {
            let img = c as! CGImage
            d["contents"] = ["cgimage": [img.width, img.height], "scale": n(l.contentsScale)]
        } else {
            d["contents"] = String(describing: type(of: c))
        }
    }
    if let f = l.filters, !f.isEmpty { d["filters"] = f.map { String(describing: $0) } }
    if let f = l.compositingFilter { d["compositingFilter"] = String(describing: f) }
    if let f = l.backgroundFilters, !f.isEmpty { d["backgroundFilters"] = f.map { String(describing: $0) } }
    if let s = l as? CAShapeLayer {
        d["shape"] = ["fill": rgba(s.fillColor) ?? [], "stroke": rgba(s.strokeColor) ?? [],
                      "lineWidth": n(s.lineWidth), "path": s.path.map { rect($0.boundingBoxOfPath) } ?? []]
    }
    if let t = l as? CATextLayer {
        d["text"] = ["string": String(describing: t.string ?? ""), "fontSize": n(t.fontSize)]
    }
    if depth < 40, let subs = l.sublayers, !subs.isEmpty {
        d["sublayers"] = subs.map { dumpLayer($0, depth: depth + 1) }
    }
    return d
}

func dumpView(_ v: UIView, depth: Int, win: UIWindow?) -> [String: Any] {
    var d: [String: Any] = ["class": String(describing: type(of: v)), "frame": rect(v.frame)]
    if let w = win ?? v.window { d["inWindow"] = rect(v.convert(v.bounds, to: w)) }
    if v.alpha != 1 { d["alpha"] = n(v.alpha) }
    if v.isHidden { d["hidden"] = true }
    if v.clipsToBounds { d["clips"] = true }
    if let bg = v.backgroundColor { d["bg"] = rgba(bg.resolvedColor(with: v.traitCollection).cgColor) }
    if let a = v.accessibilityLabel, !a.isEmpty { d["a11y"] = a }
    if let a = v.accessibilityIdentifier, !a.isEmpty { d["a11yId"] = a }
    d["layer"] = [
        "class": String(describing: type(of: v.layer)),
        "cornerRadius": n(v.layer.cornerRadius),
        "cornerCurve": v.layer.cornerCurve.rawValue,
        "contents": v.layer.contents != nil,
        "shadowOpacity": Double(v.layer.shadowOpacity),
        "shadowRadius": n(v.layer.shadowRadius),
        "shadowOffset": [n(v.layer.shadowOffset.width), n(v.layer.shadowOffset.height)],
    ]
    if let l = v as? UILabel {
        d["label"] = ["text": l.text ?? "", "font": l.font.fontName, "size": n(l.font.pointSize),
                      "weight": n(l.font.fontDescriptor.object(forKey: .traits).flatMap { ($0 as? [UIFontDescriptor.TraitKey: Any])?[.weight] as? CGFloat } ?? 0),
                      "color": rgba(l.textColor.resolvedColor(with: l.traitCollection).cgColor) ?? []]
    }
    if let iv = v as? UIImageView, let img = iv.image {
        d["image"] = ["size": [n(img.size.width), n(img.size.height)], "scale": n(img.scale),
                      "template": img.renderingMode == .alwaysTemplate, "symbol": img.isSymbolImage]
    }
    // Private keyboard model — read-only introspection, guarded by respondsToSelector.
    let ob = v as AnyObject
    if ob.responds(to: NSSelectorFromString("key")), let key = ob.value(forKey: "key") as? NSObject {
        var k: [String: Any] = ["class": String(describing: type(of: key))]
        for s in ["name", "representedString", "displayString", "displayType", "interactionType", "displayTypeHint", "variantType", "visibility", "state", "layoutTag", "secondaryRepresentedStrings", "secondaryDisplayStrings"] {
            if key.responds(to: NSSelectorFromString(s)), let val = key.value(forKey: s) {
                if let str = val as? String { k[s] = str }
                else if let num = val as? NSNumber { k[s] = num }
                else if let arr = val as? [Any] { k[s] = arr.map { "\($0)" } }
                else { k[s] = "\(val)" }
            }
        }
        for s in ["frame", "paddedFrame"] {
            if key.responds(to: NSSelectorFromString(s)), let val = key.value(forKey: s) as? NSValue { k[s] = rect(val.cgRectValue) }
        }
        d["key"] = k
    }
    if depth < 40 {
        let subs = v.subviews
        if !subs.isEmpty { d["subviews"] = subs.map { dumpView($0, depth: depth + 1, win: win) } }
        if let ls = v.layer.sublayers, !ls.isEmpty, subs.count < ls.count {
            // only keep layers that are not backing a subview
            let backing = Set(subs.map { ObjectIdentifier($0.layer) })
            let extra = ls.filter { !backing.contains(ObjectIdentifier($0)) }
            if !extra.isEmpty { d["extraLayers"] = extra.map { dumpLayer($0, depth: 0) } }
        }
    }
    return d
}

// MARK: - View controller

final class StripeView: UIView {
    override init(frame: CGRect) { super.init(frame: frame); backgroundColor = .white }
    required init?(coder: NSCoder) { fatalError() }
    override func draw(_ rect: CGRect) {
        let colors: [UIColor] = [.red, .blue, .yellow, .black, .white, .green]
        var x: CGFloat = 0
        var i = 0
        while x < bounds.width {
            colors[i % colors.count].setFill()
            UIRectFill(CGRect(x: x, y: 0, width: 14, height: bounds.height))
            x += 14
            i += 1
        }
    }
}

/// left half black, right half white, plus black lines of growing width in the white half (blur-kernel / edge-response test)
final class EdgeView: UIView {
    override init(frame: CGRect) { super.init(frame: frame); backgroundColor = .white }
    required init?(coder: NSCoder) { fatalError() }
    override func draw(_ rect: CGRect) {
        UIColor.black.setFill()
        UIRectFill(CGRect(x: 0, y: 0, width: bounds.width / 2, height: bounds.height))
        var x = bounds.width / 2 + 20
        for w in [1, 2, 4, 8, 16] as [CGFloat] { UIRectFill(CGRect(x: x, y: 0, width: w, height: bounds.height)); x += w + 24 }
    }
}

final class RefViewController: UIViewController {
    let tv = UITextView()
    var lastKeyboardFrame: CGRect = .zero

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        tv.frame = view.bounds
        tv.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        tv.font = .systemFont(ofSize: 17)
        tv.backgroundColor = .systemBackground
        tv.text = arg("text") ?? ""
        tv.contentInset = UIEdgeInsets(top: 60, left: 0, bottom: 0, right: 0)
        // -bg RRGGBB : flat app background colour (translucency test); -stripes 1 : high-contrast stripes behind the keyboard;
        // -edge 1 : black | white edge with lines of growing width (blur kernel)
        if let hex = arg("bg"), let v = UInt64(hex, radix: 16) {
            let c = UIColor(red: CGFloat((v >> 16) & 255) / 255, green: CGFloat((v >> 8) & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: 1)
            view.backgroundColor = c
            tv.backgroundColor = c
        }
        if arg("stripes") == "1" {
            let s = StripeView(frame: view.bounds)
            s.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            view.addSubview(s)
            tv.backgroundColor = .clear
        }
        if arg("edge") == "1" {
            let e = EdgeView(frame: view.bounds)
            e.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            view.addSubview(e)
            tv.backgroundColor = .clear
        }
        view.addSubview(tv)
        applyTraits()
        NotificationCenter.default.addObserver(forName: UIResponder.keyboardDidShowNotification, object: nil, queue: .main) { [weak self] note in
            if let f = note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect { self?.lastKeyboardFrame = f }
        }
        let center = CFNotificationCenterGetDarwinNotifyCenter()
        CFNotificationCenterAddObserver(center, Unmanaged.passUnretained(self).toOpaque(), { _, observer, _, _, _ in
            guard let observer = observer else { return }
            let me = Unmanaged<RefViewController>.fromOpaque(observer).takeUnretainedValue()
            DispatchQueue.main.async { me.dump() }
        }, "com.kbref.dump" as CFString, nil, .deliverImmediately)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        tv.becomeFirstResponder()
    }

    func applyTraits() {
        switch arg("kbtype") ?? "default" {
        case "ascii": tv.keyboardType = .asciiCapable
        case "numbers": tv.keyboardType = .numbersAndPunctuation
        case "url": tv.keyboardType = .URL
        case "number": tv.keyboardType = .numberPad
        case "phone": tv.keyboardType = .phonePad
        case "namephone": tv.keyboardType = .namePhonePad
        case "email": tv.keyboardType = .emailAddress
        case "decimal": tv.keyboardType = .decimalPad
        case "twitter": tv.keyboardType = .twitter
        case "websearch": tv.keyboardType = .webSearch
        case "asciinum": tv.keyboardType = .asciiCapableNumberPad
        default: tv.keyboardType = .default
        }
        switch arg("ret") ?? "default" {
        case "go": tv.returnKeyType = .go
        case "google": tv.returnKeyType = .google
        case "join": tv.returnKeyType = .join
        case "next": tv.returnKeyType = .next
        case "route": tv.returnKeyType = .route
        case "search": tv.returnKeyType = .search
        case "send": tv.returnKeyType = .send
        case "yahoo": tv.returnKeyType = .yahoo
        case "done": tv.returnKeyType = .done
        case "emergency": tv.returnKeyType = .emergencyCall
        case "continue": tv.returnKeyType = .continue
        default: tv.returnKeyType = .default
        }
        switch arg("kbapp") {
        case "dark": tv.keyboardAppearance = .dark
        case "light": tv.keyboardAppearance = .light
        default: tv.keyboardAppearance = .default
        }
        switch arg("autocap") {
        case "none": tv.autocapitalizationType = .none
        case "words": tv.autocapitalizationType = .words
        case "all": tv.autocapitalizationType = .allCharacters
        default: tv.autocapitalizationType = .sentences
        }
        if arg("autocorrect") == "no" { tv.autocorrectionType = .no } else { tv.autocorrectionType = .yes }
    }

    func dump() {
        var out: [String: Any] = [:]
        let screen = view.window?.windowScene?.screen ?? UIScreen.main
        out["screen"] = ["bounds": rect(screen.bounds), "scale": n(screen.scale), "nativeScale": n(screen.nativeScale)]
        out["safeArea"] = [n(view.safeAreaInsets.top), n(view.safeAreaInsets.left), n(view.safeAreaInsets.bottom), n(view.safeAreaInsets.right)]
        out["keyboardFrame"] = rect(lastKeyboardFrame)
        out["interfaceStyle"] = view.traitCollection.userInterfaceStyle.rawValue
        out["os"] = UIDevice.current.systemVersion
        var wins: [UIWindow] = []
        for scene in UIApplication.shared.connectedScenes {
            if let ws = scene as? UIWindowScene { wins.append(contentsOf: ws.windows) }
        }
        for w in UIApplication.shared.windows where !wins.contains(where: { $0 === w }) { wins.append(w) }
        out["windows"] = wins.map { w -> [String: Any] in
            var d = dumpView(w, depth: 0, win: w)
            d["windowLevel"] = n(w.windowLevel.rawValue)
            return d
        }
        let dir = arg("outdir") ?? NSTemporaryDirectory()
        try? FileManager.default.createDirectory(atPath: dir, withIntermediateDirectories: true)
        let name = arg("outname") ?? "dump.json"
        if let data = try? JSONSerialization.data(withJSONObject: out, options: [.prettyPrinted, .sortedKeys]) {
            try? data.write(to: URL(fileURLWithPath: dir).appendingPathComponent(name))
        }
    }
}

// MARK: - emoji model probe (`-emojiprobe 1 -outdir DIR`): which emoji the system keyboard lists, and in what order

// by image, as C strings only: walking objc_copyClassList from Swift messages classes that cannot take it
func classNames(containing part: String) -> [String] {
    var images: UInt32 = 0
    let imageNames = objc_copyImageNames(&images)
    var out: [String] = []
    for i in 0..<Int(images) {
        let image = imageNames[i]
        let path = String(cString: image)
        guard ["Emoji", "UIKitCore", "TextInput"].contains(where: { path.contains($0) }) else { continue }
        var count: UInt32 = 0
        guard let names = objc_copyClassNamesForImage(image, &count) else { continue }
        for j in 0..<Int(count) {
            let name = String(cString: names[j])
            if name.contains(part) { out.append(name) }
        }
    }
    return out.sorted()
}

func methodNames(_ cls: AnyClass) -> [String] {
    var count: UInt32 = 0
    guard let list = class_copyMethodList(cls, &count) else { return [] }
    return (0..<Int(count)).map { NSStringFromSelector(method_getName(list[$0])) }.sorted()
}

func emojiProbe(_ dir: String) {
    for f in ["EmojiFoundation", "CoreEmoji", "EmojiKit", "UIKitCore", "TextInputUI"] {
        _ = dlopen("/System/Library/PrivateFrameworks/\(f).framework/\(f)", RTLD_NOW)
    }
    var out = ""
    for n in classNames(containing: "Emoji") where n.contains("Categor") || n.hasPrefix("EMF") || n.hasPrefix("CEM") || n.contains("Preferences") {
        guard let c = NSClassFromString(n) else { continue }
        out += "## \(n)\n  class: \(methodNames(object_getClass(c)!).joined(separator: " "))\n  inst: \(methodNames(c).joined(separator: " "))\n"
    }
    try? out.write(toFile: dir + "/probe.txt", atomically: true, encoding: .utf8)
}

/// `-emojidump 1`: every category of the system emoji keyboard with its emoji in display order, and which take skin tones
func emojiDump(_ dir: String) {
    _ = dlopen("/System/Library/PrivateFrameworks/EmojiFoundation.framework/EmojiFoundation", RTLD_NOW)
    guard let cls = NSClassFromString("UIKeyboardEmojiCategory"), let meta = object_getClass(cls) else { return }
    typealias ForType = @convention(c) (AnyClass, Selector, Int) -> AnyObject?
    let forType = NSSelectorFromString("categoryForType:")
    guard let m1 = class_getInstanceMethod(meta, forType) else { return }
    let get = unsafeBitCast(method_getImplementation(m1), to: ForType.self)
    typealias MakeToken = @convention(c) (AnyClass, Selector, NSString, AnyObject?) -> AnyObject?
    typealias Flag = @convention(c) (AnyObject, Selector) -> Bool
    let tokenClass: AnyClass? = NSClassFromString("EMFEmojiToken")
    let make = NSSelectorFromString("emojiTokenWithString:localeData:")
    let supports = NSSelectorFromString("supportsSkinToneVariants")
    func tones(_ s: String) -> [String] {
        guard let tc = tokenClass, let mm = class_getClassMethod(tc, make),
              let token = unsafeBitCast(method_getImplementation(mm), to: MakeToken.self)(tc, make, s as NSString, nil) as? NSObject,
              let sm = class_getInstanceMethod(type(of: token), supports),
              unsafeBitCast(method_getImplementation(sm), to: Flag.self)(token, supports) else { return [] }
        let list = (token.value(forKey: "skinToneVariants") as? [Any]) ?? []
        return list.map { ($0 as? String) ?? (($0 as? NSObject)?.value(forKey: "string") as? String) ?? "" }
    }
    var out: [[String: Any]] = []
    for type in 0..<12 {
        guard let cat = get(cls, forType, type) as? NSObject else { continue }
        let name = (cat.value(forKey: "name") as? String) ?? ""
        var items: [[Any]] = []
        for e in (cat.value(forKey: "emoji") as? [NSObject]) ?? [] {
            let s = (e.value(forKey: "emojiString") as? String) ?? "\(e)"
            items.append([s, tones(s)])
        }
        out.append(["type": type, "name": name, "emoji": items])
    }
    if let data = try? JSONSerialization.data(withJSONObject: out, options: [.prettyPrinted]) {
        try? data.write(to: URL(fileURLWithPath: dir).appendingPathComponent("emoji_categories.json"))
    }
}

if arg("emojiprobe") == "1" { emojiProbe(arg("outdir") ?? NSTemporaryDirectory()) }
if arg("emojidump") == "1" { emojiDump(arg("outdir") ?? NSTemporaryDirectory()) }

UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(AppDelegate.self))
