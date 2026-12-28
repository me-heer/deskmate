import SwiftUI

@main
struct DeskmateApp: App {
    // Not @State, which would wait for a window. iOS also launches the app in the background, and the
    // desk has to listen then.
    private let desk = Desk()

    var body: some Scene {
        WindowGroup {
            Group {
                if desk.settings.isSetUp { HomeView() } else { SetupView() }
            }
            .environment(desk)
        }
    }
}
