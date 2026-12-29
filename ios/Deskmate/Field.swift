import CoreGraphics
import DeskmateKit
import SwiftUI
import UIKit

// MARK: - Palette

enum FieldPalette {
    static let lightBackground = UIColor(red: 1, green: 1, blue: 1, alpha: 1)
    static let darkBackground = UIColor(red: 0, green: 0, blue: 0, alpha: 1)
    static let lightInk = UIColor(red: 0, green: 0, blue: 0, alpha: 1)
    static let darkInk = UIColor(red: 1, green: 1, blue: 1, alpha: 1)

    static let lightLoose: [CGColor] = [
        UIColor(red: 0x24 / 255, green: 0x40 / 255, blue: 0xF0 / 255, alpha: 1).cgColor,
        UIColor(red: 0xFF / 255, green: 0x4D / 255, blue: 0x3D / 255, alpha: 1).cgColor,
        UIColor(red: 0xF2 / 255, green: 0xAB / 255, blue: 0x00 / 255, alpha: 1).cgColor,
        UIColor(red: 0x0A / 255, green: 0x9A / 255, blue: 0x62 / 255, alpha: 1).cgColor,
    ]
    static let darkLoose: [CGColor] = [
        UIColor(red: 0x5B / 255, green: 0x74 / 255, blue: 0xFF / 255, alpha: 1).cgColor,
        UIColor(red: 0xFF / 255, green: 0x4D / 255, blue: 0x3D / 255, alpha: 1).cgColor,
        UIColor(red: 0xF2 / 255, green: 0xAB / 255, blue: 0x00 / 255, alpha: 1).cgColor,
        UIColor(red: 0x0A / 255, green: 0x9A / 255, blue: 0x62 / 255, alpha: 1).cgColor,
    ]

    static let lightNeedleColors: [CGColor] = [lightInk.cgColor] + lightLoose
    static let darkNeedleColors: [CGColor] = [darkInk.cgColor] + darkLoose

    static func colors(for style: UIUserInterfaceStyle) -> [CGColor] {
        style == .dark ? darkNeedleColors : lightNeedleColors
    }
    static func inkCG(_ style: UIUserInterfaceStyle) -> CGColor { style == .dark ? darkInk.cgColor : lightInk.cgColor }
    static func backgroundCG(_ style: UIUserInterfaceStyle) -> CGColor {
        style == .dark ? darkBackground.cgColor : lightBackground.cgColor
    }
}

enum FieldColor {
    static let background = Color(uiColor: UIColor { $0.userInterfaceStyle == .dark ? FieldPalette.darkBackground : FieldPalette.lightBackground })
    static let ink = Color(uiColor: UIColor { $0.userInterfaceStyle == .dark ? FieldPalette.darkInk : FieldPalette.lightInk })
}

// MARK: - Type

enum FieldFont {
    static let lightName = "FunnelDisplay-Light"
    static let regularName = "FunnelDisplay-Light_Regular"
    static let mediumName = "FunnelDisplay-Light_Medium"

    static func headline(_ size: CGFloat) -> Font {
        .custom(lightName, size: size, relativeTo: .largeTitle)
    }
    static func title(_ size: CGFloat = 29) -> Font {
        .custom(regularName, size: size, relativeTo: .title)
    }
    static func text(_ size: CGFloat = 17, medium: Bool = false, relativeTo style: Font.TextStyle = .body) -> Font {
        .custom(medium ? mediumName : regularName, size: size, relativeTo: style)
    }
}

// MARK: - Motion helpers

func fieldClamp(_ value: Double, _ low: Double = 0, _ high: Double = 1) -> Double {
    min(high, max(low, value))
}

func fieldSmooth(_ a: Double, _ b: Double, _ x: Double) -> Double {
    let t = fieldClamp((x - a) / (b - a))
    return t * t * (3 - 2 * t)
}

/// The live signal in the demo's 0 (at the laptop) to 1 (far away) units.
func fieldDistanceUnit(dbm: Int?) -> Double {
    guard let dbm else { return 0 }
    return fieldClamp((Double(-dbm) - 35) / 65)
}

func fieldRingRadius(size: CGSize, k: Double) -> Double {
    let unit = max(0, min(Double(size.width) * 0.5, Double(size.height) * 0.33))
    return 26 + k * (unit - 20)
}

func fieldK(edge: Int?) -> Double {
    guard let edge else { return 1 }
    return fieldClamp((Double(-edge) - 35) / 65, 16.0 / 65.0, 1)
}

