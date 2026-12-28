import Foundation
import Combine
import Network
import MLKitCommon
import MLKitTranslate

/// One model per language on this device. Only explicit setup can initiate a download.
/// Incoming BLE packets cannot trigger a network request for a missing model.
final class OfflinePacks: ObservableObject {
    @Published private(set) var readyCodes = Set<String>()
    @Published private(set) var queued: [String] = []
    @Published private(set) var current: String?
    @Published private(set) var failed = Set<String>()
    @Published private(set) var removing = Set<String>()
    @Published private(set) var trips: Set<String>
    @Published private(set) var errorMessage: String?
    @Published private(set) var waiting = false
    private let monitor = NWPathMonitor()
    private var linkAvailable = false
    private var wifi = false
    private var mobile = false
    private var translators: [String: Translator] = [:]
    private var downloader: Translator?

    init() {
        let defaults = UserDefaults.standard
        trips = Set((defaults.stringArray(forKey: "travelLanguages") ?? []).filter(Languages.valid))
        refresh()
        monitor.pathUpdateHandler = { [weak self] path in
            DispatchQueue.main.async {
                guard let self else { return }
                self.linkAvailable = path.status == .satisfied
                self.wifi = path.usesInterfaceType(.wifi) && !path.isExpensive
                self.next()
            }
        }
        monitor.start(queue: DispatchQueue(label: "app.neartalk.connectivity"))
        if defaults.bool(forKey: "preparePacks"), let primary = defaults.string(forKey: "myLanguage") {
            prepare(primary: primary, trips: trips, allowMobile: false)
        }
    }
    deinit { monitor.cancel() }
    func refresh() {
        let models = ModelManager.modelManager().downloadedTranslateModels
        readyCodes = Set(models.map { $0.language.rawValue })
        readyCodes.insert("en")
        failed.subtract(readyCodes)
    }
    func ready(_ code: String) -> Bool {
        let raw = Languages.model(code)
        return readyCodes.contains(raw) && !removing.contains(raw)
    }
    func canTranslate(_ source: String, _ target: String) -> Bool {
        Languages.model(source) != Languages.model(target) && ready(source) && ready(target)
    }
    func status(_ code: String) -> String {
        let raw = Languages.model(code)
        if raw == "en" { return tr("已内置","Built in") }
        if ready(code) { return tr("离线可用","Ready") }
        if removing.contains(raw) { return tr("删除中…","Deleting…") }
        if raw == current { return tr("下载中…","Downloading…") }
        if queued.contains(raw) {
            if waiting { return mobile ? tr("等待网络","Waiting for service") : tr("等待 Wi-Fi","Waiting for Wi-Fi") }
            return tr("排队中","Queued")
        }
        if failed.contains(raw) { return tr("下载失败，请重试","Retry needed") }
        return tr("未下载","Not installed")
    }
    func summary(_ primary: String) -> String {
        let codes = Set(trips.union([primary]).map(Languages.model))
        if codes == ["en"] { return tr("英语已内置 · 添加语言","English built in · Add packs") }
        if !codes.isDisjoint(with: failed) { return tr("下载失败，轻点重试","Tap to retry download") }
        let count = codes.filter { ready($0) }.count
        if count == codes.count { return tr("离线可用 · \(count) 种语言","\(count) ready for offline use") }
        if waiting { return mobile ? tr("等待网络","Waiting for service") : tr("等待 Wi-Fi","Waiting for Wi-Fi") }
        if current != nil || !queued.isEmpty { return tr("下载中","Downloading") + " · \(count)/\(codes.count)" }
        return tr("设置离线翻译","Set up offline translation")
    }
    func save(primary: String, trips: Set<String>, download: Bool, allowMobile: Bool) {
        let defaults = UserDefaults.standard
        self.trips = trips
        defaults.set(Array(trips), forKey: "travelLanguages")
        defaults.set(true, forKey: "profileConfigured")
        defaults.set(download, forKey: "preparePacks")
        if download { prepare(primary: primary, trips: trips, allowMobile: allowMobile) }
        else { queued = []; waiting = false }
    }
    private func prepare(primary: String, trips: Set<String>, allowMobile: Bool) {
        mobile = allowMobile
        var seen = Set<String>()
        let tags = [primary] + trips.sorted()
        queued = tags.map(Languages.model).filter {
            !ready($0) && seen.insert($0).inserted && current != $0 && !removing.contains($0)
        }
        failed.subtract(queued)
        next()
    }
    private func next() {
        guard current == nil else { return }
        waiting = !queued.isEmpty && (!linkAvailable || (!mobile && !wifi))
        guard !waiting, !queued.isEmpty else { return }
        let code = queued.removeFirst()
        if ready(code) || removing.contains(code) { next(); return }
        current = code
        let options = TranslatorOptions(sourceLanguage: .english, targetLanguage: TranslateLanguage(rawValue: code))
        let engine = Translator.translator(options: options)
        downloader = engine
        let conditions = ModelDownloadConditions(allowsCellularAccess: mobile, allowsBackgroundDownloading: true)
        engine.downloadModelIfNeeded(with: conditions) { [weak self] error in
            DispatchQueue.main.async {
                guard let self else { return }
                self.downloader = nil
                self.current = nil
                self.refresh()
                if error != nil || !self.ready(code) { self.failed.insert(code) }
                self.next()
            }
        }
    }
    func remove(_ language: String) {
        let code = Languages.model(language)
        guard code != "en", ready(code) else { return }
        releaseEngines()
        removing.insert(code)
        errorMessage = nil
        let model = TranslateRemoteModel.translateRemoteModel(language: TranslateLanguage(rawValue: code))
        ModelManager.modelManager().deleteDownloadedModel(model) { [weak self] error in
            DispatchQueue.main.async {
                guard let self else { return }
                self.removing.remove(code)
                if error == nil { UserDefaults.standard.set(false, forKey: "preparePacks") }
                else { self.errorMessage = tr("删除失败，请重试","Could not remove the pack") }
                self.refresh()
            }
        }
    }
    func releaseEngines() { translators.removeAll() }
    func translate(_ text: String, from: String, to: String, completion: @escaping (String?) -> Void) {
        guard canTranslate(from, to) else { completion(nil); return }
        let src = Languages.model(from), dst = Languages.model(to), key = src + "-" + dst
        let options = TranslatorOptions(sourceLanguage: TranslateLanguage(rawValue: src),
                                        targetLanguage: TranslateLanguage(rawValue: dst))
        let engine = translators[key] ?? Translator.translator(options: options)
        translators[key] = engine
        engine.translate(text) { result, error in
            let clean = result?.trimmingCharacters(in: .whitespacesAndNewlines)
            DispatchQueue.main.async {
                guard error == nil, let clean, !clean.isEmpty,
                      clean.utf8.count <= Conversation.maxTranslation else { completion(nil); return }
                completion(clean)
            }
        }
    }
}
