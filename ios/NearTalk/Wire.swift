import Foundation
#if canImport(CryptoKit)
import CryptoKit
#else
// Protocol-only Linux interoperability checks use Apple's swift-crypto package.
import Crypto
#endif

enum Languages {
    static let all: [(code: String, name: String, example: String)] = [
        ("zh-Hans", "简体中文", "请问，火车站在哪里？"),
        ("zh-Hant", "繁體中文", "請問，火車站在哪裡？"),
        ("en", "English", "Where is the train station?"),
        ("ja", "日本語", "駅はどこですか？"),
        ("ko", "한국어", "기차역이 어디에 있나요?"),
        ("fr", "Français", "Où est la gare ?"),
        ("de", "Deutsch", "Wo ist der Bahnhof?"),
        ("es", "Español", "¿Dónde está la estación de tren?"),
        ("it", "Italiano", "Dov'è la stazione ferroviaria?"),
        ("pt", "Português", "Onde fica a estação de trem?"),
        ("ru", "Русский", "Где находится вокзал?"),
        ("ar", "العربية", "أين محطة القطار؟"),
        ("hi", "हिन्दी", "रेलवे स्टेशन कहाँ है?"),
        ("id", "Bahasa Indonesia", "Di mana stasiun kereta?"),
        ("th", "ไทย", "สถานีรถไฟอยู่ที่ไหน"),
        ("vi", "Tiếng Việt", "Nhà ga ở đâu?"),
        ("tr", "Türkçe", "Tren istasyonu nerede?"),
        ("nl", "Nederlands", "Waar is het treinstation?"),
        ("pl", "Polski", "Gdzie jest dworzec kolejowy?"),
        ("uk", "Українська", "Де залізничний вокзал?"),
        ("ms", "Bahasa Melayu", "Di manakah stesen kereta api?"),
        ("fa", "فارسی", "ایستگاه قطار کجاست؟"),
        ("bn", "বাংলা", "রেলস্টেশন কোথায়?"),
        ("sv", "Svenska", "Var ligger tågstationen?"),
        ("af", "Afrikaans", "Waar is die treinstasie?"),
        ("sq", "Shqip", "Ku është stacioni i trenit?"),
        ("be", "Беларуская", "Дзе чыгуначны вакзал?"),
        ("bg", "Български", "Къде е жп гарата?"),
        ("ca", "Català", "On és l'estació de tren?"),
        ("hr", "Hrvatski", "Gdje je željeznički kolodvor?"),
        ("cs", "Čeština", "Kde je vlakové nádraží?"),
        ("da", "Dansk", "Hvor er togstationen?"),
        ("eo", "Esperanto", "Kie estas la stacidomo?"),
        ("et", "Eesti", "Kus on raudteejaam?"),
        ("fi", "Suomi", "Missä rautatieasema on?"),
        ("gl", "Galego", "Onde está a estación de tren?"),
        ("ka", "ქართული", "სად არის რკინიგზის სადგური?"),
        ("el", "Ελληνικά", "Πού είναι ο σιδηροδρομικός σταθμός;"),
        ("gu", "ગુજરાતી", "રેલવે સ્ટેશન ક્યાં છે?"),
        ("ht", "Kreyòl ayisyen", "Ki kote estasyon tren an ye?"),
        ("he", "עברית", "איפה תחנת הרכבת?"),
        ("hu", "Magyar", "Hol van a vasútállomás?"),
        ("is", "Íslenska", "Hvar er lestarstöðin?"),
        ("ga", "Gaeilge", "Cá bhfuil an stáisiún traenach?"),
        ("kn", "ಕನ್ನಡ", "ರೈಲು ನಿಲ್ದಾಣ ಎಲ್ಲಿದೆ?"),
        ("lt", "Lietuvių", "Kur yra geležinkelio stotis?"),
        ("lv", "Latviešu", "Kur ir dzelzceļa stacija?"),
        ("mk", "Македонски", "Каде е железничката станица?"),
        ("mr", "मराठी", "रेल्वे स्टेशन कुठे आहे?"),
        ("mt", "Malti", "Fejn hu l-istazzjon tal-ferrovija?"),
        ("no", "Norsk", "Hvor er togstasjonen?"),
        ("ro", "Română", "Unde este gara?"),
        ("sk", "Slovenčina", "Kde je železničná stanica?"),
        ("sl", "Slovenščina", "Kje je železniška postaja?"),
        ("sw", "Kiswahili", "Kituo cha treni kiko wapi?"),
        ("tl", "Filipino", "Nasaan ang istasyon ng tren?"),
        ("ta", "தமிழ்", "ரயில் நிலையம் எங்கே?"),
        ("te", "తెలుగు", "రైల్వే స్టేషన్ ఎక్కడ ఉంది?"),
        ("ur", "اردو", "ریلوے اسٹیشن کہاں ہے؟"),
        ("cy", "Cymraeg", "Ble mae'r orsaf drenau?")
    ]
    static func example(_ code: String) -> String { all.first { $0.code == code }?.example ?? "Hello!" }
    static func model(_ code: String) -> String { code.hasPrefix("zh-") ? "zh" : code }
    static func name(_ code: String) -> String { all.first { $0.code == code }?.name ?? code }
    static func valid(_ code: String) -> Bool { all.contains { $0.code == code } }
}

