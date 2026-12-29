import SwiftUI
import CoreBluetooth

func tr(_ cn: String, _ en: String) -> String {
    (Locale.preferredLanguages.first ?? "").hasPrefix("zh") ? cn : en
}

enum TranslationState: Equatable {
    case original, working, done(String), failed
}

struct LineItem: Identifiable {
    let id = UUID()
    let text: String
    let mine: Bool
    let sequence: UInt32
    let created: TimeInterval
    var fromOpus = false
    var roundTrip: Int?
    var translationState: TranslationState = .original
}

/// CBCentralManager and CBPeripheralManager use the main queue. Reject callbacks from past sessions.
final class LinkModel: NSObject, ObservableObject {
    enum Screen: Equatable { case home, connecting, code, scan, chat, failure }
    @Published var screen: Screen = .home
    @Published var status = ""
    @Published var reason = ""
    @Published var showSettings = false
    @Published var language: String {
        didSet { UserDefaults.standard.set(language, forKey: "myLanguage") }
    }
    @Published var peerLanguage = ""
    @Published var elapsed = 0
    @Published var seconds = 90
    @Published var lines = [LineItem]()
    @Published var available = false
    @Published var draft = ""
    @Published var code = ""
    @Published var isHost = false
    @Published var badCode = false

    @Published var role = ""
    @Published var standby = false
    let packs = OfflinePacks()
    private var jobs = [UUID: UUID]()
    private var peripheralManager: CBPeripheralManager?
    private var centralManager: CBCentralManager?
    private var target: CBPeripheral?
    private var subscriber: CBCentral?
    private var txPipe: CBCharacteristic?
    private var hostedPipe: CBMutableCharacteristic?
    private let pipeID = CBUUID(string: Conversation.pipe)
    private var nearby = [CBUUID: (CBPeripheral, TimeInterval)]()
    private var ticket: Invitation?
    private var channel: Conversation?
    private var queue = [Data]()
    private var writing = false
    private var closing = false
    private var pumping = false
    private var started: TimeInterval?
    private var deadline: TimeInterval = 0
    private var lastActivity: TimeInterval = 0
    private var watchdog: Timer?
    private var generation = UUID()
    private var now: TimeInterval { ProcessInfo.processInfo.systemUptime }
    private var serviceID: CBUUID? {
        guard let ticket else { return nil }
        return CBUUID(string: ticket.service.uuidString)
    }
    override init() {
        let preferred = Locale.preferredLanguages.first ?? "en"
        var lang = String(preferred.split(separator: "-").first ?? "en")
        if lang == "zh" { lang = preferred.contains("Hant") ? "zh-Hant" : "zh-Hans" }
        if let saved = UserDefaults.standard.string(forKey: "myLanguage") { lang = saved }
        language = Languages.valid(lang) ? lang : "en"
        super.init()
    }
    func begin(host: Bool) {
        reset()
        packs.refresh()
        isHost = host
        screen = .connecting
        status = tr("正在打开蓝牙", "Starting Bluetooth")
        deadline = now + 90
        UIApplication.shared.isIdleTimerDisabled = true
        watchdog = Timer.scheduledTimer(withTimeInterval: 0.4, repeats: true) { [weak self] _ in self?.tick() }
        if host {
            peripheralManager = CBPeripheralManager(delegate: self, queue: .main)
        } else {
            centralManager = CBCentralManager(delegate: self, queue: .main)
        }
    }
    private func tick() {
        if closing {
            if now >= deadline { home() }
            return
        }
        if screen == .code { seconds = max(0, Int(ceil(deadline - now))) }
        if screen != .chat && now >= deadline {
            fail(tr("连接超时，请重新出码或交换扫码角色。", "Timed out. Make a fresh code or switch roles."))
        } else if channel?.expired(at: now) == true {
            fail(tr("未收到送达确认。会话已关闭，请重新出码。", "No receipt. Chat cleared. Please use a new code."))
        } else if (writing || !queue.isEmpty) && now - lastActivity > 6 {
            fail(tr("蓝牙传输已中断，请重新出码。", "Transfer interrupted. Please use a fresh code."))
        } else if screen == .chat {
            // Allow 25 seconds for each of the primary and backup jobs, plus BLE transit.
            // An older peer may have discarded a row before sending its translation.
            let cutoff = now - 60
            for index in lines.indices where !lines[index].mine && lines[index].created < cutoff &&
                lines[index].translationState == .working && jobs[lines[index].id] == nil {
                lines[index].translationState = .failed
            }
        }
    }
    private func reset() {
        generation = UUID()
        jobs.removeAll()
        role = ""; standby = false
        packs.releaseEngines()
        watchdog?.invalidate()
        watchdog = nil
        if let manager = centralManager {
            manager.delegate = nil
            target?.delegate = nil
            if manager.state == .poweredOn {
                if manager.isScanning { manager.stopScan() }
                if let target { manager.cancelPeripheralConnection(target) }
            }
        }
        if let manager = peripheralManager {
            manager.delegate = nil
            if manager.state == .poweredOn {
                manager.stopAdvertising()
                manager.removeAllServices()
            }
        }
        centralManager = nil; peripheralManager = nil; subscriber = nil; target = nil
        hostedPipe = nil; txPipe = nil; ticket = nil; channel = nil
        nearby.removeAll(); queue.removeAll(); lines.removeAll()
        available = false; closing = false; writing = false; pumping = false
        showSettings = false; badCode = false; started = nil
        code = ""; peerLanguage = ""; draft = ""; reason = ""; status = ""
        UIApplication.shared.isIdleTimerDisabled = false
    }
    func home() { reset(); screen = .home }
    func applicationInBackground() {
        if screen == .scan || screen == .code || screen == .connecting { home() }
    }
    func leave() {
        guard screen == .chat, !closing, let channel else { home(); return }
        closing = true
        available = false
        deadline = now + 1.2
        screen = .connecting
        status = tr("正在结束会话", "Closing chat")
        do { try channel.leave(); try flush() } catch { home() }
    }
    func cameraFailed() {
        if screen == .scan {
            fail(tr("请允许 NearTalk 使用相机，或换对方扫码。", "Allow camera access or ask the other person to scan."), settings: true)
        }
    }
    private func fail(_ text: String, settings: Bool = false) {
        if closing { home(); return }
        reset()
        reason = text
        showSettings = settings
        screen = .failure
    }
    private func radioProblem(_ state: CBManagerState) {
        switch state {
        case .unauthorized: fail(tr("请在系统设置里允许蓝牙权限。", "Allow Bluetooth access in Settings."), settings: true)
        case .poweredOff: fail(tr("请先打开蓝牙，然后重试。", "Turn on Bluetooth and try again."))
        case .unsupported: fail(tr("这台设备无法使用低功耗蓝牙。", "Bluetooth LE is unavailable."))
        case .resetting: fail(tr("蓝牙正在重启，请稍后重试。", "Bluetooth is restarting. Please try again."))
        default: break
        }
    }
    private func disconnected() { fail(tr("连接已断开，会话已清空。", "Disconnected. The chat has been cleared.")) }
    private func badLink() { fail(tr("连接校验失败，请当面重新出码。", "Verification failed. Please show a fresh code.")) }

