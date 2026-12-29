import SwiftUI

/// Sets how weak the signal may get before the apps open.
struct DistanceView: View {
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase

    private enum MeasureKind: Hashable { case desk, room }
    private enum Outcome: Equatable { case deskSuccess, roomSuccess, failed }

    @State private var measuring: MeasureKind?
    @State private var measureStart: Date?
    @State private var outcome: Outcome?
    @State private var dragAnchorK: Double?
    @State private var dragAnchorDistance: Double = 0

    private var isMeasuring: Bool { measuring != nil }

    private let releasesURL = URL(string: "https://github.com/me-heer/deskmate/releases/latest")!

    var body: some View {
        FieldScreen(
            config: { size in fieldConfig(size) },
            extraClearRects: { size in markerClearRects(size) + panelClearRects(size) },
            allowTouch: false
        ) { size, safe in
            let panelTop = size.height * contentTopFraction(size.height)
            ZStack(alignment: .topLeading) {
                ScrollViewReader { proxy in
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
                        .padding(.bottom, max(16, safe.bottom + 8))
                    }
                    .scrollIndicators(.hidden)
                    .scrollBounceBehavior(.basedOnSize)
                    .frame(
                        width: size.width, height: max(0, size.height - panelTop),
                        alignment: .topLeading
                    )
                    .offset(y: panelTop)
                    .onChange(of: measuring) { _, kind in
                        guard kind == .room else { return }
                        DispatchQueue.main.async {
                            withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.2)) {
                                proxy.scrollTo("room-measure", anchor: .center)
                            }
                        }
                    }
                    .onChange(of: outcome) { _, result in
                        guard result != nil else { return }
                        DispatchQueue.main.async {
                            withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.2)) {
                                proxy.scrollTo("distance-note", anchor: .top)
                            }
                        }
                    }
                }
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
        .task(id: measuring) {
            guard let kind = measuring, let started = measureStart else { return }
            let ok = kind == .desk ? await desk.measureDesk() : await desk.measureRoom()
            guard !Task.isCancelled, measuring == kind, measureStart == started else { return }
            measuring = nil
            measureStart = nil
            outcome = ok ? (kind == .desk ? .deskSuccess : .roomSuccess) : .failed
        }
        .onChange(of: scenePhase) { _, phase in
            if phase != .active || measuring != nil { cancelMeasurement() }
        }
        .onDisappear { cancelMeasurement() }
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
                .padding(.top, 2)
            Text(readText)
                .font(FieldFont.text(17))
                .foregroundStyle(FieldColor.ink)
                .lineSpacing(3)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 2)
            HStack(spacing: 10) {
                MeasureButton(
                    title: "Measure my desk",
                    kind: .main,
                    start: measuring == .desk ? measureStart : nil,
                    duration: 10,
                    enabled: measuring == nil
                ) {
                    startMeasuring(.desk)
                }
                .frame(maxWidth: .infinity)
                FieldButton(title: "Done", kind: .second, fullWidth: false) { dismiss() }
            }
            .padding(.top, 8)
            Text(noteText)
                .font(FieldFont.text(15, relativeTo: .footnote))
                .foregroundStyle(FieldColor.ink)
                .lineSpacing(2)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 4)
                .id("distance-note")
            VStack(alignment: .leading, spacing: 0) {
                Text("Want your apps locked in the whole room? Walk around it once.")
                    .font(FieldFont.text(17))
                    .foregroundStyle(FieldColor.ink)
                    .lineSpacing(3)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 6)
                MeasureButton(
                    title: "Measure my room",
                    kind: .second,
                    start: measuring == .room ? measureStart : nil,
                    duration: 30,
                    enabled: measuring == nil
                ) {
                    startMeasuring(.room)
                }
                .padding(.top, 4)
                .id("room-measure")
            }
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
            .frame(width: size.width, height: size.height * contentTopFraction(size.height))
            .gesture(
                DragGesture(minimumDistance: 0, coordinateSpace: .named("field"))
                    .onChanged { value in handleDrag(value.location, size: size) }
                    .onEnded { _ in dragAnchorK = nil }
            )
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Where apps open")
            .accessibilityValue(
                fieldReachLabel(edge: desk.settings.edge, room: desk.settings.roomReach == true))
            .accessibilityAdjustableAction { direction in adjustEdge(direction) }
            .accessibilityHidden(isMeasuring)
    }

    private func handleDrag(_ location: CGPoint, size: CGSize) {
        guard measuring == nil, !noLaptop else { return }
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

    private func startMeasuring(_ kind: MeasureKind) {
        guard measuring == nil else { return }
        outcome = nil
        measureStart = Date()
        measuring = kind
    }

    private func cancelMeasurement() {
        guard measuring != nil else { return }
        desk.cancelMeasurements()
        measuring = nil
        measureStart = nil
        outcome = nil
    }

    private func adjustEdge(_ direction: AccessibilityAdjustmentDirection) {
        guard measuring == nil, !noLaptop else { return }
        outcome = nil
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
        outcome = nil
        let k = fieldClamp(value, 16.0 / 65.0, 1)
        if k > 0.94 {
            desk.setEdge(nil)
        } else {
            desk.setEdge(Int((-35 - 65 * k).rounded()))
        }
    }

    // MARK: Words

    private func contentTopFraction(_ height: CGFloat) -> CGFloat {
        if noLaptop { return height < 700 ? 0.44 : 0.48 }
        if height < 700 { return 0.61 }
        if height < 840 { return 0.55 }
        return 0.56
    }

    private var noLaptop: Bool {
        desk.settings.computers.isEmpty || (!desk.hasHeardSignal && desk.signal == nil)
    }

    private var readText: String {
        if let signal = desk.signal {
            let at = "You’re at −\(abs(signal))."
            if let opensBelow = desk.settings.opensBelow {
                return "\(at) Apps open past −\(abs(opensBelow))."
            }
            return "\(at) Apps open when Bluetooth loses you."
        }
        if let opensBelow = desk.settings.opensBelow {
            return "Apps open past −\(abs(opensBelow))."
        }
        return "Apps open when Bluetooth loses you."
    }

    private var noteText: String {
        if measuring == .desk { return "Stay as you are." }
        if measuring == .room { return "Walk along the walls and pause in the corners." }
        switch outcome {
        case .failed:
            return "Your phone couldn’t hear your laptop. Check that Deskmate is open on it."
        case .deskSuccess:
            return "Set from where you are now."
        case .roomSuccess:
            return "Set for the whole room."
        case nil:
            return "Sit where you work first, then tap."
        }
    }

    // MARK: Field

    private func pole(_ size: CGSize) -> CGPoint {
        CGPoint(x: size.width * 0.5, y: size.height * 0.30)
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
        config.measureDuration = measuring == .room ? 30 : 10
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

    private func panelClearRects(_ size: CGSize) -> [CGRect] {
        let top = size.height * contentTopFraction(size.height)
        return [CGRect(x: -99, y: top, width: size.width + 198, height: size.height - top + 99)]
    }
}

private struct MeasureButton: View {
    let title: String
    let kind: FieldButton.Kind
    let start: Date?
    let duration: TimeInterval
    let enabled: Bool
    let action: () -> Void

    var body: some View {
        if let start {
            TimelineView(.periodic(from: .now, by: 0.25)) { context in
                let elapsed = max(0, context.date.timeIntervalSince(start))
                let remaining = max(0, Int(ceil(duration - elapsed)))
                FieldButton(
                    title: "\(remaining) seconds left", kind: .second, enabled: false,
                    dimWhenDisabled: false, action: {})
            }
        } else {
            FieldButton(title: title, kind: kind, enabled: enabled, action: action)
        }
    }
}
