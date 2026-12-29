import SwiftUI

private func languageLabel(_ code: String) -> String {
    if code == "zh-Hant" { return tr("繁体中文", "Chinese (繁體)") }
    if code == "zh-Hans" { return tr("简体中文", "Chinese (简体)") }
    let display = Locale(identifier: tr("zh-Hans", "en")).localizedString(forLanguageCode: code) ?? code
    let native = Languages.name(code)
    return display.lowercased() == native.lowercased() ? native : display + " · " + native
}

struct PackSummary: View {
    @ObservedObject var packs: OfflinePacks
    let primary: String
    var body: some View {
        Text(packs.summary(primary)).font(.caption)
    }
}

private struct Destination: Identifiable {
    let id: String
    let name: String
    let terms: String
    let codes: [String]
    static func read() -> [Destination] {
        guard let url = Bundle.main.url(forResource: "destinations", withExtension: "txt"),
              let text = try? String(contentsOf: url, encoding: .utf8) else { return [] }
        let zh = Locale(identifier: "zh-Hans"), en = Locale(identifier: "en")
        return text.split(separator: "\n").compactMap { line -> Destination? in
            let parts = line.split(separator: " ").map(String.init)
            guard let key = parts.first else { return nil }
            let a = zh.localizedString(forRegionCode: key) ?? key
            let b = en.localizedString(forRegionCode: key) ?? key
            return Destination(id: key, name: tr(a,b), terms: key + " " + a + " " + b,
                               codes: parts.dropFirst().filter(Languages.valid))
        }.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }
}

struct LanguageSettings: View {
    @ObservedObject var model: LinkModel
    @ObservedObject var packs: OfflinePacks
    @State private var primary: String
    @State private var trips: Set<String>
    @State private var allowMobile = false
    @State private var removeCode: String?
    @State private var confirmRemoval = false
    @Environment(\.dismiss) private var dismiss
    init(model: LinkModel) {
        self.model = model
        self.packs = model.packs
        _primary = State(initialValue: model.language)
        _trips = State(initialValue: model.packs.trips)
    }
    private var allCodes: [String] { Languages.all.map(\.code) }
    private var candidates: [String] {
        allCodes.filter { Languages.model($0) != Languages.model(primary) }
    }
    private var count: Int {
        Set(trips.union([primary]).map(Languages.model)).filter { !packs.ready($0) }.count
    }
    private func save(download: Bool) {
        model.language = primary
        packs.save(primary: primary, trips: trips, download: download, allowMobile: allowMobile)
        dismiss()
    }
    private func item(_ code: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(languageLabel(code)).foregroundColor(.primary)
            Text(packs.status(code)).font(.caption).foregroundColor(.secondary)
        }
    }
    private var preferences: some View {
        Section(tr("我的惯用语言", "My language")) {
            NavigationLink {
                LanguagePicker(codes: allCodes, selected: [primary]) { chosen in
                    primary = chosen
                    trips = trips.filter { Languages.model($0) != Languages.model(chosen) }
                }
            } label: { item(primary) }
        }
    }
    private var travel: some View {
        Section {
            ForEach(candidates.filter { trips.contains($0) }, id: \.self) { tag in
                HStack {
                    item(tag)
                    Spacer()
                    Button(role: .destructive) { trips.remove(tag) } label: {
                        Image(systemName: "minus.circle").frame(minWidth: 40, minHeight: 38)
                    }.accessibilityLabel(tr("取消选择","Remove selection"))
                }
            }
            NavigationLink(tr("按目的地推荐","Choose a destination")) {
                DestinationPicker(primary: primary, trips: $trips)
            }
            NavigationLink(tr("直接选择语言","Choose languages")) {
                LanguagePicker(codes: candidates, selected: trips, multiple: true) { tag in
                    if trips.contains(tag) { trips.remove(tag) } else { trips.insert(tag) }
                }
            }
        } header: { Text(tr("出行时可能用到","Travel languages")) }
          footer: { Text(tr("只需一台手机备齐双方语言。目的地不会发给对方。","Only one phone needs both languages. Destinations stay private.")) }
    }
    private var management: some View {
        Section {
            NavigationLink(tr("管理已下载","Manage packs")) {
                List {
                    if let error = packs.errorMessage { Text(error).foregroundColor(.red) }
                    if packs.readyCodes.subtracting(["en"]).isEmpty {
                        Text(tr("暂无可删除的语言包。英语已内置。","No packs to remove. English is built in."))
                    }
                    ForEach(allCodes.filter { $0 != "en" && $0 != "zh-Hant" && packs.ready($0) }, id: \.self) { tag in
                        Button(role: .destructive) {
                            removeCode = tag
                            confirmRemoval = true
                        } label: { Label(languageLabel(tag), systemImage: "trash") }
                    }
                }
                .navigationTitle(tr("已下载的语言包","Downloaded packs"))
                .confirmationDialog(tr("删除这个离线包？","Remove this pack?"), isPresented: $confirmRemoval, titleVisibility: .visible) {
                    Button(tr("删除","Remove"), role: .destructive) {
                        if let removeCode { packs.remove(removeCode) }
                    }
                }
            }
            NavigationLink(tr("翻译说明","About translation")) {
                List {
                    Text(tr("本机使用 Google Translate。对方的安卓设备可提供 OPUS-MT 中英翻译。非英语语言之间可能经英语中转。请核对原文。Google 不对译文的准确性、可靠性、适销性、特定用途适用性或不侵权作任何明示或默示保证。","This device uses Google Translate. Android peers can provide English–Chinese translations with OPUS-MT. Non-English pairs may use English as an intermediate. Check the original. Google makes no express or implied warranties of accuracy, reliability, merchantability, suitability, or non-infringement for translated text."))
                    Link("OPUS-MT · Helsinki-NLP", destination: URL(string: "https://github.com/Helsinki-NLP/OPUS-MT")!)
                    Link("Google Translate", destination: URL(string: "https://cloud.google.com/translate")!)
                    Link(tr("免责声明","Disclaimer"), destination: URL(string: "https://cloud.google.com/translate/attribution#disclaimer")!)
                    Link(tr("ML Kit 使用条款","ML Kit terms"), destination: URL(string: "https://developers.google.com/ml-kit/terms")!)
                }.navigationTitle(tr("翻译说明","About translation"))
            }
        } footer: {
            Text(tr("中文繁简共用一个模型，译文可能使用简体。翻译在设备上完成。下载和 SDK 统计需要联网。","Chinese variants share a model. Output may be simplified. Translation is local. Downloads and SDK metrics use the network."))
        }
    }
    var body: some View {
        NavigationStack {
            Form {
                preferences
                travel
                if count > 0 {
                    Section {
                        Toggle(tr("允许本次使用流量","Allow cellular data this time"), isOn: $allowMobile)
                    } footer: {
                        Text(tr("待下载 \(count) 个语言包，约 \(count * 30) MB。默认使用 Wi-Fi。","About \(count * 30) MB for \(count) packs. Wi-Fi by default."))
                    }
                }
                management
            }
            .safeAreaInset(edge: .bottom) {
                VStack(spacing: 10) {
                    Button(tr("保存并准备离线包","Save & prepare packs")) { save(download: true) }
                        .buttonStyle(.borderedProminent).controlSize(.large)
                    Button(tr("保存语言，暂不下载","Continue without downloading")) { save(download: false) }
                        .frame(minHeight: 38)
                }.frame(maxWidth: .infinity).padding(.vertical, 10).background(.regularMaterial)
            }
            .navigationTitle(tr("语言与离线包","Languages & packs"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(tr("取消","Cancel")) { dismiss() }
                }
            }
        }
    }
}

