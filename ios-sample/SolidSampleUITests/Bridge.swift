import Foundation
import Network

/// Makes a server on the Mac the `localhost` of an iPhone.
///
/// The library accepts `http` only from the device itself, thus an iPhone cannot use the address of the Mac.
/// The bridge listens on the iPhone, and forwards each connection to the Mac.
final class Bridge {
    private let queue = DispatchQueue(label: "bridge")
    private let listener: NWListener

    /// - Parameters:
    ///   - mac: the address of the Mac.
    ///   - port: the port of the server on the Mac, and the port on the iPhone.
    init(to mac: String, port: UInt16) throws {
        let port = NWEndpoint.Port(integerLiteral: port)
        let parameters = NWParameters.tcp
        parameters.allowLocalEndpointReuse = true
        parameters.requiredLocalEndpoint = .hostPort(host: .ipv4(.loopback), port: port)
        listener = try NWListener(using: parameters)
        listener.newConnectionHandler = { [queue] incoming in
            let outgoing = NWConnection(host: NWEndpoint.Host(mac), port: port, using: .tcp)
            incoming.start(queue: queue)
            outgoing.start(queue: queue)
            Bridge.copy(from: incoming, to: outgoing)
            Bridge.copy(from: outgoing, to: incoming)
        }
        listener.start(queue: queue)
    }

    private static func copy(from source: NWConnection, to target: NWConnection) {
        source.receive(minimumIncompleteLength: 1, maximumLength: 65536) { data, _, isComplete, error in
            let isAtEnd = isComplete || error != nil
            target.send(
                content: data,
                contentContext: isAtEnd ? .finalMessage : .defaultMessage,
                isComplete: isAtEnd,
                completion: .contentProcessed { problem in
                    if !isAtEnd && problem == nil { copy(from: source, to: target) }
                }
            )
        }
    }
}