func fieldReachLabel(edge: Int?, room: Bool = false) -> String {
    guard let edge else { return "Anywhere" }
    if room { return "In the room" }
    return edge >= -72 ? "At the desk" : "In the room"
}

// MARK: - Clear rects

struct FieldClearRect: Equatable {
    var id: String
    var rect: CGRect
    var fullWidthBelow: Bool
}

struct FieldClearRectKey: PreferenceKey {
    static var defaultValue: [FieldClearRect] = []
    static func reduce(value: inout [FieldClearRect], nextValue: () -> [FieldClearRect]) {
        value.append(contentsOf: nextValue())
    }
}

extension View {
    /// Marks an area needles keep clear of. `fullWidthBelow` clears everything under its top edge.
    func fieldClear(_ id: String, fullWidthBelow: Bool = false) -> some View {
        background(
            GeometryReader { proxy in
                Color.clear.preference(
                    key: FieldClearRectKey.self,
                    value: [
                        FieldClearRect(
                            id: id, rect: proxy.frame(in: .named("field")), fullWidthBelow: fullWidthBelow)
                    ])
            })
    }
}

extension View {
    /// Keeps the field crisp under the status bar instead of the system scroll-edge blur.
    @ViewBuilder
    func fieldScrollEdgeHidden() -> some View {
        if #available(iOS 26.0, *) {
            scrollEdgeEffectHidden(true, for: [.top, .bottom])
        } else {
            self
        }
    }
}

func fieldMaskRects(_ clear: [FieldClearRect], size: CGSize) -> [CGRect] {
    clear.map { item in
        if item.fullWidthBelow {
            return CGRect(
                x: -99, y: item.rect.minY, width: size.width + 198,
                height: max(0, size.height - item.rect.minY) + 99)
        }
        return item.rect
    }
}

// MARK: - Touch

final class FieldTouchState {
    var point = CGPoint.zero
    var strength = 0.0
}

// MARK: - Buttons, checkboxes, rows

struct FieldButton: View {
    enum Kind { case main, second, text }

    let title: String
    var kind: Kind = .main
    var fullWidth: Bool = true
    var enabled: Bool = true
    var dimWhenDisabled: Bool = true
    let action: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(FieldFont.text(17))
                .foregroundStyle(kind == .main ? FieldColor.background : FieldColor.ink)
                .lineLimit(nil)
                .multilineTextAlignment(.center)
                .frame(maxWidth: fullWidth ? .infinity : nil)
                .frame(minHeight: kind == .text ? 44 : 52)
                .padding(.horizontal, kind == .text ? 4 : 18)
                .background(kind == .main ? FieldColor.ink : Color.clear)
                .overlay(
                    Rectangle()
                        .strokeBorder(FieldColor.ink, lineWidth: kind == .second ? 2 : 0)
                )
                .opacity(enabled ? 1 : (dimWhenDisabled ? 0.4 : 1))
                .contentShape(Rectangle())
        }
        .buttonStyle(FieldPressStyle(enabled: enabled && !reduceMotion))
        .disabled(!enabled)
    }
}

/// The small press scale from the reference; no motion when Reduce Motion is on.
struct FieldPressStyle: ButtonStyle {
    var enabled: Bool
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(enabled && configuration.isPressed ? 0.97 : 1)
    }
}

struct FieldCheckbox: View {
    let on: Bool

    var body: some View {
        ZStack {
            if on {
                Rectangle().fill(FieldColor.ink)
                Checkmark()
                    .stroke(FieldColor.background, style: StrokeStyle(lineWidth: 2.4, lineCap: .square, lineJoin: .miter))
                    .padding(7)
            } else {
                Rectangle().strokeBorder(FieldColor.ink, lineWidth: 2)
            }
        }
        .frame(width: 26, height: 26)
        .accessibilityHidden(true)
    }
}

struct Checkmark: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.minX, y: rect.midY))
        path.addLine(to: CGPoint(x: rect.minX + rect.width * 0.38, y: rect.maxY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
        return path
    }
}

/// A home row: label on the left, value in weight 500 on the right.
struct FieldSettingRow: View {
    let label: String
    let value: String
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: 2) {
                    Text(label).font(FieldFont.text(18)).foregroundStyle(FieldColor.ink)
                    Text(value)
                        .font(FieldFont.text(18, medium: true))
                        .foregroundStyle(FieldColor.ink)
                        .multilineTextAlignment(.leading)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                HStack(spacing: 12) {
                    Text(label).font(FieldFont.text(18)).foregroundStyle(FieldColor.ink)
                    Spacer(minLength: 8)
                    Text(value)
                        .font(FieldFont.text(18, medium: true))
                        .foregroundStyle(FieldColor.ink)
                        .multilineTextAlignment(.trailing)
                }
                .frame(maxWidth: .infinity)
            }
        }
        .frame(minHeight: 46)
        .contentShape(Rectangle())
    }
}

