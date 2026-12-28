import SwiftUI

/// The linked computers, and the ones nearby that could be. Searches while it is on screen.
struct ComputersView: View {
    @Environment(Desk.self) private var desk
    @Environment(\.scenePhase) private var phase
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        FieldScreen(
            config: { size in
                var config = FieldNeedleConfig()
                config.pole = CGPoint(x: size.width * 0.5, y: size.height * 0.34)
                config.free = !desk.settings.locked
                config.showPole = false
                config.poleRadius = 8
                config.holeRadius = 0
                return config
            },
            allowTouch: false
        ) { size, safe in
            VStack(alignment: .leading, spacing: 0) {
                header
                    .padding(.horizontal, 24)
                    .padding(.top, safe.top + 10)
                    .fieldClear("laptops-top")
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        ForEach(desk.settings.computers) { computer in
                            FieldCheckRow(
                                title: computer.name,
                                on: true,
                                enabled: !desk.settings.locked
                            ) {
                                if !desk.settings.locked { desk.unlink(computer) }
                            }
                        }
                        ForEach(new) { computer in
                            FieldCheckRow(title: computer.name, on: false, enabled: true) {
                                desk.link(computer)
                            }
                        }
                        if new.isEmpty {
                            Text(searching)
                                .font(FieldFont.text(17))
                                .foregroundStyle(FieldColor.ink)
                                .padding(.vertical, 10)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        Text("Deskmate 3 or later has to be open on the computer. iOS lets an app recognize no other computers.")
                            .font(FieldFont.text(15, relativeTo: .footnote))
                            .foregroundStyle(FieldColor.ink)
                            .lineSpacing(2)
                            .fixedSize(horizontal: false, vertical: true)
                            .padding(.top, 12)
                            .padding(.bottom, 12)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 24)
                    .fieldClear("laptops-list")
                }
                .scrollIndicators(.hidden)
                .scrollBounceBehavior(.basedOnSize)
                FieldButton(title: "Done") { dismiss() }
                    .padding(.horizontal, 24)
                    .padding(.bottom, max(16, safe.bottom + 8))
                    .fieldClear("laptops-bottom", fullWidthBelow: true)
            }
            .frame(width: size.width, height: size.height, alignment: .topLeading)
        }
        .toolbar(.hidden, for: .navigationBar)
        // In the background only the search for linked computers finds anything.
        .onChange(of: phase, initial: true) { _, newPhase in
            desk.isSearching = newPhase == .active
        }
        .onDisappear { desk.isSearching = false }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Which laptop?")
                .font(FieldFont.title())
                .tracking(29 * -0.025)
                .foregroundStyle(FieldColor.ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            if desk.settings.locked, !desk.settings.computers.isEmpty {
                Text("You can unlink a computer after you leave your desk.")
                    .font(FieldFont.text(17))
                    .foregroundStyle(FieldColor.ink)
                    .lineSpacing(2)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var new: [Computer] {
        let linkedIDs = Set(desk.settings.computers.map(\.id))
        return desk.nearby
            .filter { !linkedIDs.contains($0.id) }
            .sorted {
                (desk.signal(for: $0) ?? Int.min) > (desk.signal(for: $1) ?? Int.min)
            }
    }

    private var searching: String {
        switch desk.radioState {
        case .off: "Turn on Bluetooth to find your computer."
        case .notAllowed: "Allow Bluetooth for Deskmate in Settings."
        case .on, .starting: "Looking for computers…"
        }
    }
}
