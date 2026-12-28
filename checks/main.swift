import Foundation

func report(_ string: String) {
    FileHandle.standardOutput.write(Data((string + "\n").utf8))
}

var chat: Conversation?
while let line = readLine() {
    let command = line.split(separator: " ", maxSplits: 1).map(String.init)
    switch command[0] {
    case "host":
        let ticket = Invitation()
        report("invite " + ticket.encoded)
        chat = Conversation(ticket, host: true, language: "zh-Hans")
    case "join":
        guard let ticket = Invitation(code: command[1]) else { throw WireError.invalid }
        chat = Conversation(ticket, host: false, language: "fr")
        try chat?.start()
    case "send":
        guard let data = Data(base64Encoded: command[1]),
              let text = String(data: data, encoding: .utf8) else { throw WireError.invalid }
        _ = try chat?.send(text, at: 0)
    case "in":
        guard let data = Data(base64Encoded: command[1]) else { throw WireError.invalid }
        if let event = try chat?.consume(data) {
            switch event {
            case .ready(let language): report("ready " + language)
            case .text(let text): report("text " + Data(text.utf8).base64EncodedString())
            case .receipt(let id): report("ack \(id)")
            case .left: report("left")
            }
        }
    case "end": try chat?.leave()
    default: throw WireError.invalid
    }
    if let parts = chat?.drain() {
        for part in parts { report("part " + part.base64EncodedString()) }
    }
    report("done")
}