/// A checkbox row for apps or laptops.
struct FieldCheckRow: View {
    let title: String
    var note: String? = nil
    let on: Bool
    let enabled: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(alignment: .center, spacing: 14) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(FieldFont.text(17))
                        .foregroundStyle(FieldColor.ink)
                        .multilineTextAlignment(.leading)
                    if let note {
                        Text(note).font(FieldFont.text(15, relativeTo: .footnote)).foregroundStyle(FieldColor.ink)
                            .multilineTextAlignment(.leading)
                    }
                }
                Spacer(minLength: 8)
                FieldCheckbox(on: on)
            }
            .padding(.vertical, 8)
            .frame(minHeight: 58)
            .contentShape(Rectangle())
            .opacity(enabled ? 1 : 0.4)
        }
        .buttonStyle(FieldPressStyle(enabled: enabled))
        .disabled(!enabled)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(title)
        .accessibilityValue(on ? "On" : "Off")
        .accessibilityAddTraits(.isButton)
    }
}

// MARK: - Field screen background

struct FieldNeedleConfig {
    var pole: CGPoint = .zero
    var you: CGPoint? = nil
    var free: Bool = false
    var idle: Bool = false
    var reducedMotion: Bool = false
    var near: Double = 0
    var mode: FieldNeedles.Mode = .field
    var ringRadius: Double = 0
    var measureProgress: Double = -1
    /// Reference time (seconds since 2001) when a measuring sweep started; the view advances it.
    var measureStart: TimeInterval? = nil
    /// How long the sweep takes: 10 seconds for the desk, 30 for the room.
    var measureDuration: TimeInterval = 10
    var holeRadius: Double = 0
    var pulseHeld: Bool = false
    var clearRects: [CGRect] = []
    var showPole: Bool = true
    var poleRadius: CGFloat = 8
    var showYou: Bool = false
    var showRing: Bool = false
    var showHandle: Bool = false
    var touch: FieldTouchState? = nil
    var active: Bool = true
}

struct FieldNeedleField: UIViewRepresentable {
    var config: FieldNeedleConfig

    func makeUIView(context: Context) -> FieldNeedleView {
        let view = FieldNeedleView()
        view.isAccessibilityElement = false
        view.accessibilityElementsHidden = true
        view.apply(config)
        return view
    }

    func updateUIView(_ uiView: FieldNeedleView, context: Context) {
        uiView.apply(config)
    }
}

final class FieldNeedleView: UIView {
    private let engine = FieldNeedles()
    private var config = FieldNeedleConfig()
    private var link: CADisplayLink?
    private var lastTimestamp: CFTimeInterval = 0
    private var observers: [NSObjectProtocol] = []
    private var initialized = false

    override class var layerClass: AnyClass { CALayer.self }

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        isUserInteractionEnabled = true
        backgroundColor = .clear
        contentMode = .redraw
        layer.isOpaque = false
        observeApp()
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    deinit {
        link?.invalidate()
        observers.forEach { NotificationCenter.default.removeObserver($0) }
    }

