import SwiftData
import SwiftUI

/// The signed-in app: its four tabs.
struct MainView: View {
    let session: AppSession
    let user: UserSession

    var body: some View {
        TabView {
            Tab("받은 항목", systemImage: "tray.full") {
                DeckScreen(user: user)
            }
            Tab("보관함", systemImage: "archivebox") {
                LibraryScreen(user: user)
            }
            Tab("구독", systemImage: "dot.radiowaves.up.forward") {
                SubscriptionsScreen(session: session, user: user)
            }
            Tab("내 정보", systemImage: "person.crop.circle") {
                AccountScreen(session: session, user: user)
            }
        }
    }
}
