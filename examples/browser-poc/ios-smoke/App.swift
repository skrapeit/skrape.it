import BrowserPoc
import UIKit

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = UIViewController()
        window.makeKeyAndVisible()
        self.window = window
        WkWebViewSmokeKt.runWkWebViewSmoke { outcome in
            print(outcome)
            fflush(stdout)
            exit(outcome.hasPrefix("PASS") ? 0 : 1)
        }
        return true
    }
}
