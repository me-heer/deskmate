import CoreGraphics
import SwiftUI
import UIKit

/// Where the laptop and phone dots sit on Home.
enum HomeMarker {
    static let laptopText = "Laptop"
    static let youText = "You"
    static let labelGap: CGFloat = 10
    private static let poleXFraction: CGFloat = 0.24
    private static let poleYFraction: CGFloat = 0.53
    private static let labelSize: CGFloat = 15

    static func pole(in size: CGSize) -> CGPoint {
        CGPoint(x: size.width * poleXFraction, y: size.height * poleYFraction)
    }

    /// The phone's position before stopping beside the laptop label. Unchanged from the original
    /// range mapping.
    static func rawYouX(width: CGFloat, dbm: Int) -> CGFloat {
        let d = fieldDistanceUnit(dbm: dbm)
        return width * (0.24 + d + (d > 0.5 ? (d - 0.5) * 0.9 : 0))
    }

    /// The distance between the two label centres where the labels are exactly `labelGap` apart.
    static func stopX(width: CGFloat, dynamicTypeSize: DynamicTypeSize) -> CGFloat {
        let poleX = width * poleXFraction
        let laptop = labelWidth(laptopText, dynamicTypeSize: dynamicTypeSize)
        let you = labelWidth(youText, dynamicTypeSize: dynamicTypeSize)
        return poleX + laptop / 2 + labelGap + you / 2
    }

    static func youX(width: CGFloat, dbm: Int, dynamicTypeSize: DynamicTypeSize) -> CGFloat {
        max(
            rawYouX(width: width, dbm: dbm),
            stopX(width: width, dynamicTypeSize: dynamicTypeSize))
    }

    static func youPoint(
        in size: CGSize, dbm: Int?, dynamicTypeSize: DynamicTypeSize
    ) -> CGPoint? {
        guard let dbm else { return nil }
        return CGPoint(
            x: youX(width: size.width, dbm: dbm, dynamicTypeSize: dynamicTypeSize),
            y: size.height * poleYFraction)
    }

    /// The rendered label width in the app's Funnel Display font at the current text size.
    static func labelWidth(_ text: String, dynamicTypeSize: DynamicTypeSize) -> CGFloat {
        let base =
            UIFont(name: FieldFont.mediumName, size: labelSize)
            ?? UIFont.systemFont(ofSize: labelSize, weight: .medium)
        let metrics = UIFontMetrics(forTextStyle: .footnote)
        let traits = UITraitCollection(
            preferredContentSizeCategory: contentSizeCategory(for: dynamicTypeSize))
        let font = metrics.scaledFont(for: base, compatibleWith: traits)
        let width = (text as NSString).size(withAttributes: [.font: font]).width
        return ceil(width)
    }

    private static func contentSizeCategory(for size: DynamicTypeSize) -> UIContentSizeCategory {
        switch size {
        case .xSmall: .extraSmall
        case .small: .small
        case .medium: .medium
        case .large: .large
        case .xLarge: .extraLarge
        case .xxLarge: .extraExtraLarge
        case .xxxLarge: .extraExtraExtraLarge
        case .accessibility1: .accessibilityMedium
        case .accessibility2: .accessibilityLarge
        case .accessibility3: .accessibilityExtraLarge
        case .accessibility4: .accessibilityExtraExtraLarge
        case .accessibility5: .accessibilityExtraExtraExtraLarge
        @unknown default: .large
        }
    }
}
