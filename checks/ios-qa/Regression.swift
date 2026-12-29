// Run via run.py. SwiftUI, the radio, timer and translator are simulated.
// The wire protocol and chat handlers come from the production sources.
// WIRE
// TYPES

extension Conversation {
    // Produce records older clients allowed but the new public send API refuses.
    func oldText(_ body: String) throws {
        let id = nextID
        try emit(.text, number(id) + Data(body.utf8))
        waiting[id] = 0
        nextID += 1
        try emit(.translation, number(id) + Data(body.utf8))
    }
}

final class FakeClock {
    var timers = [() -> Void]()
    func asyncAfter(deadline: DispatchTime, execute: @escaping () -> Void) { timers.append(execute) }
}
enum DispatchQueue { static let main = FakeClock() }

final class FakeTranslator {
    var pending: ((String?) -> Void)?
    func translate(_ text: String, from: String, to: String, completion: @escaping (String?) -> Void) {
        if text == "delayed" { pending = completion }
        else { completion("instant") }
    }
}

final class Model {
    enum Screen { case chat, connecting, code }
    let channel: Conversation?
    let packs = FakeTranslator()
    var lines = [LineItem](), queue = [Data](), out = [Data]()
    var jobs = [UUID: UUID](), generation = UUID()
    var available = false, closing = false, writing = false, isHost = true, standby = false
    var screen = Screen.chat
    var started: TimeInterval?, deadline = 0.0, lastActivity = 0.0, now = 0.0
    var elapsed = 0, seconds = 0
    var role = "", language = "en", peerLanguage = "", draft = ""
    init(_ invite: Invitation, host: Bool, primary: Bool = true) {
        language = host ? "en" : "zh-Hans"
        isHost = host
        channel = Conversation(invite, host: host, language: language) { _,_ in host == primary }
    }
    private func badLink() { fatalError("unexpected protocol error") }
    private func home() { fatalError("unexpected exit") }
    private func fail(_ message: String) { fatalError(message) }
    private func pump() { out += queue; queue.removeAll() }
    func advance(_ seconds: Double) { now += seconds; tick() }
    func transfer(to peer: Model) {
        let packets = out
        out.removeAll()
        for packet in packets { peer.receive(packet) }
    }
    func connect(_ scanner: Model) throws {
        try scanner.channel!.start()
        try scanner.flush()
        scanner.transfer(to: self)
        transfer(to: scanner)
        scanner.transfer(to: self)
        transfer(to: scanner)
        precondition(available && scanner.available)
    }
    func oldText(_ body: String) throws {
        try channel!.oldText(body)
        try flush()
    }
    // TICK
    // CHAT
}

func checkBlanks(_ invite: Invitation) throws {
    let a = Model(invite, host: true), b = Model(invite, host: false)
    try a.connect(b)
    let chars = Array(0...32) + [0x85, 0xA0, 0x1680] + Array(0x2000...0x200B)
        + [0x2028, 0x2029, 0x202F, 0x205F, 0x3000, 0xFEFF]
    for scalar in chars {
        let blank = String(Unicode.Scalar(scalar)!)
        a.draft = blank
        a.send(a.draft, clearDraft: true)
        precondition(a.draft == blank && a.lines.isEmpty && a.out.isEmpty)
        do {
            _ = try a.channel!.send(blank, at: 0)
            fatalError("accepted whitespace")
        } catch WireError.invalid {}
        try a.oldText(blank)
        a.transfer(to: b)
        b.transfer(to: a)
        precondition(b.lines.last?.text == "…" && b.lines.last?.translationState == .failed)
        precondition(a.channel!.canSend && !a.channel!.expired(at: 20))
    }
    a.send("\u{3000}okay\u{A0}", clearDraft: true)
    a.transfer(to: b)
    b.transfer(to: a)
    precondition(a.lines.last?.sequence == UInt32(chars.count + 1) && a.lines.last?.roundTrip != nil)
    precondition(b.lines.last?.text == "okay" && b.lines.last?.translationState == .done("instant"))
    precondition(Conversation.trimmed("\u{200C}") == "\u{200C}")
    precondition(Conversation.usableTranslation(String(repeating: "a", count: 1801)) == nil)
}

func checkHistory(_ invite: Invitation, extra: Int, timeoutFirst: Bool) throws {
    DispatchQueue.main.timers.removeAll()
    let a = Model(invite, host: true), b = Model(invite, host: false)
    try a.connect(b)
    // Each end sees its own message first. The first evicted row differs between phones.
    a.send("delayed", clearDraft: false)
    b.send("reply", clearDraft: false)
    a.transfer(to: b)
    b.transfer(to: a)
    a.transfer(to: b)
    for n in 0..<extra {
        b.send("line \(n)", clearDraft: false)
        b.transfer(to: a)
        a.transfer(to: b)
    }
    precondition(a.lines.count == 150 && b.lines.count == 150)
    precondition(a.lines.contains { $0.text == "delayed" } == (extra == 148))
    precondition(b.lines.contains { $0.text == "delayed" && $0.translationState == .working })
    if timeoutFirst { DispatchQueue.main.timers[0]() }
    a.packs.pending!("finished")
    precondition(!a.out.isEmpty && a.jobs.isEmpty)
    a.transfer(to: b)
    precondition(b.lines.first { $0.text == "delayed" }?.translationState ==
                 (timeoutFirst ? .failed : .done("finished")))
    for callback in DispatchQueue.main.timers { callback() }
    a.packs.pending!("duplicate")
    precondition(a.out.isEmpty)
}

func checkOlderPeer(_ invite: Invitation) throws {
    let a = Model(invite, host: true), b = Model(invite, host: false)
    try a.connect(b)
    a.send("delayed", clearDraft: false)
    a.transfer(to: b)
    b.transfer(to: a)
    b.advance(59)
    precondition(b.lines.last?.translationState == .working)
    b.advance(2)
    precondition(b.lines.last?.translationState == .failed)
    a.packs.pending!("late")
    a.transfer(to: b)
    precondition(b.lines.last?.translationState == .done("late"))
}

for old in [false, true] {
    let seed = Invitation()
    let ticket = old ? Invitation(code: "NT2:" + seed.encoded.dropFirst(4))! : seed
    try checkBlanks(ticket)
    for extra in [148, 149] {
        for timeout in [false, true] {
            try checkHistory(ticket, extra: extra, timeoutFirst: timeout)
        }
    }
    try checkOlderPeer(ticket)
    print("PASS \(ticket.version) whitespace, receipts, 150/151 rows, timeouts, late callbacks")
}
