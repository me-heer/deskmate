import ManagedSettings
import ManagedSettingsUI
import UIKit

/// The screen iOS shows over a locked app or website. An app may only set its colors, picture and words.
class ShieldConfigurationExtension: ShieldConfigurationDataSource {
    override func configuration(shielding application: Application) -> ShieldConfiguration {
        shield(over: application.localizedDisplayName ?? "this app")
    }

    override func configuration(
        shielding application: Application, in category: ActivityCategory
    ) -> ShieldConfiguration {
        configuration(shielding: application)
    }

    override func configuration(shielding webDomain: WebDomain) -> ShieldConfiguration {
        shield(over: webDomain.domain ?? "this website")
    }

    override func configuration(shielding webDomain: WebDomain, in category: ActivityCategory) -> ShieldConfiguration {
        configuration(shielding: webDomain)
    }

    private func shield(over name: String) -> ShieldConfiguration {
        let ink = UIColor { traits in traits.userInterfaceStyle == .dark ? .white : .black }
        let background = UIColor { traits in traits.userInterfaceStyle == .dark ? .black : .white }
        let icon = UIImage(named: "ShieldIcon") ?? UIImage(contentsOfFile: Bundle.main.path(forResource: "ShieldIcon", ofType: "png") ?? "")
        return ShieldConfiguration(
            backgroundColor: background,
            icon: icon,
            title: .init(text: "Locked", color: ink),
            subtitle: .init(text: "Step away from your desk and \(name) lets go.", color: ink),
            primaryButtonLabel: .init(text: "Close \(name)", color: background),
            primaryButtonBackgroundColor: ink)
    }
}
