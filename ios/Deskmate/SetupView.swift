import CoreBluetooth
import SwiftUI

/// The few things Deskmate needs before it can lock anything. Steps already done are skipped.
struct SetupView: View {
    private enum Step { case bluetooth, screenTime, laptop }

    @Environment(Desk.self) private var desk
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    @State private var showPicker = false
    @State private var pickerShown = false
    @State private var selectedNearbyID: String?

    private let releasesURL = URL(string: "https://github.com/me-heer/deskmate/releases/latest")!

    var body: some View {
        FieldScreen(
            config: { size in fieldConfig(size) }
        ) { size, safe in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    topBlock(width: max(0, size.width - 94))
                    Spacer(minLength: 24)
                    bottomBlock
                        .fieldClear("setup-bottom", fullWidthBelow: true)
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
            .frame(width: size.width, height: size.height, alignment: .topLeading)
        }
        .fullScreenCover(isPresented: $showPicker) {
            AppsView()
                .environment(desk)
        }
        .onAppear {
            setupChanged()
        }
        .onChange(of: desk.radioState) { _, _ in setupChanged() }
        .onChange(of: desk.mayLock) { _, _ in setupChanged() }
        .onChange(of: desk.settings.appCount) { _, _ in setupChanged() }
        .onChange(of: desk.settings.computers) { _, _ in setupChanged() }
        .onChange(of: desk.nearby) { _, _ in setupChanged() }
        .onChange(of: showPicker) { _, showing in
            if !showing { setupChanged() }
        }
        .onChange(of: scenePhase) { _, newPhase in
            if newPhase == .active { setupChanged() }
        }
        .onDisappear {
            desk.isSearching = false
        }
    }

    // MARK: Steps

    private var bluetoothDone: Bool {
        if desk.radioState == .on { return true }
        #if targetEnvironment(simulator)
            return UserDefaults.standard.bool(forKey: "setupBluetoothStarted") && desk.radioState == .starting
        #else
            return CBCentralManager.authorization == .allowedAlways && desk.radioState == .starting
        #endif
    }

    private var step: Step {
        if !bluetoothDone { return .bluetooth }
        if !desk.mayLock { return .screenTime }
        return .laptop
    }

    private var found: Bool {
        !desk.nearby.isEmpty || !desk.settings.computers.isEmpty
    }

    private var sortedNearby: [Computer] {
        desk.nearby.sorted {
            (desk.signal(for: $0) ?? Int.min) > (desk.signal(for: $1) ?? Int.min)
        }
    }

    private var selectedComputer: Computer? {
        let list = sortedNearby
        if let id = selectedNearbyID, let match = list.first(where: { $0.id == id }) {
            return match
        }
        return list.first
    }

    private func setupChanged() {
        if bluetoothDone && !desk.isSearching && scenePhase == .active {
            desk.isSearching = true
        }
        guard bluetoothDone, desk.mayLock, scenePhase == .active else { return }
        if desk.settings.appCount == 0, !pickerShown, !showPicker {
            pickerShown = true
            showPicker = true
            return
        }
        guard !showPicker else { return }
        let appsStepDone = desk.settings.appCount > 0 || pickerShown
        if appsStepDone, !desk.settings.computers.isEmpty, !desk.settings.isSetUp {
            desk.isSearching = false
            desk.finishSetup()
        }
    }

    // MARK: Content