private struct LanguagePicker: View {
    let codes: [String]
    @State var selected: Set<String>
    var multiple = false
    let choose: (String) -> Void
    @State private var query = ""
    @Environment(\.dismiss) private var dismiss
    private var visible: [String] {
        codes.filter { code in
            let a = Locale(identifier: "zh-Hans").localizedString(forLanguageCode: code) ?? ""
            let b = Locale(identifier: "en").localizedString(forLanguageCode: code) ?? ""
            let full = [code, languageLabel(code), a, b].joined(separator: " ")
            return query.isEmpty || full.localizedCaseInsensitiveContains(query)
        }
    }
    var body: some View {
        List(visible, id: \.self) { code in
            Button {
                choose(code)
                if multiple {
                    if selected.contains(code) { selected.remove(code) } else { selected.insert(code) }
                } else { dismiss() }
            } label: {
                HStack {
                    Text(languageLabel(code)).foregroundColor(.primary)
                    Spacer()
                    if selected.contains(code) { Image(systemName: "checkmark") }
                }.frame(minHeight: 36)
            }
        }.searchable(text: $query, prompt: tr("搜索语言","Search languages"))
            .navigationTitle(multiple ? tr("出行语言","Travel languages") : tr("我的惯用语言","My language"))
    }
}

private struct DestinationPicker: View {
    let primary: String
    @Binding var trips: Set<String>
    @State private var query = ""
    @State private var choice: Destination?
    @Environment(\.dismiss) private var dismiss
    private let entries = Destination.read()
    var body: some View {
        List(entries.filter { query.isEmpty || $0.terms.localizedCaseInsensitiveContains(query) }) { place in
            Button(place.name) { choice = place }
        }
        .searchable(text: $query, prompt: tr("搜索国家或地区","Find a country or region"))
        .navigationTitle(tr("选择目的地","Destination"))
        .sheet(item: $choice) { place in
            let options = place.codes.filter { Languages.model($0) != Languages.model(primary) }
            Suggestions(title: place.name, options: options, selected: Set(options)) { selected in
                trips.subtract(options)
                trips.formUnion(selected)
                choice = nil
                dismiss()
            }
        }
    }
}

private struct Suggestions: View {
    let title: String
    let options: [String]
    @State var selected: Set<String>
    let apply: (Set<String>) -> Void
    var body: some View {
        NavigationStack {
            List {
                if options.isEmpty {
                    Text(tr("没有额外推荐。可以直接从语言列表选择。","No additional suggestions. Choose languages directly."))
                }
                ForEach(options, id: \.self) { tag in
                    Toggle(languageLabel(tag), isOn: Binding(get: { selected.contains(tag) }, set: {
                        if $0 { selected.insert(tag) } else { selected.remove(tag) }
                    }))
                }
            }.navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(tr("确定","Done")) { apply(selected) }
                }
            }
        }.presentationDetents([.medium, .large])
    }
}
