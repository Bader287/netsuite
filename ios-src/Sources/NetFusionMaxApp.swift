import SwiftUI

@main
struct NetFusionMaxApp: App {
    @StateObject private var engine = NetworkEngine()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(engine)
                .preferredColorScheme(.dark)
        }
    }
}