struct Invitation {
    let service: UUID
    let key: SymmetricKey
    let legacy: Bool
    var version: String { legacy ? "NT2" : "NT3" }
    init() {
        legacy = false
        service = UUID()
        key = SymmetricKey(size: .bits256)
    }
    var encoded: String {
        let token = key.withUnsafeBytes { Data($0).base64EncodedString() }
            .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
        return "\(version):\(service.uuidString.lowercased()):\(token)"
    }
    init?(code: String) {
        guard code.utf8.count == 84 else { return nil }
        let bits = code.split(separator: ":", omittingEmptySubsequences: false)
        guard bits.count == 3, (bits[0] == "NT2" || bits[0] == "NT3"), bits[2].count == 43,
              let u = UUID(uuidString: String(bits[1])),
              u.uuid.6 >> 4 == 4, u.uuid.8 >> 6 == 2 else { return nil }
        let raw = String(bits[2]).replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/") + "="
        guard let k = Data(base64Encoded: raw), k.count == 32 else { return nil }
        legacy = bits[0] == "NT2"
        service = u
        key = SymmetricKey(data: k)
        guard code == encoded else { return nil }
    }
}

enum WireError: Error { case invalid, tooLong, busy }

final class Conversation {
    static let pipe = "C559C978-1A29-438D-A829-30B6304B7801"
    static let maxBytes = 600
    static let maxTranslation = 1800
    static let history = 150
    // Keep the protocol's whitespace set independent of the OS and Unicode version.
    private static let blanks: CharacterSet = {
        var set = CharacterSet(charactersIn: "\u{0}"..."\u{20}")
        set.insert(charactersIn: "\u{2000}"..."\u{200B}")
        set.insert(charactersIn: "\u{85}\u{A0}\u{1680}\u{2028}\u{2029}\u{202F}\u{205F}\u{3000}\u{FEFF}")
        return set
    }()
    static func trimmed(_ value: String) -> String {
        value.trimmingCharacters(in: blanks)
    }
    static func usableTranslation(_ value: String?) -> String? {
        guard let value, value.utf8.count <= maxTranslation, !trimmed(value).isEmpty else { return nil }
        return value
    }
    enum Node { case none, local, peer }
    enum Event {
        case ready(String), text(UInt32, String), translation(UInt32, String?, opus: Bool)
        case backup(UInt32), receipt(UInt32), left
    }
    private struct Window {
        var ids: [UInt32] = []
        mutating func add(_ id: UInt32) {
            ids.append(id)
            if ids.count > Conversation.history { ids.removeFirst() }
        }
        mutating func take(_ id: UInt32) -> Bool {
            guard let index = ids.firstIndex(of: id) else { return false }
            ids.remove(at: index)
            return true
        }
    }
    private var toTranslate = Window(), awaiting = Window(), standby = Window()
    private let canTranslate: (String, String) -> Bool
    private var available = false
    private(set) var node: Node = .none
    private(set) var hasBackup = false
    private(set) var peerOpus = false
    private enum Kind: UInt8 {
        case hello = 1, welcome, ready, confirm, text, receipt, bye, translation, backup, opusTranslation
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

