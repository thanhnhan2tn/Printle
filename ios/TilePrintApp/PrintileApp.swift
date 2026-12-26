import SwiftUI
import SwiftData

@main
struct PrintileApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
        }
        .modelContainer(for: [PrinterProfile.self, ReceiptTemplate.self, PrintHistoryItem.self])
    }
}
