import SwiftUI
import UIKit

// ADR 0004's design tokens, as in apps/web/src/app/tokens.css. Dark follows the system setting.

extension Color {
    static let canvas = Color(light: 0xFFFFFF, dark: 0x0B0F17)
    static let surface = Color(light: 0xFFFFFF, dark: 0x111827)
    static let fill = Color(light: 0xF3F4F6, dark: 0x1F2937)
    static let hairline = Color(light: 0xD1D5DB, dark: 0x374151)
    static let divider = Color(light: 0xE5E7EB, dark: 0x1F2937)
    static let ink = Color(light: 0x111827, dark: 0xF3F4F6)
    static let inkSecondary = Color(light: 0x4B5563, dark: 0xD1D5DB)
    static let inkMuted = Color(light: 0x5B6474, dark: 0x9CA3AF)
    static let primaryBrand = Color(light: 0x1E3A5F, dark: 0x9DB8DC)
    static let primarySoft = Color(light: 0xE8EEF6, dark: 0x1A2A40)
    static let onPrimary = Color(light: 0xFFFFFF, dark: 0x0B0F17)
    static let negative = Color(light: 0xB91C1C, dark: 0xF87171)
    static let warning = Color(light: 0xB45309, dark: 0xFB923C)
    static let positive = Color(light: 0x047857, dark: 0x34D399)
    static let onDecision = Color(light: 0xFFFFFF, dark: 0x0B0F17)
    static let inversePrimary = Color(light: 0x9DB8DC, dark: 0x1E3A5F)
    static let swipeDiscard = negative
    static let swipePick = positive

    private init(light: UInt32, dark: UInt32) {
        self.init(uiColor: UIColor { traits in
            let rgb = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(
                red: CGFloat(rgb >> 16 & 0xFF) / 255,
                green: CGFloat(rgb >> 8 & 0xFF) / 255,
                blue: CGFloat(rgb & 0xFF) / 255,
                alpha: 1
            )
        })
    }
}

/// A step of the type scale. `ui` styles are set in Spoqa Han Sans Neo, `content` styles (the article's title and
/// summary on its card) in Maru Buri.
struct TextStyle: Equatable {
    enum Family {
        case ui, content
    }

    let family: Family
    let size: CGFloat
    /// A multiple of `size`.
    let lineHeight: CGFloat
    let weight: Font.Weight
    /// In ems.
    var tracking: CGFloat = 0
    /// The Dynamic Type style the size scales with.
    let relativeTo: Font.TextStyle

    /// The bundled font's PostScript name. Maru Buri has no medium.
    var fontName: String {
        let face = weight == .bold ? "Bold" : weight == .medium && family == .ui ? "Medium" : "Regular"
        return (family == .ui ? "SpoqaHanSansNeo-" : "MaruBuri-") + face
    }

    static let contentTitle = TextStyle(
        family: .content, size: 21, lineHeight: 1.4, weight: .bold, tracking: -0.01, relativeTo: .title2)
    static let contentBody = TextStyle(
        family: .content, size: 17, lineHeight: 1.65, weight: .regular, relativeTo: .body)
    static let uiTitle = TextStyle(
        family: .ui, size: 24, lineHeight: 1.3, weight: .bold, tracking: -0.02, relativeTo: .title)
    static let uiHeading = TextStyle(family: .ui, size: 20, lineHeight: 1.4, weight: .bold, relativeTo: .title3)
    static let uiBody = TextStyle(family: .ui, size: 16, lineHeight: 1.5, weight: .regular, relativeTo: .body)
    static let uiLabel = TextStyle(family: .ui, size: 16, lineHeight: 1.35, weight: .medium, relativeTo: .callout)
    static let uiSmall = TextStyle(family: .ui, size: 13, lineHeight: 1.45, weight: .regular, relativeTo: .footnote)
}

extension View {
    func textStyle(_ style: TextStyle) -> some View {
        modifier(TextStyleModifier(style: style))
    }
}

private struct TextStyleModifier: ViewModifier {
    let style: TextStyle
    @ScaledMetric private var size: CGFloat

    init(style: TextStyle) {
        self.style = style
        _size = ScaledMetric(wrappedValue: style.size, relativeTo: style.relativeTo)
    }

    func body(content: Content) -> some View {
        let lineHeight = UIFont(name: style.fontName, size: size)?.lineHeight ?? size * 1.2
        content
            .font(.custom(style.fontName, fixedSize: size))
            .tracking(style.tracking * size)
            .lineSpacing(max(0, style.lineHeight * size - lineHeight))
    }
}

extension TextStyle {
    /// For UIKit's bars, which SwiftUI's fonts don't reach.
    func uiFont(size: CGFloat? = nil) -> UIFont {
        let size = size ?? self.size
        return UIFont(name: fontName, size: size) ?? .systemFont(ofSize: size)
    }
}

/// Lengths in points.
enum Spacing {
    /// The base step: `space(4)` is 16.
    static func space(_ step: CGFloat) -> CGFloat { step * 4 }

    static let gutter: CGFloat = 24
    static let gutterNarrow: CGFloat = 16
    static let targetMin: CGFloat = 44
    static let control: CGFloat = 48
    static let controlLarge: CGFloat = 56
    static let controlCompact: CGFloat = 40
    static let decision: CGFloat = 56
    static let decisionMin: CGFloat = 48
}

enum IconSize {
    static let small: CGFloat = 16
    static let medium: CGFloat = 20
    static let large: CGFloat = 24
    static let extraLarge: CGFloat = 32
}

/// `full` in the web's scale is SwiftUI's `Capsule`.
enum Radius {
    static let extraSmall: CGFloat = 4
    static let small: CGFloat = 8
    static let tile: CGFloat = 12
    static let medium: CGFloat = 16
    static let large: CGFloat = 24
    /// A source's image in Onboarding.
    static let sourceTile: CGFloat = 22
}