    private func observeApp() {
        let center = NotificationCenter.default
        observers.append(
            center.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) {
                [weak self] _ in self?.stopLink()
            })
        observers.append(
            center.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) {
                [weak self] _ in self?.syncLink()
            })
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        syncLink()
    }

    override func didMoveToSuperview() {
        super.didMoveToSuperview()
        syncLink()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.width > 0, bounds.height > 0 else { return }
        engine.resize(width: Double(bounds.width), height: Double(bounds.height))
        engine.advance(dt: 0)
        setNeedsDisplay()
    }

    func apply(_ newConfig: FieldNeedleConfig) {
        let first = !initialized
        config = newConfig
        engine.pole = newConfig.pole
        engine.you = newConfig.you
        engine.free = newConfig.free
        engine.idle = newConfig.idle
        engine.reducedMotion = newConfig.reducedMotion
        engine.near = newConfig.near
        engine.mode = newConfig.mode
        engine.ringRadius = newConfig.ringRadius
        engine.measureProgress = newConfig.measureProgress
        if let start = newConfig.measureStart {
            let elapsed = max(0, Date().timeIntervalSinceReferenceDate - start)
            engine.measureProgress = min(1, elapsed / max(1, newConfig.measureDuration))
        }
        engine.holeRadius = newConfig.holeRadius
        engine.pulseHeld = newConfig.pulseHeld
        engine.clearRects = newConfig.clearRects
        if first {
            initialized = true
            engine.fresh = true
            // Nudge the grid into its first frame before the display link starts.
            if bounds.width > 0, bounds.height > 0 {
                engine.resize(width: Double(bounds.width), height: Double(bounds.height))
                engine.advance(dt: 0)
            }
        }
        if !config.idle && !config.reducedMotion && first {
            engine.fresh = true
        }
        if config.idle || config.reducedMotion {
            stopLink()
            if bounds.width > 0, bounds.height > 0 {
                engine.resize(width: Double(bounds.width), height: Double(bounds.height))
                engine.prepareStatic()
            }
        } else {
            syncLink()
        }
        setNeedsDisplay()
    }

    private var isEffectivelyHidden: Bool {
        var view: UIView? = self
        while let current = view {
            if current.isHidden { return true }
            view = current.superview
        }
        return false
    }

    private var shouldAnimate: Bool {
        guard config.active, !config.idle, !config.reducedMotion, window != nil,
            !isEffectivelyHidden, UIApplication.shared.applicationState == .active
        else { return false }
        return true
    }

    private func syncLink() {
        if shouldAnimate {
            startLink()
        } else {
            stopLink()
        }
    }

    private func startLink() {
        guard link == nil else { return }
        let displayLink = CADisplayLink(target: self, selector: #selector(tick(_:)))
        displayLink.preferredFrameRateRange = CAFrameRateRange(minimum: 30, maximum: 60, preferred: 60)
        displayLink.add(to: .main, forMode: .common)
        link = displayLink
        lastTimestamp = 0
    }

    private func stopLink() {
        link?.invalidate()
        link = nil
        lastTimestamp = 0
    }

    @objc private func tick(_ displayLink: CADisplayLink) {
        guard shouldAnimate else {
            stopLink()
            return
        }
        let now = displayLink.timestamp
        let dt: Double
        if lastTimestamp == 0 {
            dt = 0.016
        } else {
            dt = min(0.034, max(0.001, now - lastTimestamp))
        }
        lastTimestamp = now
        if let touch = config.touch {
            engine.touch = touch.point
            engine.touchStrength = touch.strength
        }
        if let start = config.measureStart {
            let elapsed = max(0, Date().timeIntervalSinceReferenceDate - start)
            engine.measureProgress = min(1, elapsed / max(1, config.measureDuration))
        } else {
            engine.measureProgress = config.measureProgress
        }
        engine.advance(dt: dt)
        setNeedsDisplay()
    }

    override func draw(_ rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext(), bounds.width > 0 else { return }
        let style = traitCollection.userInterfaceStyle
        let colors = FieldPalette.colors(for: style)
        let ink = FieldPalette.inkCG(style)
        let background = FieldPalette.backgroundCG(style)

        engine.draw(in: context, colors: colors)

        context.saveGState()
        if config.showPole {
            context.setFillColor(ink)
            let radius = config.poleRadius
            context.fillEllipse(
                in: CGRect(
                    x: engine.pole.x - radius, y: engine.pole.y - radius, width: radius * 2, height: radius * 2))
        }
        if config.showYou, let you = engine.you {
            context.setStrokeColor(ink)
            context.setLineWidth(2.5)
            context.strokeEllipse(
                in: CGRect(x: you.x - 7, y: you.y - 7, width: 14, height: 14))
        }
        if config.showRing {
            context.setStrokeColor(ink)
            context.setLineWidth(2)
            let radius = CGFloat(engine.ringRadius)
            context.strokeEllipse(
                in: CGRect(
                    x: engine.pole.x - radius, y: engine.pole.y - radius, width: radius * 2,
                    height: radius * 2))
        }
        if config.showHandle && config.showRing {
            let radius = CGFloat(engine.ringRadius)
            let center = CGPoint(x: engine.pole.x, y: engine.pole.y - radius)
            context.setFillColor(ink)
            context.fillEllipse(
                in: CGRect(x: center.x - 22, y: center.y - 22, width: 44, height: 44))
            context.setStrokeColor(background)
            context.setLineWidth(2.4)
            context.setLineCap(.round)
            context.setLineJoin(.round)
            context.beginPath()
            context.move(to: CGPoint(x: center.x - 5, y: center.y - 1))
            context.addLine(to: CGPoint(x: center.x, y: center.y - 6))
            context.addLine(to: CGPoint(x: center.x + 5, y: center.y - 1))
            context.move(to: CGPoint(x: center.x - 5, y: center.y + 1))
            context.addLine(to: CGPoint(x: center.x, y: center.y + 6))
            context.addLine(to: CGPoint(x: center.x + 5, y: center.y + 1))
            context.strokePath()
        }
        context.restoreGState()
    }

    override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
        super.traitCollectionDidChange(previousTraitCollection)
        if previousTraitCollection?.userInterfaceStyle != traitCollection.userInterfaceStyle {
            setNeedsDisplay()
        }
    }
}

