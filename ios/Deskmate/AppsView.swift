import FamilyControls
import SwiftUI

/// iOS draws the list of apps, and never tells Deskmate which ones you pick.
struct AppsView: View {
    @Environment(Desk.self) private var desk
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var chosen = FamilyActivitySelection()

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
                        picker
                            .frame(height: 430)
                            .padding(.top, 12)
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
                    picker
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    doneButton(safe: safe)
                        .padding(.top, 10)
                }
                .frame(width: size.width, height: size.height, alignment: .topLeading)
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .onAppear { chosen = desk.settings.apps }
    }

    private var picker: some View {
        FamilyActivityPicker(selection: $chosen)
            .onAppear { chosen = desk.settings.apps }
            .onChange(of: chosen) { _, newValue in desk.choose(newValue) }
            .fieldClear("apps-picker")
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
            if desk.settings.locked {
                Text("You can add apps now. To take one out, leave your desk first.")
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