    func scanned(_ value: String) {
        guard screen == .scan, !isHost else { return }
        if value.hasPrefix("NT1:") {
            fail(tr("请两台手机都升级到 0.3.0。","Update both phones to 0.3.0."))
            return
        }
        guard let invite = Invitation(code: value) else { badCode = true; return }
        ticket = invite
        channel = Conversation(invite, host: false, language: language, canTranslate: packs.canTranslate)
        started = now; deadline = now + 15
        screen = .connecting
        status = tr("正在寻找对方", "Finding the other phone")
        if let serviceID, let (device, time) = nearby[serviceID], now - time < 8 {
            connect(device)
        }
        nearby.removeAll()
    }
    private func connect(_ device: CBPeripheral) {
        guard let manager = centralManager, target == nil else { return }
        manager.stopScan()
        target = device
        target?.delegate = self
        status = tr("正在建立连接", "Connecting")
        manager.connect(device, options: nil)
    }

    func send(_ value: String, clearDraft: Bool) {
        let text = Conversation.trimmed(value)
        guard !text.isEmpty, text.utf8.count <= Conversation.maxBytes,
              screen == .chat, let channel, channel.canSend else { return }
        do {
            let time = now
            let id = try channel.send(text, at: time)
            append(LineItem(text: text, mine: true, sequence: id, created: time))
            if clearDraft { draft = "" }
            try flush()
        } catch { badLink() }
    }
    private func append(_ item: LineItem) {
        guard let channel else { return }
        var row = item
        if channel.node == .local || (channel.node == .peer && !item.mine) {
            row.translationState = .working
        }
        lines.append(row)
        if lines.count > Conversation.history {
            let first = lines.removeFirst()
            // The UI keeps 150 rows across both directions. Each wire direction has its
            // own window, so an outgoing job can still owe the peer a translation.
            if !first.mine { jobs.removeValue(forKey: first.id) }
        }
        if channel.node == .local { translate(row, fallback: false) }
    }
    private func translate(_ item: LineItem, fallback: Bool) {
        guard let index = lines.firstIndex(where: { $0.id == item.id }) else { return }
        lines[index].translationState = .working
        let key = item.id, task = UUID(), session = generation
        let mine = item.mine, sequence = item.sequence
        jobs[key] = task
        let finish: (String?) -> Void = { [weak self] value in
            guard let self, self.generation == session, self.screen == .chat,
                  let channel = self.channel, self.jobs[key] == task else { return }
            self.jobs.removeValue(forKey: key)
            do {
                var result = Conversation.usableTranslation(value)
                if mine {
                    if self.queue.count > 480 { result = nil }
                    if try !channel.attach(sequence, translation: result) { result = nil }
                    try self.flush()
                } else if result == nil, !fallback, channel.hasBackup, try channel.askBackup(sequence) {
                    try self.flush()
                    return
                }
                guard let index = self.lines.firstIndex(where: { $0.id == key }) else { return }
                self.lines[index].translationState = result.map(TranslationState.done) ?? .failed
            } catch { self.badLink() }
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 25) { finish(nil) }
        packs.translate(item.text, from: item.mine ? language : peerLanguage,
                        to: item.mine ? peerLanguage : language, completion: finish)
    }
    private func receive(_ data: Data) {
        guard let channel, !closing else { return }
        do {
            let event = try channel.consume(data)
            try flush()
            guard let event else { return }
            switch event {
            case .ready(let language):
                elapsed = Int(((now - (started ?? now)) * 1000).rounded())
                peerLanguage = language
                switch channel.node {
                case .local: role = tr("本机负责双向翻译", "This phone translates both ways")
                case .peer: role = tr("对方负责双向翻译", "Peer translates both ways")
                case .none:
                    role = Languages.model(language) == Languages.model(self.language)
                        ? tr("相同语言 · 直接聊天","Same language")
                        : tr("缺少离线包 · 仅传原文","Missing packs · Originals only")
                }
                if channel.peerOpus { role += " · OPUS-MT" }
                standby = channel.hasBackup
                screen = .chat
            case .text(let id, let text):
                append(LineItem(text: text, mine: false, sequence: id, created: now))
            case .translation(let id, let value, let opus):
                if let index = lines.firstIndex(where: { !$0.mine && $0.sequence == id }) {
                    if value == nil, channel.hasBackup, channel.node == .peer {
                        translate(lines[index], fallback: true)
                    } else {
                        lines[index].fromOpus = opus
                        lines[index].translationState = value.map(TranslationState.done) ?? .failed
                    }
                }
            case .backup(let id):
                if let row = lines.first(where: { $0.mine && $0.sequence == id }) {
                    translate(row, fallback: true)
                } else {
                    try channel.attach(id, translation: nil)
                    try flush()
                }
            case .receipt(let id):
                if let index = lines.firstIndex(where: { $0.mine && $0.sequence == id }) {
                    let ms = Int(((now - lines[index].created) * 1000).rounded())
                    lines[index].roundTrip = ms
                }
            case .left:
                fail(tr("对方已结束聊天。本次会话已清空。", "The other person ended this chat. Messages cleared."))
            }
        } catch { badLink() }
    }
    private func flush() throws {
        guard let channel else { throw WireError.invalid }
        let new = channel.drain()
        if queue.isEmpty && !writing { lastActivity = now }
        queue.append(contentsOf: new)
        guard queue.count <= 640 else { throw WireError.busy }
        available = channel.canSend && !closing
        pump()
    }
    private func pump() {
        guard !writing, !pumping else { return }
        pumping = true
        defer { pumping = false }
        if isHost, let manager = peripheralManager, let hostedPipe, let subscriber {
            while let data = queue.first {
                guard manager.updateValue(data, for: hostedPipe, onSubscribedCentrals: [subscriber]) else { return }
                lastActivity = now
                queue.removeFirst()
            }
        } else if !isHost, let target, let txPipe, let data = queue.first {
            writing = true; lastActivity = now
            queue.removeFirst()
            target.writeValue(data, for: txPipe, type: .withResponse)
            return
        }
        if closing && queue.isEmpty {
            let token = generation
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { [weak self] in
                if self?.generation == token { self?.home() }
            }
        }
    }
}

