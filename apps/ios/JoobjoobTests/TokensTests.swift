import SwiftUI
import Testing
import UIKit

@testable import Joobjoob

struct TokensTests {
    /// The values are copied from apps/web/src/app/tokens.css.
    @Test(arguments: [
        (Color.ink, "#111827", "#f3f4f6"),
        (Color.primaryBrand, "#1e3a5f", "#9db8dc"),
        (Color.swipeDiscard, "#b91c1c", "#f87171"),
    ])
    func colorsFollowTheSystemScheme(color: Color, light: String, dark: String) {
        #expect(hex(color, .light) == light)
        #expect(hex(color, .dark) == dark)
    }

    @Test(arguments: [
        TextStyle.contentTitle, .contentBody, .uiTitle, .uiHeading, .uiBody, .uiLabel, .uiSmall,
    ])
    func everyTypeStepHasItsFontInTheApp(style: TextStyle) {
        #expect(UIFont(name: style.fontName, size: style.size)?.fontName == style.fontName)
    }

    private func hex(_ color: Color, _ style: UIUserInterfaceStyle) -> String {
        var red: CGFloat = 0
        var green: CGFloat = 0
        var blue: CGFloat = 0
        UIColor(color).resolvedColor(with: UITraitCollection(userInterfaceStyle: style))
            .getRed(&red, green: &green, blue: &blue, alpha: nil)
        return String(
            format: "#%02x%02x%02x", Int((red * 255).rounded()), Int((green * 255).rounded()),
            Int((blue * 255).rounded()))
    }
}
