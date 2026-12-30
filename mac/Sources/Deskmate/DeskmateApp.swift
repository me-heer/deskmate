import AppKit
import Combine
import CoreText
import DeskmateKit
import ServiceManagement
import SwiftUI

// The command line tools of macOS 27 cannot build `@State`, which became a macro that only Xcode
// ships. This app keeps its state in observable objects instead, so it builds without Xcode.

// MARK: - Field look helpers

enum FieldMac {
    static let lightInk = CGColor(srgbRed: 0, green: 0, blue: 0, alpha: 1)
    static let darkInk = CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 1)

    static let lightLoose: [CGColor] = [
        CGColor(srgbRed: 0x24 / 255, green: 0x40 / 255, blue: 0xF0 / 255, alpha: 1),
        CGColor(srgbRed: 0xFF / 255, green: 0x4D / 255, blue: 0x3D / 255, alpha: 1),
        CGColor(srgbRed: 0xF2 / 255, green: 0xAB / 255, blue: 0x00 / 255, alpha: 1),
        CGColor(srgbRed: 0x0A / 255, green: 0x9A / 255, blue: 0x62 / 255, alpha: 1),
    ]
    static let darkLoose: [CGColor] = [
        CGColor(srgbRed: 0x5B / 255, green: 0x74 / 255, blue: 0xFF / 255, alpha: 1),
        CGColor(srgbRed: 0xFF / 255, green: 0x4D / 255, blue: 0x3D / 255, alpha: 1),
        CGColor(srgbRed: 0xF2 / 255, green: 0xAB / 255, blue: 0x00 / 255, alpha: 1),
        CGColor(srgbRed: 0x0A / 255, green: 0x9A / 255, blue: 0x62 / 255, alpha: 1),
    ]
    static let lightNeedleColors: [CGColor] = [lightInk] + lightLoose
    static let darkNeedleColors: [CGColor] = [darkInk] + darkLoose

    static func registerFonts() {
        if let url = Bundle.main.url(forResource: "FunnelDisplay", withExtension: "ttf", subdirectory: "Fonts") {
            CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
        }
    }

    static func menuImage(active: Bool) -> NSImage? {
        let name = active ? "MenuOn" : "MenuOff"
        let image = NSImage(named: name)
            ?? Bundle.main.url(forResource: name, withExtension: "png").flatMap { NSImage(contentsOf: $0) }
        image?.isTemplate = true
        return image
    }

    static var qrImage: NSImage? {
        NSImage(named: "qr")
            ?? Bundle.main.url(forResource: "qr", withExtension: "png").flatMap { NSImage(contentsOf: $0) }
    }
}

enum FieldFontMac {
    static func headline(_ size: CGFloat) -> Font {
        .custom("FunnelDisplay-Light", size: size)
    }
    static func text(_ size: CGFloat, medium: Bool = false) -> Font {
        .custom(medium ? "FunnelDisplay-Light_Medium" : "FunnelDisplay-Light_Regular", size: size)
    }
}

// MARK: - App

@main
struct DeskmateApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate

    var body: some Scene {
        MenuBarExtra {
            Panel(state: delegate.panelState)
        } label: {
            MenuBarLabel(state: delegate.panelState)
        }
        .menuBarExtraStyle(.window)
    }
}

struct MenuBarLabel: View {
    @ObservedObject var state: PanelState

