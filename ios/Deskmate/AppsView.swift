import FamilyControls
import SwiftUI

/// iOS draws the list of apps, and never tells Deskmate which ones you pick.
struct AppsView: View {
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var chosen = FamilyActivitySelection()

    private var editable: Bool { !desk.settings.locked || desk.listPhaseOpen }

    var body: some View {
        FieldScreen(
            config: { size in
                var config = FieldNeedleConfig()
                config.pole = CGPoint(x: size.width * 0.5, y: size.height * 0.36)
                config.free = !desk.settings.locked
                config.showPole = false
                config.poleRadius = 8
                config.holeRadius = 0
                return config
            },
            allowTouch: false
        ) { size, safe in
            if dynamicTypeSize.isAccessibilitySize {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        header
                            .padding(.horizontal, 24)
                            .padding(.top, safe.top + 10)
                            .fieldClear("apps-top")
                        if editable {
                            picker
                                .frame(height: 430)
                                .padding(.top, 12)
                        } else {
                            chosenList
                                .padding(.horizontal, 24)
                                .padding(.top, 12)
                        }
                        doneButton(safe: safe)
                            .padding(.top, 12)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .scrollIndicators(.hidden)
                .fieldScrollEdgeHidden()
                .frame(width: size.width, height: size.height, alignment: .topLeading)
            } else {
                VStack(alignment: .leading, spacing: 0) {
                    header
                        .padding(.horizontal, 24)
                        .padding(.top, safe.top + 10)
                        .fieldClear("apps-top")
                    if editable {
                        picker
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .padding(.top, 12)
                    } else {
                        ScrollView {
                            chosenList
                                .padding(.horizontal, 24)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .scrollIndicators(.hidden)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .padding(.top, 12)
                    }
                    doneButton(safe: safe)
                        .padding(.top, 10)
                }
                .frame(width: size.width, height: size.height, alignment: .topLeading)
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .onAppear { chosen = desk.settings.apps }
        .onChange(of: editable) { wasEditable, nowEditable in
            if wasEditable && !nowEditable { dismiss() }
        }
    }

    private var picker: some View {
        FamilyActivityPicker(selection: $chosen)
            .onAppear { chosen = desk.settings.apps }
            .onChange(of: chosen) { _, newValue in desk.choose(newValue) }
            .fieldClear("apps-picker")
    }

    private var chosenList: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(desk.settings.apps.categoryTokens), id: \.self) { token in
                Label(token)
                    .labelStyle(FieldTokenLabelStyle())
            }
            ForEach(Array(desk.settings.apps.applicationTokens), id: \.self) { token in
                Label(token)
                    .labelStyle(FieldTokenLabelStyle())
            }
            ForEach(Array(desk.settings.apps.webDomainTokens), id: \.self) { token in
                Label(token)
                    .labelStyle(FieldTokenLabelStyle())
            }
        }
        .fieldClear("apps-list")
    }

    private func doneButton(safe: EdgeInsets) -> some View {
        FieldButton(title: "Done") { dismiss() }
            .padding(.horizontal, 24)
            .padding(.bottom, max(16, safe.bottom + 8))
            .fieldClear("apps-bottom", fullWidthBelow: true)
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Which apps?")
                .font(FieldFont.title())
                .tracking(29 * -0.025)
                .foregroundStyle(FieldColor.ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            if desk.listPhaseOpen {
                Text("For the first day, you can change this list at your desk. After that, only when you step away.")
                    .font(FieldFont.text(17))
                    .foregroundStyle(FieldColor.ink)
                    .lineSpacing(2)
                    .fixedSize(horizontal: false, vertical: true)
            } else if desk.settings.locked {
                Text("Step away from your desk to change this list.")
                    .font(FieldFont.text(17))
                    .foregroundStyle(FieldColor.ink)
                    .lineSpacing(2)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if chosen.applicationTokens.count > Settings.mostApps {
                Text("iOS locks at most \(Settings.mostApps) single apps. Choose a whole category instead.")
                    .font(FieldFont.text(15, relativeTo: .footnote))
                    .foregroundStyle(FieldColor.ink)
                    .lineSpacing(2)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct FieldTokenLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 12) {
            configuration.icon
                .frame(width: 30, height: 30)
            configuration.title
                .font(FieldFont.text(18))
                .foregroundStyle(FieldColor.ink)
        }
        .frame(minHeight: 48, alignment: .leading)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