    private func topBlock(width: CGFloat) -> some View {
        let title: String
        let body: String
        var second: String? = nil
        switch step {
        case .bluetooth:
            title = "Hello"
            body = "At your desk, your phone locks the apps that distract you. Walk away and they open."
            second = "It needs Bluetooth to notice your laptop."
        case .screenTime:
            title = "Allow"
            body = "Screen Time lets Deskmate lock apps. It can’t see what you do in them."
            second = desk.refusal
        case .laptop:
            title = "Laptop"
            body = found ? "Is this the one on your desk?" : "Open Deskmate on your laptop. Your phone finds it by itself."
        }
        return VStack(alignment: .leading, spacing: 0) {
            Text(title)
                .font(FieldFont.headline(88))
                .tracking(88 * -0.04)
                .foregroundStyle(FieldColor.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.25)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: width, alignment: .leading)
                .contentTransition(.opacity)
                .accessibilityAddTraits(.isHeader)
                .fieldClear("setup-headline")
            Text(body)
                .font(FieldFont.text(17))
                .foregroundStyle(FieldColor.ink)
                .lineSpacing(3)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: 289, alignment: .leading)
                .padding(.top, 12)
                .contentTransition(.opacity)
                .fieldClear("setup-body")
            if let second, !second.isEmpty {
                Text(second)
                    .font(FieldFont.text(17))
                    .foregroundStyle(FieldColor.ink)
                    .lineSpacing(3)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: 289, alignment: .leading)
                    .padding(.top, 8)
                    .contentTransition(.opacity)
                    .fieldClear("setup-second")
            }
        }
        .animation(.easeInOut(duration: 0.3), value: step)
        .onChange(of: title) { _, newValue in
            UIAccessibility.post(notification: .announcement, argument: newValue)
        }
    }

    @ViewBuilder
    private var bottomBlock: some View {
        switch step {
        case .bluetooth:
            FieldButton(title: "Allow Bluetooth") { allowBluetooth() }
        case .screenTime:
            FieldButton(title: "Allow Screen Time") {
                Task {
                    await desk.askToLock()
                    setupChanged()
                }
            }
        case .laptop:
            laptopBlock
        }
    }

    @ViewBuilder
    private var laptopBlock: some View {
        let list = sortedNearby
        if list.isEmpty {
            FieldButton(title: "Get Deskmate for your laptop") {
                openURL(releasesURL)
            }
        } else if list.count == 1, let computer = list.first {
            VStack(alignment: .leading, spacing: 14) {
                HStack(spacing: 12) {
                    Text(computer.name)
                        .font(FieldFont.text(18))
                        .foregroundStyle(FieldColor.ink)
                    Spacer(minLength: 8)
                    FieldCheckbox(on: true)
                }
                .frame(minHeight: 58)
                .accessibilityElement(children: .combine)
                FieldButton(title: "This is my desk") { link(computer) }
            }
        } else {
            VStack(alignment: .leading, spacing: 14) {
                VStack(spacing: 0) {
                    ForEach(list) { computer in
                        FieldCheckRow(
                            title: computer.name,
                            on: selectedComputer?.id == computer.id,
                            enabled: true
                        ) {
                            selectedNearbyID = computer.id
                        }
                    }
                }
                FieldButton(title: "This is my desk") {
                    if let computer = selectedComputer { link(computer) }
                }
            }
        }
    }

    private func allowBluetooth() {
        #if targetEnvironment(simulator)
            UserDefaults.standard.set(true, forKey: "setupBluetoothStarted")
        #endif
        switch CBCentralManager.authorization {
        case .notDetermined:
            desk.isSearching = true
            setupChanged()
        case .allowedAlways:
            if desk.radioState == .off || desk.radioState == .notAllowed {
                openSettings()
            } else {
                desk.isSearching = true
                setupChanged()
            }
        default:
            openSettings()
        }
    }

    private func openSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        openURL(url)
    }

    private func link(_ computer: Computer) {
        desk.link(computer)
        desk.isSearching = false
        desk.finishSetup()
    }

    // MARK: Field

    private func pole(_ size: CGSize) -> CGPoint {
        CGPoint(x: size.width * 0.5, y: size.height * 0.52)
    }

    private func fieldConfig(_ size: CGSize) -> FieldNeedleConfig {
        var config = FieldNeedleConfig()
        config.pole = pole(size)
        config.you = nil
        config.free = false
        config.idle = !found
        config.near = 0
        config.mode = .field
        config.holeRadius = found ? 26 : 0
        config.pulseHeld = false
        config.showPole = found && !dynamicTypeSize.isAccessibilitySize
        config.poleRadius = 8
        config.showYou = false
        config.showRing = false
        config.showHandle = false
        return config
    }
}
