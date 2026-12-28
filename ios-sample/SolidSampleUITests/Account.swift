import Foundation

/// A new account with a pod at a Community Solid Server.
struct Account {
    let server: String
    let email: String
    let password: String
    let webID: String
    let pod: String

    static func make(at server: String) async throws -> Account {
        let name = "ios-\(UUID().uuidString.lowercased().prefix(8))"
        let email = "\(name)@example.org"
        let password = "password of \(name)"
        let account = try await send("POST", "\(server).account/account/", token: nil, body: [:])
        let token = account["authorization"] as? String
        let index = try await send("GET", "\(server).account/", token: token, body: nil)
        let controls = index["controls"] as? [String: [String: Any]] ?? [:]
        let logins = controls["password"]?["create"] as? String ?? ""
        let pods = controls["account"]?["pod"] as? String ?? ""
        _ = try await send("POST", logins, token: token, body: ["email": email, "password": password])
        let pod = try await send("POST", pods, token: token, body: ["name": name])
        return Account(
            server: server,
            email: email,
            password: password,
            webID: pod["webId"] as? String ?? "",
            pod: pod["pod"] as? String ?? ""
        )
    }

    private static func send(
        _ method: String,
        _ address: String,
        token: String?,
        body: [String: String]?
    ) async throws -> [String: Any] {
        guard let url = URL(string: address) else { throw URLError(.badURL) }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let token {
            request.setValue("CSS-Account-Token \(token)", forHTTPHeaderField: "Authorization")
        }
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, _) = try await URLSession.shared.data(for: request)
        return try JSONSerialization.jsonObject(with: data) as? [String: Any] ?? [:]
    }
}