// MARK: - Shared field screen pieces

/// Headline and paragraph that crossfade with the state. The headline announces changes.
struct FieldHeadlineBlock: View {
    let headline: String
    let bodyText: String
    var headlineSize: CGFloat = 88
    var width: CGFloat? = nil
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(headline)
                .font(FieldFont.headline(headlineSize))
                .tracking(headlineSize * -0.04)
                .foregroundStyle(FieldColor.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.25)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: width, alignment: .leading)
                .contentTransition(.opacity)
                .accessibilityAddTraits(.isHeader)
                .fieldClear("field-headline")
            Text(bodyText)
                .font(FieldFont.text(17))
                .foregroundStyle(FieldColor.ink)
                .lineSpacing(3)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: 289, alignment: .leading)
                .padding(.top, 12)
                .contentTransition(.opacity)
                .fieldClear("field-body")
        }
        .animation(reduceMotion ? .easeInOut(duration: 0.3) : .easeInOut(duration: 0.55), value: headline)
        .animation(reduceMotion ? .easeInOut(duration: 0.3) : .easeInOut(duration: 0.55), value: bodyText)
        .onChange(of: headline) { _, newValue in
            UIAccessibility.post(notification: .announcement, argument: newValue)
        }
    }
}

/// A field screen: full-bleed field, content clear of needles.
struct FieldScreen<Content: View>: View {
    var config: (CGSize) -> FieldNeedleConfig
    var extraClearRects: (CGSize) -> [CGRect] = { _ in [] }
    var allowTouch: Bool = true
    @ViewBuilder var content: (CGSize, EdgeInsets) -> Content

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    @State private var clearRects: [FieldClearRect] = []
    @State private var touch = FieldTouchState()
    @State private var isVisible = false

    var body: some View {
        GeometryReader { screen in
            let safe = screen.safeAreaInsets
            let size = CGSize(
                width: screen.size.width + safe.leading + safe.trailing,
                height: screen.size.height + safe.top + safe.bottom)
            let currentRects = clearRects
            let extraRects = extraClearRects(size)
            let visible = isVisible
            let ready =
                currentRects.contains { $0.rect.width > 1 && $0.rect.height > 1 }
                || extraRects.contains { $0.width > 1 && $0.height > 1 }
            ZStack(alignment: .topLeading) {
                FieldColor.background
                FieldNeedleField(
                    config: makeConfig(
                        size: size, clear: currentRects, extra: extraRects, visible: visible)
                )
                .opacity(ready ? 1 : 0)
                .accessibilityHidden(true)
                content(size, safe)
                    .onPreferenceChange(FieldClearRectKey.self) { newValue in
                        let sorted = newValue.sorted { $0.id < $1.id }
                        DispatchQueue.main.async {
                            if sorted != clearRects { clearRects = sorted }
                        }
                    }
            }
            .frame(width: size.width, height: size.height, alignment: .topLeading)
            .coordinateSpace(name: "field")
            .modifier(FieldTouchModifier(enabled: allowTouch, touch: touch))
            .offset(x: -safe.leading, y: -safe.top)
        }
        .background(FieldColor.background.ignoresSafeArea())
        .onAppear { isVisible = true }
        .onDisappear { isVisible = false }
    }

    private func makeConfig(
        size: CGSize, clear: [FieldClearRect], extra: [CGRect], visible: Bool
    ) -> FieldNeedleConfig {
        var resolved = config(size)
        resolved.reducedMotion = reduceMotion
        resolved.clearRects = fieldMaskRects(clear, size: size) + extra
        resolved.active = scenePhase == .active && visible
        if allowTouch { resolved.touch = touch }
        return resolved
    }
}

private struct FieldTouchModifier: ViewModifier {
    let enabled: Bool
    let touch: FieldTouchState

    func body(content: Content) -> some View {
        if enabled {
            content.simultaneousGesture(
                DragGesture(minimumDistance: 0, coordinateSpace: .named("field"))
                    .onChanged { value in
                        touch.point = value.location
                        touch.strength = 1
                    }
                    .onEnded { _ in touch.strength = 0 }
            )
        } else {
            content
        }
    }
}
