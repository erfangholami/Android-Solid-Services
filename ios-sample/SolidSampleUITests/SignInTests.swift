import XCTest

/// Signs in with the browser sheet of iOS, at a real Solid server.
///
/// `docs/project/contributing.md` shows how to run it. These variables control it:
///
/// - `TEST_RUNNER_SOLID_SERVER`: the address of a Community Solid Server. Without it, there is no test.
/// - `TEST_RUNNER_SOLID_SERVER_MAC`: the address of the Mac with this server, for a test on an iPhone.
@MainActor
final class SignInTests: XCTestCase {
    private static var bridge: Bridge?

    private let app = XCUIApplication()
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUp() async throws {
        continueAfterFailure = false
        let environment = ProcessInfo.processInfo.environment
        if Self.bridge == nil, let mac = environment["SOLID_SERVER_MAC"] {
            let port = URL(string: try server())?.port ?? 80
            Self.bridge = try Bridge(to: mac, port: UInt16(port))
        }
    }

    func testTheUserStaysSignedIn() async throws {
        let account = try await Account.make(at: try server())
        launchWithoutUser(provider: account.server)

        app.buttons["Sign in"].tap()
        answerTheQuestion(button: 1)
        fillIn(account)
        waitForOutput(account.webID)

        app.buttons["Write a file"].tap()
        waitForOutput("\(account.pod)ios-sample.txt")

        app.terminate()
        app.launch()
        waitForOutput("\(account.pod)ios-sample.txt")

        app.buttons["Sign out"].tap()
        answerTheQuestion(button: 1)
        tap("Yes, sign me out")
        waitForOutput("Nobody is signed in.")
    }

    func testTheUserClosesThePage() async throws {
        launchWithoutUser(provider: try server())

        app.buttons["Sign in"].tap()
        answerTheQuestion(button: 0)

        waitForOutput("Nobody is signed in.")
    }

    private func server() throws -> String {
        guard let server = ProcessInfo.processInfo.environment["SOLID_SERVER"] else {
            throw XCTSkip("There is no server for the test.")
        }
        return server
    }

    /// Starts the app. A test that failed can leave its user in the app, thus the function first signs out.
    private func launchWithoutUser(provider: String) {
        app.launchArguments = ["-provider", provider]
        app.launch()
        app.buttons["Sign out"].tap()
        if springboard.alerts.firstMatch.waitForExistence(timeout: 3) { answerTheQuestion(button: 0) }
        waitForOutput("Nobody is signed in.")
    }

    /// iOS asks the user before it shows the page of a provider. The first button cancels, the second one agrees.
    private func answerTheQuestion(button: Int) {
        let question = springboard.alerts.firstMatch
        XCTAssertTrue(question.waitForExistence(timeout: 30), "iOS does not ask the user.")
        question.buttons.element(boundBy: button).tap()
    }

    private func fillIn(_ account: Account) {
        // The page shares the cookies of Safari. The user of an earlier test can still be signed in at the provider.
        let login = button("Log in")
        let differentAccount = button("Use a different account")
        _ = login.waitForExistence(timeout: 10) || differentAccount.waitForExistence(timeout: 20)
        if differentAccount.exists { differentAccount.tap() }
        XCTAssertTrue(login.waitForExistence(timeout: 30), "This is not the login page: \(pageTexts())")

        // The keyboard hides the rest of the page, thus the test uses keys and not taps after the first field.
        let email = app.webViews.textFields.firstMatch
        type(account.email, into: email)
        email.typeKey(.tab, modifierFlags: [])
        app.webViews.secureTextFields.firstMatch.typeText(account.password + "\n")

        tap("Authorize")
    }

    /// Waits for the page of the provider that has the button `title`, and taps the button.
    private func tap(_ title: String) {
        let button = button(title)
        XCTAssertTrue(button.waitForExistence(timeout: 30), "There is no \"\(title)\" on this page: \(pageTexts())")
        button.tap()
    }

    private func button(_ title: String) -> XCUIElement {
        app.webViews.buttons[title].firstMatch
    }

    private func pageTexts() -> String {
        let texts = app.webViews.staticTexts.allElementsBoundByIndex.map(\.label).joined(separator: " | ")
        return "\(texts). The app shows: \(app.textViews.firstMatch.value ?? "nothing")"
    }

    /// A page can give the focus to a field before there is a keyboard. The text then goes nowhere.
    private func type(_ text: String, into field: XCUIElement) {
        for _ in 1...5 where (field.value as? String ?? "").isEmpty {
            field.tap()
            _ = app.keyboards.firstMatch.waitForExistence(timeout: 2)
            if field.value(forKey: "hasKeyboardFocus") as? Bool == true { field.typeText(text) }
        }
    }

    private func waitForOutput(_ text: String) {
        let output = app.textViews.firstMatch
        let expectation = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "value CONTAINS %@", text),
            object: output
        )
        let result = XCTWaiter().wait(for: [expectation], timeout: 60)
        XCTAssertEqual(result, .completed, "There is no \"\(text)\" in: \(output.value ?? "nothing")")
    }
}
