import SwiftUI

/// Sets how weak the signal may get before the apps open.
struct DistanceView: View {
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    @State private var isMeasuring = false
    @State private var measureStart: Date?
    @State private var failed = false
    @State private var succeeded = false
    @State private var dragAnchorK: Double?
    @State private var dragAnchorDistance: Double = 0

    private let releasesURL = URL(string: "https://github.com/me-heer/deskmate/releases/latest")!

    var body: some View {
        FieldScreen(
            config: { size in fieldConfig(size) },
            extraClearRects: { size in markerClearRects(size) },
            allowTouch: false
        ) { size, safe in
            ZStack(alignment: .topLeading) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        if noLaptop {
                            noLaptopBlock
                        } else {
                            reachBlock
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 24)
                    .padding(.top, 8)
                    .padding(.bottom, max(16, safe.bottom + 8))
                    .fieldClear("distance-reach", fullWidthBelow: true)
                }
                .scrollIndicators(.hidden)
                .scrollBounceBehavior(.basedOnSize)
                .padding(.top, size.height * contentTopFraction)
                if !noLaptop, let you = youPoint(size) {
                    Text("You")
                        .font(FieldFont.text(15, medium: true, relativeTo: .footnote))
                        .foregroundStyle(FieldColor.ink)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 3)
                        .background(FieldColor.background)
                        .fixedSize()
                        .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                        .position(x: you.x, y: you.y + 24)
                        .accessibilityElement(children: .ignore)
                        .accessibilityHidden(true)
                }
                if !noLaptop {
                    ringInput(size: size)
                }
            }
            .frame(width: size.width, height: size.height, alignment: .topLeading)
        }
        .toolbar(.hidden, for: .navigationBar)
        .task(id: isMeasuring) {
            guard isMeasuring else { return }
            let ok = await desk.measureDesk()
            if Task.isCancelled { return }
            isMeasuring = false
            measureStart = nil
            failed = !ok
            succeeded = ok
        }
    }

    // MARK: Blocks

    private var reachBlock: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("How far does it hold?")
                .font(FieldFont.title())
                .tracking(29 * -0.025)
                .foregroundStyle(FieldColor.ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            Text("Drag the ring. Past it, your apps open.")
                .font(FieldFont.text(17))
                .foregroundStyle(FieldColor.ink)
                .lineSpacing(3)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 5)
            Text(readText)
                .font(FieldFont.text(17))
                .foregroundStyle(FieldColor.ink)
                .lineSpacing(3)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 4)
            HStack(spacing: 10) {
                MeasureButton(
                    isMeasuring: isMeasuring, start: measureStart, reduceMotion: reduceMotion
                ) {
                    startMeasuring()
                }
                .frame(maxWidth: .infinity)
                FieldButton(title: "Done", kind: .second, fullWidth: false) { dismiss() }
            }
            .padding(.top, 16)
            Text(noteText)
                .font(FieldFont.text(15, relativeTo: .footnote))
                .foregroundStyle(FieldColor.ink)
                .lineSpacing(2)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 12)
        }
    }

    private var noLaptopBlock: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("How far does it hold?")
                .font(FieldFont.title())
                .tracking(29 * -0.025)
                .foregroundStyle(FieldColor.ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            Text(
                "Right now your phone only knows whether your laptop is in Bluetooth range, and that can include the next room. With Deskmate open on your laptop, it can tell your desk from the sofa."
            )
            .font(FieldFont.text(17))
            .foregroundStyle(FieldColor.ink)
            .lineSpacing(3)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.top, 8)
            HStack(spacing: 10) {
                FieldButton(title: "Get Deskmate for your laptop", fullWidth: true) {
                    openURL(releasesURL)
                }
                FieldButton(title: "Done", kind: .second, fullWidth: false) { dismiss() }
            }
            .padding(.top, 16)
        }
    }

    // MARK: Input

    private func ringInput(size: CGSize) -> some View {
        Color.clear
            .contentShape(Rectangle())
            .frame(width: size.width, height: size.height * 0.65)
            .gesture(
                DragGesture(minimumDistance: 0, coordinateSpace: .named("field"))
                    .onChanged { value in handleDrag(value.location, size: size) }
                    .onEnded { _ in dragAnchorK = nil }
            )
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Where apps open")
            .accessibilityValue(fieldReachLabel(edge: desk.settings.edge))
            .accessibilityAdjustableAction { direction in adjustEdge(direction) }
            .accessibilityHidden(isMeasuring)
    }

    private func handleDrag(_ location: CGPoint, size: CGSize) {
        guard !isMeasuring, !noLaptop else { return }
        let pole = pole(size)
        let distance = hypot(location.x - pole.x, location.y - pole.y)
        if dragAnchorK == nil {
            dragAnchorK = currentK
            dragAnchorDistance = Double(distance)
        }
        guard let start = dragAnchorK else { return }
        let span = max(1, min(Double(size.width) * 0.5, Double(size.height) * 0.33) - 20)
        applyK(start + (Double(distance) - dragAnchorDistance) / span)
    }

    private func startMeasuring() {
        guard !isMeasuring else { return }
        failed = false
        succeeded = false
        measureStart = Date()
        isMeasuring = true
    }

    private func adjustEdge(_ direction: AccessibilityAdjustmentDirection) {
        guard !isMeasuring, !noLaptop else { return }
        if direction == .increment {
            if let edge = desk.settings.edge {
                let next = edge - 2
                desk.setEdge(next <= -97 ? nil : next)
            }
        } else if let edge = desk.settings.edge {
            desk.setEdge(max(-51, edge + 2))
        } else {
            desk.setEdge(-95)
        }
    }

    private var currentK: Double { fieldK(edge: desk.settings.edge) }

    private func applyK(_ value: Double) {
        let k = fieldClamp(value, 16.0 / 65.0, 1)
        if k > 0.94 {
            desk.setEdge(nil)
        } else {
            desk.setEdge(Int((-35 - 65 * k).rounded()))
        }
    }

    // MARK: Words

    private var contentTopFraction: CGFloat {
        noLaptop ? 0.48 : 0.65
    }

    private var noLaptop: Bool {
        desk.settings.computers.isEmpty || (!desk.hasHeardSignal && desk.signal == nil)
    }

    private var readText: String {
        let edge = desk.settings.edge
        if let signal = desk.signal {
            let at = "You’re at −\(abs(signal))."
            if let edge {
                return "\(at) Apps open past −\(abs(edge))."
            }
            return "\(at) Apps open when Bluetooth loses you."
        }
        if let edge {
            return "Apps open past −\(abs(edge))."
        }
        return "Apps open when Bluetooth loses you."
    }

    private var noteText: String {
        if isMeasuring { return "Stay as you are." }
        if failed { return "Your phone couldn’t hear your laptop. Check that Deskmate is open on it." }
        if succeeded { return "Set from where you are now." }
        return "Sit where you work first, then tap."
    }

    // MARK: Field

    private func pole(_ size: CGSize) -> CGPoint {
        CGPoint(x: size.width * 0.5, y: size.height * 0.33)
    }

    private func youPoint(_ size: CGSize) -> CGPoint? {
        guard let signal = desk.signal, !noLaptop else { return nil }
        let pole = pole(size)
        let radius = fieldRingRadius(size: size, k: fieldDistanceUnit(dbm: signal))
        let angle = 1.05
        return CGPoint(
            x: pole.x + CGFloat(cos(angle) * radius),
            y: pole.y + CGFloat(sin(angle) * radius))
    }

    private func fieldConfig(_ size: CGSize) -> FieldNeedleConfig {
        let pole = pole(size)
        let you = youPoint(size)
        var config = FieldNeedleConfig()
        config.pole = pole
        config.you = you
        config.free = !desk.settings.locked
        config.idle = noLaptop
        config.mode = .distance
        config.ringRadius = fieldRingRadius(size: size, k: currentK)
        config.measureProgress = (isMeasuring && !reduceMotion) ? 0 : -1
        config.measureStart =
            (isMeasuring && !reduceMotion) ? measureStart?.timeIntervalSinceReferenceDate : nil
        config.showPole = !noLaptop
        config.poleRadius = 8
        config.showYou = !noLaptop && you != nil
        config.showRing = !noLaptop
        config.showHandle = !noLaptop && !isMeasuring
        config.holeRadius = noLaptop ? 0 : 22
        config.pulseHeld = !noLaptop
        config.near = 0
        return config
    }

    private func markerClearRects(_ size: CGSize) -> [CGRect] {
        guard let you = youPoint(size) else { return [] }
        return [CGRect(x: you.x - 24, y: you.y - 10, width: 48, height: 46)]
    }
}

private struct MeasureButton: View {
    let isMeasuring: Bool
    let start: Date?
    let reduceMotion: Bool
    let action: () -> Void

    var body: some View {
        if isMeasuring, let start {
            TimelineView(.periodic(from: .now, by: 0.25)) { context in
                let elapsed = max(0, context.date.timeIntervalSince(start))
                let remaining = max(0, Int(ceil(10 - elapsed)))
                FieldButton(
                    title: "\(remaining) seconds left", kind: .second, enabled: false,
                    dimWhenDisabled: false, action: {})
            }
        } else {
            FieldButton(title: "Measure my desk", action: action)
        }
    }
}