    init(_ invite: Invitation, host: Bool, language: String,
         canTranslate: @escaping (String, String) -> Bool) {
        self.canTranslate = canTranslate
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
        Data("\(ticket.version)|\(ticket.service.uuidString.lowercased())|\(fromHost ? "H" : "C")|\(count)".utf8)
    }
    private func emit(_ kind: Kind, _ payload: Data = Data()) throws {
        let box = try AES.GCM.seal(Data([kind.rawValue]) + payload, using: ticket.key,
                                   authenticating: aad(fromHost: host, count: tx))
        guard let record = box.combined, record.count <= Self.maxTranslation + 33 else { throw WireError.invalid }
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
        guard !Self.trimmed(value).isEmpty else { throw WireError.invalid }
        let text = Data(value.utf8)
        guard text.count <= Self.maxBytes else { throw WireError.tooLong }
        let id = nextID
        try emit(.text, number(id) + text)
        nextID += 1
        if node == .local { toTranslate.add(id) }
        else if hasBackup { standby.add(id) }
        waiting[id] = now
        return id
    }
    @discardableResult
    func attach(_ id: UInt32, translation: String?) throws -> Bool {
        guard ready, !ended, toTranslate.take(id) else { return false }
        let text = Self.usableTranslation(translation) ?? ""
        try emit(.translation, number(id) + Data(text.utf8))
        return true
    }
    func askBackup(_ id: UInt32) throws -> Bool {
        guard ready, !ended, node == .local, hasBackup, id > 0, id < nextIncoming,
              nextIncoming - id <= UInt32(Self.history) else { return false }
        awaiting.add(id)
        try emit(.backup, number(id))
        return true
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
        guard (29...(Self.maxTranslation + 33)).contains(len), frame.count <= len + 2 else { throw WireError.invalid }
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
                available = Languages.model(language) != Languages.model(peer) && canTranslate(language, peer)
                expected = host ? .ready : .confirm
                if host { try emit(.welcome, Data(language.utf8)) }
                else { try emit(.ready, Data([available ? 1 : 0])) }
                return nil
            }
            guard data.count == 1, kind == .ready || kind == .confirm else { throw WireError.invalid }
            let pair = (language == "zh-Hans" && peer == "en") || (language == "en" && peer == "zh-Hans")
            peerOpus = data[0] == 2 && pair && !ticket.legacy
            guard data[0] <= 1 || peerOpus else { throw WireError.invalid }
            let peerAvailable = data[0] != 0
            guard !peerAvailable || Languages.model(language) != Languages.model(peer) else { throw WireError.invalid }
            hasBackup = available && peerAvailable
            node = (available && !peerOpus && (host || !peerAvailable)) ? .local : (peerAvailable ? .peer : .none)
            if host { try emit(.confirm, Data([available ? 1 : 0])) }
            expected = nil
            ready = true
            return .ready(peer)
        }
        let id = data.prefix(4).reduce(UInt32(0)) { ($0 << 8) | UInt32($1) }
        switch kind {
        case .text:
            guard data.count > 4, data.count <= Self.maxBytes + 4, id == nextIncoming,
                  let text = String(data: data.dropFirst(4), encoding: .utf8) else { throw WireError.invalid }
            nextIncoming += 1
            try emit(.receipt, number(id))
            if node == .peer { awaiting.add(id) }
            // Older clients could send non-empty whitespace. Acknowledge without ending the chat.
            return .text(id, Self.trimmed(text).isEmpty ? "…" : text)
        case .translation, .opusTranslation:
            let opus = kind == .opusTranslation
            guard !opus || (peerOpus && data.count > 4) else { throw WireError.invalid }
            guard data.count >= 4, data.count <= Self.maxTranslation + 4,
                  id > 0, id < nextIncoming else { throw WireError.invalid }
            guard nextIncoming - id <= UInt32(Self.history) else { return nil }
            guard awaiting.take(id), let text = String(data: data.dropFirst(4), encoding: .utf8) else { throw WireError.invalid }
            let translation = Self.usableTranslation(text)
            return .translation(id, translation, opus: opus && translation != nil)
        case .backup:
            guard data.count == 4, hasBackup, node == .peer, id > 0, id < nextID else { throw WireError.invalid }
            guard nextID - id <= UInt32(Self.history) else { return nil }
            guard standby.take(id) else { throw WireError.invalid }
            toTranslate.add(id)
            return .backup(id)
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
