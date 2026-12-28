import Foundation
#if canImport(CryptoKit)
import CryptoKit
#else
// Protocol-only Linux interoperability checks use Apple's swift-crypto package.
import Crypto
#endif

enum Languages {
    static let all: [(code: String, name: String)] = [
        ("zh-Hans","简体中文"),("zh-Hant","繁體中文"),("en","English"),("ja","日本語"),("ko","한국어"),
        ("fr","Français"),("de","Deutsch"),("es","Español"),("it","Italiano"),("pt","Português"),
        ("ru","Русский"),("ar","العربية"),("hi","हिन्दी"),("id","Bahasa Indonesia"),("th","ไทย"),
        ("vi","Tiếng Việt"),("tr","Türkçe"),("nl","Nederlands"),("pl","Polski"),("uk","Українська"),
        ("ms","Bahasa Melayu"),("fa","فارسی"),("bn","বাংলা"),("sv","Svenska")
    ]
    static func name(_ code: String) -> String { all.first { $0.code == code }?.name ?? code }
    static func valid(_ code: String) -> Bool { all.contains { $0.code == code } }
}

struct Invitation {
    let service: UUID
    let key: SymmetricKey
    init() {
        service = UUID()
        key = SymmetricKey(size: .bits256)
    }
    var encoded: String {
        let token = key.withUnsafeBytes { Data($0).base64EncodedString() }
            .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
        return "NT1:\(service.uuidString.lowercased()):\(token)"
    }
    init?(code: String) {
        guard code.utf8.count == 84 else { return nil }
        let bits = code.split(separator: ":", omittingEmptySubsequences: false)
        guard bits.count == 3, bits[0] == "NT1", bits[2].count == 43,
              let u = UUID(uuidString: String(bits[1])),
              u.uuid.6 >> 4 == 4, u.uuid.8 >> 6 == 2 else { return nil }
        let raw = String(bits[2]).replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/") + "="
        guard let k = Data(base64Encoded: raw), k.count == 32 else { return nil }
        service = u
        key = SymmetricKey(data: k)
        guard code == encoded else { return nil }
    }
}

enum WireError: Error { case invalid, tooLong, busy }

final class Conversation {
    static let pipe = "C559C978-1A29-438D-A829-30B6304B7801"
    static let maxBytes = 600
    enum Event { case ready(String), text(String), receipt(UInt32), left }
    private enum Kind: UInt8 {
        case hello = 1, welcome, ready, confirm, text, receipt, bye
    }
    private let ticket: Invitation
    private let host: Bool
    private let language: String
    private var peer = ""
    private var expected: Kind?
    private var tx: UInt64 = 0, rx: UInt64 = 0
    private var nextID: UInt32 = 1, nextIncoming: UInt32 = 1
    private var waiting: [UInt32: TimeInterval] = [:]
    private var frame = Data()
    private var pending = [Data]()
    private(set) var ready = false
    private var ended = false
    var canSend: Bool { ready && !ended && waiting.count < 4 }
    func expired(at now: TimeInterval) -> Bool { waiting.values.contains { now - $0 > 16 } }

    init(_ invite: Invitation, host: Bool, language: String) {
        self.ticket = invite
        self.host = host
        self.language = language
        expected = host ? .hello : nil
    }
    func start() throws {
        guard !host, expected == nil, tx == 0, !ended else { throw WireError.invalid }
        expected = .welcome
        try emit(.hello, Data(language.utf8))
    }
    func drain() -> [Data] {
        let result = pending
        pending.removeAll(keepingCapacity: true)
        return result
    }
    private func aad(fromHost: Bool, count: UInt64) -> Data {
        Data("NT1|\(ticket.service.uuidString.lowercased())|\(fromHost ? "H" : "C")|\(count)".utf8)
    }
    private func emit(_ kind: Kind, _ payload: Data = Data()) throws {
        let box = try AES.GCM.seal(Data([kind.rawValue]) + payload, using: ticket.key,
                                   authenticating: aad(fromHost: host, count: tx))
        guard let record = box.combined, record.count <= 633 else { throw WireError.invalid }
        tx += 1
        let frame = Data([UInt8(record.count >> 8), UInt8(record.count & 255)]) + record
        for index in stride(from: 0, to: frame.count, by: 20) {
            pending.append(frame.subdata(in: index ..< min(index + 20, frame.count)))
        }
    }
    private func number(_ id: UInt32) -> Data {
        withUnsafeBytes(of: id.bigEndian) { Data($0) }
    }
    func send(_ value: String, at now: TimeInterval) throws -> UInt32 {
        guard canSend else { throw WireError.busy }
        let text = Data(value.utf8)
        guard !text.isEmpty, text.count <= Self.maxBytes else { throw WireError.tooLong }
        let id = nextID
        try emit(.text, number(id) + text)
        nextID += 1
        waiting[id] = now
        return id
    }
    func leave() throws {
        if ready && !ended { try emit(.bye) }
        ended = true
    }
    func consume(_ part: Data) throws -> Event? {
        if ended { return nil }
        guard (1...20).contains(part.count) else { throw WireError.invalid }
        frame.append(part)
        guard frame.count >= 2 else { return nil }
        let len = Int(frame[0]) * 256 + Int(frame[1])
        guard (29...633).contains(len), frame.count <= len + 2 else { throw WireError.invalid }
        guard frame.count == len + 2 else { return nil }
        let sealed = try AES.GCM.SealedBox(combined: frame.subdata(in: 2..<frame.count))
        frame.removeAll(keepingCapacity: true)
        let plain = try AES.GCM.open(sealed, using: ticket.key,
                                     authenticating: aad(fromHost: !host, count: rx))
        rx += 1
        guard let first = plain.first, let kind = Kind(rawValue: first) else { throw WireError.invalid }
        let data = Data(plain.dropFirst())
        if !ready {
            guard let want = expected, kind == want else { throw WireError.invalid }
            if kind == .hello || kind == .welcome {
                guard let value = String(data: data, encoding: .utf8), Languages.valid(value) else { throw WireError.invalid }
                peer = value
                expected = host ? .ready : .confirm
                if host { try emit(.welcome, Data(language.utf8)) }
                else { try emit(.ready) }
                return nil
            }
            guard data.isEmpty, kind == .ready || kind == .confirm else { throw WireError.invalid }
            if host { try emit(.confirm) }
            expected = nil
            ready = true
            return .ready(peer)
        }
        let id = data.prefix(4).reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
        switch kind {
        case .text:
            guard data.count > 4, data.count <= Self.maxBytes + 4, id == nextIncoming,
                  let text = String(data: data.dropFirst(4), encoding: .utf8),
                  !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { throw WireError.invalid }
            nextIncoming += 1
            try emit(.receipt, number(id))
            return .text(text)
        case .receipt:
            guard data.count == 4, waiting.removeValue(forKey: id) != nil else { throw WireError.invalid }
            return .receipt(id)
        case .bye:
            guard data.isEmpty else { throw WireError.invalid }
            ended = true
            return .left
        default:
            throw WireError.invalid
        }
    }
}
