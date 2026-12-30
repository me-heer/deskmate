import SwiftUI

private enum HomeRoute: Hashable {
    case apps
    case distance
    case computers
}

/// Whether the apps are locked, and the way to everything you can change.
struct HomeView: View {
    @Environment(Desk.self) private var desk
    @Environment(\.openURL) private var openURL
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var path: [HomeRoute] = []

    var body: some View {
        NavigationStack(path: $path) {
            home
                .navigationDestination(for: HomeRoute.self) { route in
                    switch route {
                    case .apps: AppsView()
                    case .distance: DistanceView()
                    case .computers: ComputersView()
                    }
                }
                .toolbar(.hidden, for: .navigationBar)
        }
    }

    private var home: some View {
        FieldScreen(
            config: { size in fieldConfig(size) },
            extraClearRects: { size in markerClearRects(size) }
        ) { size, safe in
            let pole = pole(size)
            let you = youPoint(size)
            ZStack(alignment: .topLeading) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        FieldHeadlineBlock(
                            headline: headline,
                            bodyText: bodyText,
                            width: max(0, size.width - 94)
                        )
                        Spacer(minLength: 24)
                        bottomBlock
                            .fieldClear("home-bottom", fullWidthBelow: true)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .frame(
                        minHeight: max(0, size.height - safe.top - safe.bottom - 26),
                        alignment: .top)
                    .padding(.top, safe.top + 10)
                    .padding(.leading, 24)
                    .padding(.trailing, 24)
                    .padding(.bottom, max(16, safe.bottom + 8))
                }
                .scrollIndicators(.hidden)
                .scrollBounceBehavior(.basedOnSize)
                .fieldScrollEdgeHidden()

                if !bluetoothOff && !isStopped && !dynamicTypeSize.isAccessibilitySize {
                    markerLabels(pole: pole, you: you, size: size)
                }
            }
            .frame(width: size.width, height: size.height, alignment: .topLeading)
        }
        .onDisappear { desk.showAllSet = false }
    }

    // MARK: State

    private var bluetoothOff: Bool {
        desk.radioState == .off || desk.radioState == .notAllowed
    }

    private var locked: Bool { desk.settings.locked }
    private var noApps: Bool { desk.settings.appCount == 0 }
    private var lockedAfterPhase: Bool { locked && !desk.listPhaseOpen }

    private var signalStatus: HomeSignalStatus {
        HomeSignal.status(
            bluetoothOn: !bluetoothOff,
            locked: locked,
            computers: desk.settings.computers,
            stoppedComputerIDs: desk.stoppedComputers,
            notHeard: desk.notHeard)
    }

    private var isStopped: Bool {
        if case .stopped = signalStatus { return true }
        return false
    }

    private var headline: String {
        if bluetoothOff { return "Off" }
        if locked { return "Near" }
        if noApps { return "Away" }
        if isStopped { return HomeSignal.noSignal }
        return "Away"
    }

    private var bodyText: String {
        if bluetoothOff {
            return locked
                ? "Turn on Bluetooth so your phone knows when you leave."
                : "Turn on Bluetooth so your phone notices your desk."
        }
        if noApps {
            return lockedAfterPhase
                ? "Step away from your desk to choose apps."
                : "Choose the apps that pull you away from your work."
        }
        if let message = HomeSignal.message(for: signalStatus) {
            return message
        }
        if desk.showAllSet {
            return "All set. You can close Deskmate now."
        }
        return locked
            ? "Your apps are locked. Step away and they let go."
            : "Your apps are open. Come back and they lock."
    }

    private var appCountText: String {
        "\(desk.settings.appCount)"
    }

    private var laptopText: String {
        if signalStatus != .none { return HomeSignal.noSignal }
        let computers = desk.settings.computers
        if computers.isEmpty { return "Choose" }
        if computers.count == 1 { return computers[0].name }
        return "\(computers.count) laptops"
    }

    private var bottomBlock: some View {
        VStack(alignment: .leading, spacing: 14) {
            if bluetoothOff {
                FieldButton(title: "Turn on Bluetooth") { openBluetoothSettings() }
            } else if noApps && !lockedAfterPhase {
                FieldButton(title: "Choose apps") { path.append(.apps) }
            }
            VStack(spacing: 0) {
                NavigationLink(value: HomeRoute.apps) {
                    FieldSettingRow(label: "Apps", value: noApps ? "Choose" : appCountText)
                }
                .buttonStyle(.plain)
                NavigationLink(value: HomeRoute.distance) {
                    FieldSettingRow(
                        label: "Reach",
                        value: fieldReachLabel(
                            edge: desk.settings.edge, room: desk.settings.roomReach == true))
                }
                .buttonStyle(.plain)
                NavigationLink(value: HomeRoute.computers) {
                    FieldSettingRow(label: "Laptop", value: laptopText)
                }
                .buttonStyle(.plain)
            }
        }
    }

    // MARK: Field

    private func pole(_ size: CGSize) -> CGPoint {
        HomeMarker.pole(in: size)
    }

    private func youPoint(_ size: CGSize) -> CGPoint? {
        HomeMarker.youPoint(in: size, dbm: desk.signal, dynamicTypeSize: dynamicTypeSize)
    }

    private func fieldConfig(_ size: CGSize) -> FieldNeedleConfig {
        let pole = pole(size)
        let you = youPoint(size)
        let d = fieldDistanceUnit(dbm: desk.signal)
        let k = fieldK(edge: desk.settings.edge)
        let near =
            (locked && desk.radioState == .on && !bluetoothOff && desk.signal != nil)
            ? fieldSmooth(k - 0.16, k, d) : 0

        let compact = dynamicTypeSize.isAccessibilitySize
        let stopped = isStopped
        var config = FieldNeedleConfig()
        config.pole = pole
        config.you = you
        config.free = !locked
        config.idle = bluetoothOff || stopped
        config.near = near
        config.mode = .field
        config.holeRadius = 0
        config.pulseHeld = false
        config.showPole = !bluetoothOff && !stopped && !compact
        config.poleRadius = 8
        config.showYou =
            !bluetoothOff && !stopped && !compact && you != nil && you!.x >= -20 && you!.x <= size.width + 20
        config.showRing = false
        config.showHandle = false
        return config
    }

    private func markerClearRects(_ size: CGSize) -> [CGRect] {
        guard !bluetoothOff, !isStopped, !dynamicTypeSize.isAccessibilitySize else { return [] }
        var rects: [CGRect] = []
        let pole = pole(size)
        rects.append(CGRect(x: pole.x - 26, y: pole.y - 10, width: 52, height: 40))
        if let you = youPoint(size), you.x >= -20, you.x <= size.width + 20 {
            rects.append(CGRect(x: you.x - 26, y: you.y - 10, width: 52, height: 40))
        }
        return rects
    }

    private func markerLabels(pole: CGPoint, you: CGPoint?, size: CGSize) -> some View {
        ZStack {
            Text(HomeMarker.laptopText)
                .font(FieldFont.text(15, medium: true, relativeTo: .footnote))
                .foregroundStyle(FieldColor.ink)
                .fixedSize()
                .position(x: pole.x, y: pole.y + 26)
                .accessibilityElement(children: .ignore)
                .accessibilityHidden(true)
            if let you, you.x >= -20, you.x <= size.width + 20 {
                Text(HomeMarker.youText)
                    .font(FieldFont.text(15, medium: true, relativeTo: .footnote))
                    .foregroundStyle(FieldColor.ink)
                    .fixedSize()
                    .position(x: you.x, y: you.y + 26)
                    .accessibilityElement(children: .ignore)
                    .accessibilityHidden(true)
            }
        }
        .accessibilityHidden(true)
    }

    private func openBluetoothSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        openURL(url)
    }
}
