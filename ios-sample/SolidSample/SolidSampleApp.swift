import SampleKit
import SwiftUI

@main
struct SolidSampleApp: App {
    var body: some Scene {
        WindowGroup {
            SampleScreen()
        }
    }
}

/// The screen from Kotlin.
struct SampleScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        SampleScreenKt.sampleScreen()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
