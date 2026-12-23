import SwiftUI

@main
struct JoobjoobApp: App {
    var body: some Scene {
        WindowGroup {
            Text("줍줍")
                .textStyle(.uiTitle)
                .foregroundStyle(Color.ink)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.canvas)
        }
    }
}
