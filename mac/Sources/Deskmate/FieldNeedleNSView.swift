import AppKit
import DeskmateKit
import QuartzCore
import SwiftUI

/// The needle field of the computer window, drawn in one layer by a single NSView.
struct FieldNeedlesView: NSViewRepresentable {
    let free: Bool
    let idle: Bool
    let reducedMotion: Bool

    func makeNSView(context: Context) -> MacNeedleView {
        let view = MacNeedleView()
        view.apply(free: free, idle: idle, reducedMotion: reducedMotion)
        return view
    }

    func updateNSView(_ nsView: MacNeedleView, context: Context) {
        nsView.apply(free: free, idle: idle, reducedMotion: reducedMotion)
    }
}

final class MacNeedleView: NSView {
    private let engine = FieldNeedles()
    private var timer: Timer?
    private var lastTimestamp: CFTimeInterval = 0
    private var free = false
    private var idle = false
    private var reducedMotion = false
    private var firstApply = true
    private var windowObservers: [NSObjectProtocol] = []

    override var isFlipped: Bool { true }

    override init(frame frameRect: NSRect) {
        super.init(frame: frameRect)
        wantsLayer = true
        layer?.isOpaque = false
        layer?.backgroundColor = NSColor.clear.cgColor
        setAccessibilityElement(false)
        setAccessibilityRole(nil)
        setAccessibilityLabel(nil)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    deinit {
        timer?.invalidate()
        windowObservers.forEach { NotificationCenter.default.removeObserver($0) }
    }

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        observeWindow()
        sync()
    }

    override func viewDidHide() {
        super.viewDidHide()
        sync()
    }

    override func viewDidUnhide() {
        super.viewDidUnhide()
        sync()
    }

    override func layout() {
        super.layout()
        guard bounds.width > 0, bounds.height > 0 else { return }
        engine.pole = CGPoint(x: bounds.midX, y: min(96, bounds.height * 0.48))
        engine.holeRadius = 30
        engine.clearRects = [CGRect(x: -99, y: bounds.height, width: bounds.width + 198, height: 12)]
        engine.resize(width: Double(bounds.width), height: Double(bounds.height))
        if idle || reducedMotion {
            engine.prepareStatic()
        } else {
            engine.advance(dt: 0)
        }
        needsDisplay = true
    }

    func apply(free: Bool, idle: Bool, reducedMotion: Bool) {
        self.free = free
        self.idle = idle
        self.reducedMotion = reducedMotion
        engine.free = free
        engine.idle = idle
        engine.reducedMotion = reducedMotion
        engine.pulseHeld = true
        if bounds.width > 0, bounds.height > 0 {
            layout()
        }
        if firstApply {
            firstApply = false
            engine.fresh = true
        }
        if idle || reducedMotion {
            stopTimer()
            engine.prepareStatic()
        } else {
            sync()
        }
        needsDisplay = true
    }

    private func observeWindow() {
        windowObservers.forEach { NotificationCenter.default.removeObserver($0) }
        windowObservers = []
        guard let window else { return }
        let center = NotificationCenter.default
        windowObservers.append(
            center.addObserver(
                forName: NSWindow.didChangeOcclusionStateNotification, object: window, queue: .main
            ) { [weak self] _ in self?.sync() })
        windowObservers.append(
            center.addObserver(
                forName: NSWindow.willCloseNotification, object: window, queue: .main
            ) { [weak self] _ in self?.stopTimer() })
    }

    private var visibleInWindow: Bool {
        guard let window, window.isVisible, window.occlusionState.contains(.visible) else { return false }
        var view: NSView? = self
        while let current = view {
            if current.isHidden { return false }
            view = current.superview
        }
        return true
    }

    private var shouldAnimate: Bool {
        guard !idle, !reducedMotion else { return false }
        return visibleInWindow
    }

    private func sync() {
        if shouldAnimate {
            startTimer()
        } else {
            stopTimer()
            if idle || reducedMotion {
                engine.prepareStatic()
                needsDisplay = true
            }
        }
    }

    private func startTimer() {
        guard timer == nil else { return }
        let newTimer = Timer(timeInterval: 1.0 / 60.0, repeats: true) { [weak self] _ in
            self?.tick()
        }
        newTimer.tolerance = 0.002
        RunLoop.main.add(newTimer, forMode: .common)
        timer = newTimer
        lastTimestamp = 0
    }

    private func stopTimer() {
        timer?.invalidate()
        timer = nil
        lastTimestamp = 0
    }

    private func tick() {
        guard shouldAnimate else {
            sync()
            return
        }
        let now = CACurrentMediaTime()
        let dt: Double
        if lastTimestamp == 0 {
            dt = 0.016
        } else {
            dt = min(0.034, max(0.001, now - lastTimestamp))
        }
        lastTimestamp = now
        engine.advance(dt: dt)
        needsDisplay = true
    }

    override func draw(_ dirtyRect: NSRect) {
        guard let context = NSGraphicsContext.current?.cgContext else { return }
        let dark = effectiveAppearance.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua
        let colors = dark ? FieldMac.darkNeedleColors : FieldMac.lightNeedleColors
        engine.draw(in: context, colors: colors)

        let ink = dark ? FieldMac.darkInk : FieldMac.lightInk
        let radius = 11.0
        let center = engine.pole
        context.setFillColor(ink)
        context.fillEllipse(
            in: CGRect(
                x: Double(center.x) - radius, y: Double(center.y) - radius, width: radius * 2,
                height: radius * 2))
    }

    override func viewDidChangeEffectiveAppearance() {
        super.viewDidChangeEffectiveAppearance()
        needsDisplay = true
    }
}