extension LinkModel: CBCentralManagerDelegate, CBPeripheralDelegate {
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        guard central === centralManager else { return }
        guard central.state == .poweredOn else { radioProblem(central.state); return }
        guard ticket == nil, !central.isScanning else { return }
        screen = .scan
        deadline = now + 90
        central.scanForPeripherals(withServices: nil,
                                   options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
    }
    func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral,
                        advertisementData: [String: Any], rssi RSSI: NSNumber) {
        guard central === centralManager, target == nil,
              let ids = advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] else { return }
        if let serviceID {
            if ids.contains(serviceID) { connect(peripheral) }
        } else {
            for id in ids where id.data.count == 16 {
                if nearby.count >= 64, let oldest = nearby.min(by: { $0.value.1 < $1.value.1 }) {
                    nearby.removeValue(forKey: oldest.key)
                }
                nearby[id] = (peripheral, now)
            }
        }
    }
    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        guard central === centralManager, peripheral === target, let serviceID else { return }
        status = tr("正在查找服务", "Finding the chat service")
        peripheral.discoverServices([serviceID])
    }
    func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        if central === centralManager && peripheral === target { disconnected() }
    }
    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        if central === centralManager && peripheral === target { disconnected() }
    }
    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        guard peripheral === target else { return }
        guard error == nil, let serviceID, let service = peripheral.services?.first(where: { $0.uuid == serviceID })
        else { badLink(); return }
        peripheral.discoverCharacteristics([pipeID], for: service)
    }
    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        guard peripheral === target else { return }
        guard error == nil, let ch = service.characteristics?.first(where: { $0.uuid == pipeID }),
              ch.properties.contains(.write), ch.properties.contains(.notify) else { badLink(); return }
        txPipe = ch
        peripheral.setNotifyValue(true, for: ch)
    }
    func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic,
                    error: Error?) {
        guard peripheral === target, characteristic === txPipe else { return }
        guard error == nil, characteristic.isNotifying, let channel else { badLink(); return }
        status = tr("正在验证连接", "Checking the connection")
        do { try channel.start(); try flush() } catch { badLink() }
    }
    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        guard peripheral === target, characteristic === txPipe else { return }
        guard error == nil, let data = characteristic.value else { badLink(); return }
        receive(data)
    }
    func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        guard peripheral === target, characteristic === txPipe else { return }
        guard error == nil else { disconnected(); return }
        writing = false
        pump()
    }
    func peripheral(_ peripheral: CBPeripheral, didModifyServices invalidatedServices: [CBService]) {
        guard peripheral === target, let serviceID else { return }
        if invalidatedServices.contains(where: { $0.uuid == serviceID }) { disconnected() }
    }
}