    var body: some View {
        Group {
            if let image = FieldMac.menuImage(active: state.isOn) {
                Image(nsImage: image).renderingMode(.template)
            } else {
                Image(systemName: "circle")
            }
        }
        .accessibilityLabel(state.headline)
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate, NSWindowDelegate {
    let broadcaster: Broadcaster
    let panelState: PanelState
    private var window: NSWindow?

    override init() {
        let broadcaster = Broadcaster()
        self.broadcaster = broadcaster
        panelState = PanelState(broadcaster: broadcaster)
        super.init()
    }

    func applicationWillFinishLaunching(_ notification: Notification) {
        FieldMac.registerFonts()
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        let defaults = UserDefaults.standard
        if !defaults.bool(forKey: "deskFirstLaunchDone") {
            defaults.set(true, forKey: "deskFirstLaunchDone")
            LoginItem.enableOnFirstLaunch()
            showWindow()
        }
    }

    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows flag: Bool) -> Bool {
        showWindow()
        return false
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { false }

    func windowDidResize(_ notification: Notification) {
        guard let window = notification.object as? NSWindow, window === self.window else { return }
        keepInsideVisibleFrame(window)
    }

    private func showWindow() {
        panelState.refreshLogin()
        if let window {
            if window.isVisible || window.isMiniaturized {
                if window.isMiniaturized { window.deminiaturize(nil) }
                window.makeKeyAndOrderFront(nil)
                NSApp.activate(ignoringOtherApps: true)
                return
            }
            if let hosting = window.contentViewController as? NSHostingController<Panel> {
                window.setContentSize(fittedContentSize(hosting))
            }
            center(window)
            window.makeKeyAndOrderFront(nil)
            NSApp.activate(ignoringOtherApps: true)
            return
        }
        let hosting = NSHostingController(rootView: Panel(state: panelState))
        hosting.sizingOptions = [.preferredContentSize]
        let window = NSWindow(contentViewController: hosting)
        window.title = "Deskmate"
        window.styleMask = [.titled, .closable]
        window.isReleasedWhenClosed = false
        window.delegate = self
        window.setContentSize(fittedContentSize(hosting))
        center(window)
        window.makeKeyAndOrderFront(nil)
        NSApp.activate(ignoringOtherApps: true)
        self.window = window
    }

    /// The hosting controller sizes before the window appears, so measure the panel before
    /// centering it; `window.center()` beforehand only centers the empty 1 x 28 window.
    private func fittedContentSize(_ hosting: NSHostingController<Panel>) -> NSSize {
        let fitted = hosting.sizeThatFits(in: NSSize(width: 320, height: CGFloat.greatestFiniteMagnitude))
        return fitted.width > 0 && fitted.height > 0 ? fitted : hosting.preferredContentSize
    }

    /// Centers in the visible frame, which keeps the window clear of the menu bar and Dock.
    private func center(_ window: NSWindow) {
        guard let screen = screen(for: window) else { return }
        let visible = screen.visibleFrame
        var frame = window.frame
        frame.origin.x = visible.midX - frame.width / 2
        frame.origin.y = visible.midY - frame.height / 2
        frame.origin.x = max(visible.minX, min(frame.origin.x, visible.maxX - frame.width))
        frame.origin.y = max(visible.minY, min(frame.origin.y, visible.maxY - frame.height))
        window.setFrameOrigin(frame.origin)
    }

    /// Moves the window only as far as needed to stay inside the visible frame, keeping its
    /// top left corner in place whenever there is room.
    private func keepInsideVisibleFrame(_ window: NSWindow) {
        guard let screen = screen(for: window) else { return }
        let visible = screen.visibleFrame
        var frame = window.frame
        frame.origin.x = max(visible.minX, min(frame.origin.x, visible.maxX - frame.width))
        frame.origin.y = max(visible.minY, min(frame.origin.y, visible.maxY - frame.height))
        if frame.origin != window.frame.origin {
            window.setFrameOrigin(frame.origin)
        }
    }

    private func screen(for window: NSWindow) -> NSScreen? {
        window.screen ?? NSScreen.main ?? NSScreen.screens.first
    }
}

// MARK: - State

final class PanelState: ObservableObject {
    @Published var status: Broadcaster.Status
    @Published var isEnabled: Bool {
        didSet {
            guard !syncing, let broadcaster, broadcaster.isEnabled != isEnabled else { return }
            broadcaster.isEnabled = isEnabled
        }
    }
    @Published var loginOn: Bool {
        didSet {
            guard !syncing else { return }
            let wanted = loginOn
            LoginItem.set(wanted)
            let actual = LoginItem.isOn
            if actual != wanted {
                syncing = true
                loginOn = actual
                syncing = false
            }
        }
    }
    @Published var showingQR: Bool

    private var broadcaster: Broadcaster?
    private var syncing = false
    private var bag = Set<AnyCancellable>()

    init(
        broadcaster: Broadcaster? = nil,
        status: Broadcaster.Status? = nil,
        isEnabled: Bool? = nil,
        loginOn: Bool? = nil,
        showingQR: Bool = false
    ) {
        self.broadcaster = broadcaster
        self.status = status ?? broadcaster?.status ?? .starting
        self.isEnabled = isEnabled ?? broadcaster?.isEnabled ?? true
        self.loginOn = loginOn ?? LoginItem.isOn
        self.showingQR = showingQR

        if let broadcaster, status == nil {
            broadcaster.$status
                .receive(on: RunLoop.main)
                .sink { [weak self] newValue in
                    guard let self else { return }
                    self.syncing = true
                    self.status = newValue
                    self.syncing = false
                }
                .store(in: &bag)
            broadcaster.$isEnabled
                .receive(on: RunLoop.main)
                .sink { [weak self] newValue in
                    guard let self, self.isEnabled != newValue else { return }
                    self.syncing = true
                    self.isEnabled = newValue
                    self.syncing = false
                }
                .store(in: &bag)
        }
    }

    var isOn: Bool { isEnabled && status == .broadcasting }
    var isOff: Bool { !isEnabled }
    var isProblem: Bool { !isOn && !isOff }

    var headline: String {
        if isOn { return "On" }
        if isOff { return "Off" }
        return "Waiting"
    }

    var bodyText: String {
        if isOn { return "Your phone locks its apps near this computer. You can close this window." }
        if isOff { return "Your phone stays open near this computer." }
        switch status {
        case .starting: return "Waiting for Bluetooth."
        case .paused: return "Your phone unlocks within a minute."
        case .bluetoothOff: return "Turn on Bluetooth on this Mac to lock your phone."
        case .notAllowed: return "Allow Deskmate under Privacy & Security, Bluetooth."
        case .failed: return "Bluetooth refused the broadcast. Quit Deskmate and open it again."
        case .broadcasting: return ""
        }
    }

    var freeNeedles: Bool { isOff }
    var idleNeedles: Bool { isProblem }
    var showsBluetoothSettings: Bool { isProblem && status == .notAllowed }

    func refreshLogin() {
        let actual = LoginItem.isOn
        guard actual != loginOn else { return }
        syncing = true
        loginOn = actual
        syncing = false
    }
}

// MARK: - Panel

struct Panel: View {
    @ObservedObject var state: PanelState
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var ink: Color { scheme == .dark ? .white : .black }
    private var background: Color { scheme == .dark ? .black : .white }

    var body: some View {
        VStack(spacing: 0) {
            ZStack {
                if state.showingQR {
                    qrView
                } else {
                    FieldNeedlesView(
                        free: state.freeNeedles,
                        idle: state.idleNeedles,
                        reducedMotion: reduceMotion
                    )
                    .accessibilityHidden(true)
                }
            }
            .frame(width: 320, height: 200)

            VStack(alignment: .leading, spacing: 0) {
                Text(state.headline)
                    .font(FieldFontMac.headline(64))
                    .tracking(64 * -0.04)
                    .foregroundStyle(ink)
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                    .fixedSize(horizontal: false, vertical: true)
                    .contentTransition(.opacity)
                    .accessibilityAddTraits(.isHeader)
                Text(state.bodyText)
                    .font(FieldFontMac.text(17))
                    .foregroundStyle(ink)
                    .lineSpacing(3)
                    .fixedSize(horizontal: false, vertical: true)
                    .contentTransition(.opacity)
                    .padding(.top, 6)
                if state.showsBluetoothSettings {
                    MacTextButton(title: "Open Bluetooth settings") {
                        NSWorkspace.shared.open(
                            URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Bluetooth")!)
                    }
                    .padding(.top, 2)
                }
                VStack(spacing: 0) {
                    Toggle("Lock my phone here", isOn: $state.isEnabled)
                        .toggleStyle(FieldSwitchToggleStyle())
                    Toggle("Open at login", isOn: $state.loginOn)
                        .toggleStyle(FieldSwitchToggleStyle())
                }
                .padding(.top, 14)
                VStack(alignment: .leading, spacing: 0) {
                    MacTextButton(title: "Quit Deskmate") { NSApp.terminate(nil) }
                    MacTextButton(title: "Get the phone app") { state.showingQR.toggle() }
                }
                .padding(.top, 4)
            }
            .padding(.horizontal, 24)
            .padding(.top, 6)
            .padding(.bottom, 14)
            .frame(width: 320, alignment: .leading)
            .animation(
                reduceMotion ? .easeInOut(duration: 0.3) : .easeInOut(duration: 0.55),
                value: state.headline)
            .animation(
                reduceMotion ? .easeInOut(duration: 0.3) : .easeInOut(duration: 0.55),
                value: state.bodyText)
        }
        .background(background)
        .frame(width: 320)
    }

    private var qrView: some View {
        ZStack {
            background
            if let image = FieldMac.qrImage {
                ZStack {
                    Color.white
                    Image(nsImage: image)
                        .interpolation(.none)
                        .resizable()
                        .frame(width: 168, height: 168)
                        .accessibilityLabel("QR code to get Deskmate for your phone")
                }
                .frame(width: 176, height: 176)
            }
        }
        .frame(width: 320, height: 200)
    }
}

struct MacTextButton: View {
    let title: String
    let action: () -> Void
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Button(action: action) {
            Text(title)
                .font(FieldFontMac.text(17))
                .foregroundStyle(scheme == .dark ? .white : .black)
                .frame(minHeight: 44, alignment: .leading)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

struct FieldSwitchToggleStyle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        Button {
            configuration.isOn.toggle()
        } label: {
            FieldSwitchRow(label: configuration.label, isOn: configuration.isOn)
        }
        .buttonStyle(.plain)
        .accessibilityRepresentation {
            Toggle(isOn: configuration.$isOn) { configuration.label }
                .toggleStyle(.switch)
        }
    }
}

struct FieldSwitchRow<Label: View>: View {
    let label: Label
    let isOn: Bool
    @Environment(\.colorScheme) private var scheme

    private var ink: Color { scheme == .dark ? .white : .black }
    private var background: Color { scheme == .dark ? .black : .white }

    var body: some View {
        HStack(spacing: 12) {
            label
                .font(FieldFontMac.text(18))
                .foregroundStyle(ink)
            Spacer(minLength: 8)
            Capsule()
                .fill(isOn ? ink : Color.clear)
                .overlay(Capsule().strokeBorder(ink, lineWidth: isOn ? 0 : 2))
                .frame(width: 46, height: 28)
                .overlay(alignment: isOn ? .trailing : .leading) {
                    Circle()
                        .fill(isOn ? background : ink)
                        .frame(width: 18, height: 18)
                        .padding(5)
                }
        }
        .frame(minHeight: 48)
        .contentShape(Rectangle())
    }
}

// MARK: - Open at login

enum LoginItem {
    private static let agentLabel = "in.mihirj.deskmate"

    private static var agentURL: URL {
        FileManager.default.homeDirectoryForCurrentUser
            .appendingPathComponent("Library/LaunchAgents/\(agentLabel).plist")
    }

    private static var serviceOn: Bool {
        let status = SMAppService.mainApp.status
        return status == .enabled || status == .requiresApproval
    }

    private static var agentOn: Bool {
        FileManager.default.fileExists(atPath: agentURL.path)
    }

    static var isOn: Bool { serviceOn || agentOn }

    static func set(_ on: Bool) {
        guard on != isOn else { return }
        if on {
            if !serviceOn {
                do {
                    try SMAppService.mainApp.register()
                } catch {
                    writeAgent()
                }
            }
            if serviceOn, agentOn { try? FileManager.default.removeItem(at: agentURL) }
        } else {
            if serviceOn { try? SMAppService.mainApp.unregister() }
            if agentOn { try? FileManager.default.removeItem(at: agentURL) }
        }
    }

    static func enableOnFirstLaunch() {
        if !isOn { set(true) }
    }

    /// Some Macs refuse the background-task record for an ad-hoc build. A plain login agent
    /// starts the same app at login, and turning the switch off removes it again.
    private static func writeAgent() {
        let directory = agentURL.deletingLastPathComponent()
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let executable = Bundle.main.executablePath ?? CommandLine.arguments.first ?? ""
        let plist: [String: Any] = [
            "Label": agentLabel,
            "ProgramArguments": [executable],
            "RunAtLoad": true,
            "ProcessType": "Interactive",
        ]
        guard let data = try? PropertyListSerialization.data(fromPropertyList: plist, format: .xml, options: 0)
        else { return }
        try? data.write(to: agentURL, options: .atomic)
    }
}
