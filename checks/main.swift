import Foundation

func report(_ string: String) {
    FileHandle.standardOutput.write(Data((string + "\n").utf8))
}

var chat: Conversation?
var capable = false
var qualityPair = false
while let line = readLine() {
    let command = line.split(separator: " ", maxSplits: 1).map(String.init)
    switch command[0] {
    case "packs": capable = true
    case "qualityPair": qualityPair = true
    case "role":
        if let c = chat { report("role " + String(describing: c.node).uppercased()) }
    case "patch":
        let bits = command[1].split(separator: " ", maxSplits: 1).map(String.init)
        let result = bits[1] == "-" ? nil : Data(base64Encoded: bits[1]).flatMap { String(data: $0, encoding: .utf8) }
        guard let id = UInt32(bits[0]), try chat?.attach(id, translation: result) == true else { throw WireError.invalid }
    case "backup":
        guard let id = UInt32(command[1]), try chat?.askBackup(id) == true else { throw WireError.invalid }
    case "host":
        let ticket = Invitation()
        report("invite " + ticket.encoded)
        chat = Conversation(ticket, host: true, language: "zh-Hans") { _,_ in capable }
    case "join":
        guard let ticket = Invitation(code: command[1]) else { throw WireError.invalid }
        chat = Conversation(ticket, host: false, language: qualityPair ? "en" : "fr") { _,_ in capable }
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
            case .translation(let id, let text, let opus):
                let v = text.map { Data($0.utf8).base64EncodedString() } ?? "-"
                report((opus ? "opus " : "patch ") + "\(id) " + v)
            case .backup(let id): report("backup \(id)")
            case .text(_, let text): report("text " + Data(text.utf8).base64EncodedString())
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