extension LinkModel: CBPeripheralManagerDelegate {
    func peripheralManagerDidUpdateState(_ peripheral: CBPeripheralManager) {
        guard peripheral === peripheralManager else { return }
        guard peripheral.state == .poweredOn else { radioProblem(peripheral.state); return }
        guard ticket == nil else { return }
        let invite = Invitation()
        ticket = invite
        channel = Conversation(invite, host: true, language: language, canTranslate: packs.canTranslate)
        let service = CBMutableService(type: CBUUID(string: invite.service.uuidString), primary: true)
        let characteristic = CBMutableCharacteristic(type: pipeID, properties: [.write, .notify],
                                                      value: nil, permissions: [.writeable])
        hostedPipe = characteristic
        service.characteristics = [characteristic]
        deadline = now + 12
        peripheral.add(service)
    }
    func peripheralManager(_ peripheral: CBPeripheralManager, didAdd service: CBService, error: Error?) {
        guard peripheral === peripheralManager, let serviceID else { return }
        guard error == nil, service.uuid == serviceID else { badLink(); return }
        peripheral.startAdvertising([CBAdvertisementDataServiceUUIDsKey: [serviceID]])
    }
    func peripheralManagerDidStartAdvertising(_ peripheral: CBPeripheralManager, error: Error?) {
        guard peripheral === peripheralManager, let ticket, subscriber == nil else { return }
        guard error == nil else {
            fail(tr("广播未能启动，请换对方出码。", "Could not advertise. Please switch roles."))
            return
        }
        seconds = 90; deadline = now + 90
        code = ticket.encoded
        screen = .code
    }
    func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral,
                           didSubscribeTo characteristic: CBCharacteristic) {
        guard peripheral === peripheralManager, characteristic.uuid == pipeID, subscriber == nil else { return }
        subscriber = central
        peripheral.stopAdvertising()
        code = ""
        started = now; deadline = now + 15
        screen = .connecting
        status = tr("正在验证连接", "Checking the connection")
    }
    func peripheralManager(_ peripheral: CBPeripheralManager, central: CBCentral,
                           didUnsubscribeFrom characteristic: CBCharacteristic) {
        if peripheral === peripheralManager && central.identifier == subscriber?.identifier { disconnected() }
    }
    func peripheralManager(_ peripheral: CBPeripheralManager, didReceiveWrite requests: [CBATTRequest]) {
        guard peripheral === peripheralManager, let first = requests.first else { return }
        guard requests.allSatisfy({ request in
            request.central.identifier == subscriber?.identifier && request.characteristic.uuid == pipeID &&
            request.offset == 0 && (1...20).contains(request.value?.count ?? 0)
        }) else { peripheral.respond(to: first, withResult: .writeNotPermitted); return }
        peripheral.respond(to: first, withResult: .success)
        for request in requests {
            if let data = request.value { receive(data) }
        }
    }
    func peripheralManagerIsReady(toUpdateSubscribers peripheral: CBPeripheralManager) {
        if peripheral === peripheralManager { pump() }
    }
}
