import SwiftUI
import UIKit

@main
struct NearTalkApp: App {
    @StateObject private var link = LinkModel()
    @Environment(\.scenePhase) private var phase
    var body: some Scene {
        WindowGroup {
            NearView(model: link)
                .preferredColorScheme(.light)
                .onChange(of: phase) { value in
                    if value == .background { link.applicationInBackground() }
                }
        }
    }
}

private extension Color {
    static let paper = Color(red: 0.965, green: 0.973, blue: 0.957)
    static let ink = Color(red: 0.063, green: 0.18, blue: 0.165)
    static let forest = Color(red: 0.027, green: 0.34, blue: 0.306)
    static let foliage = Color(red: 0.03, green: 0.385, blue: 0.34)
    static let leaf = Color(red: 0.75, green: 0.97, blue: 0.61)
    static let mintWash = Color(red: 0.88, green: 0.957, blue: 0.914)
    static let captionInk = Color(red: 0.31, green: 0.40, blue: 0.38)
    static let rule = Color(red: 0.84, green: 0.89, blue: 0.86)
}

private struct WideButton: View {
    var title: String
    var icon: String?
    var primary = true
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 11) {
                if let icon { Image(systemName: icon).font(.title3) }
                Text(title).font(.headline)
            }.frame(maxWidth: .infinity, minHeight: 56)
                .foregroundColor(primary ? .white : .forest)
                .background(primary ? Color.foliage : Color.white,
                            in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 18).stroke(primary ? Color.clear : .rule))
        }.buttonStyle(.plain)
    }
}

private struct TwoPhones: View {
    private func phone(_ icon: String, tint: Color) -> some View {
        RoundedRectangle(cornerRadius: 14).fill(tint).frame(width: 70, height: 119)
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(.white, lineWidth: 4))
            .overlay(alignment: .top) { Capsule().frame(width: 23, height: 4).padding(.top, 6) }
            .overlay(alignment: .bottom) { Capsule().frame(width: 21, height: 2).padding(.bottom, 6) }
            .overlay(Image(systemName: icon).font(.system(size: 38, weight: .semibold)))
            .foregroundColor(.ink)
    }
    var body: some View {
        ZStack {
            ForEach(0..<3, id: \.self) { index in
                Circle().stroke(.white.opacity(0.15), lineWidth: 1)
                    .frame(width: CGFloat(144 + index * 57), height: CGFloat(144 + index * 57))
            }
            HStack(spacing: 9) {
                phone("qrcode", tint: .mintWash).rotationEffect(.degrees(-11))
                Image(systemName: "arrow.left.arrow.right").font(.headline).foregroundColor(.ink)
                    .frame(width: 36, height: 36).background(Color.leaf, in: Circle())
                phone("bubble.left.and.bubble.right.fill", tint: .leaf).rotationEffect(.degrees(11))
            }
            Image(systemName: "sparkle").foregroundColor(.leaf).offset(x: -123, y: -37)
            Image(systemName: "sparkle").foregroundColor(.leaf).offset(x: 123, y: 39)
        }.frame(maxWidth: .infinity).frame(height: 176).background(Color.forest)
            .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous)).accessibilityHidden(true)
    }
}

struct NearView: View {
    @ObservedObject var model: LinkModel
    @State private var languages = !UserDefaults.standard.bool(forKey: "profileConfigured")
    @State private var leave = false
    @FocusState private var editing: Bool
    private var languageName: String { Languages.name(model.language) }
    var body: some View {
        ZStack {
            Color.paper.ignoresSafeArea()
            if model.screen == .chat {
                chat
            } else {
                GeometryReader { geo in
                    ScrollView {
                        VStack(spacing: 0) {
                            if model.screen == .home { home }
                            else { joining }
                        }.padding(.horizontal, 22).padding(.vertical, 14)
                            .frame(maxWidth: 530, minHeight: geo.size.height)
                            .frame(maxWidth: .infinity)
                    }.scrollIndicators(.hidden)
                }
            }
        }.tint(.foliage).foregroundColor(.ink)
            .onChange(of: model.screen) { value in
                if value != .chat { leave = false; editing = false }
            }
            .sheet(isPresented: $languages) { languageSheet }
            .alert(tr("结束这次聊天？","End this chat?"), isPresented: $leave) {
                Button(tr("结束","End"), role: .destructive) { model.leave() }
                Button(tr("取消","Cancel"), role: .cancel) {}
            } message: { Text(tr("断开连接并清空本机聊天内容。","Disconnect and clear messages on this phone.")) }
    }
    private var languageSheet: some View {
        LanguageSettings(model: model).tint(.foliage)
    }
    @ViewBuilder private var home: some View {
        HStack {
            Image(systemName: "bubble.left.and.bubble.right.fill").foregroundColor(.leaf)
                .frame(width: 37, height: 37).background(Color.forest, in: RoundedRectangle(cornerRadius: 12))
            Text("NearTalk").font(.title2.bold())
            Spacer()
            HStack(spacing: 6) {
                Circle().fill(Color.foliage).frame(width: 7, height: 7)
                Text(tr("离线直连","Offline")).font(.caption.bold()).foregroundColor(.forest)
            }.padding(.horizontal, 11).padding(.vertical, 7).background(Color.mintWash, in: Capsule())
        }
        Spacer(minLength: 24)
        TwoPhones()
        Text(tr("面对面聊天","Chat face to face")).font(.title.bold()).padding(.top, 24)
        help(tr("一人出示连接码，另一人用 NearTalk 扫码。","One person shows a code. The other scans it in NearTalk."))
        Spacer(minLength: 26)
        Button { languages = true } label: {
            HStack {
                Image(systemName: "globe").foregroundColor(.captionInk)
                VStack(alignment: .leading, spacing: 4) {
                    Text(tr("语言与离线包","Languages & packs")).fontWeight(.semibold).foregroundColor(.ink)
                    PackSummary(packs: model.packs, primary: model.language)
                }
                Spacer()
                Text(languageName).fontWeight(.semibold)
                Image(systemName: "chevron.right").font(.caption)
            }.font(.subheadline).padding(16)
                .background(.white, in: RoundedRectangle(cornerRadius: 16))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.rule))
        }
        WideButton(title: tr("出示连接码","Show my code"), icon: "qrcode") {
            model.begin(host: true)
        }.padding(.top, 18)
        WideButton(title: tr("扫一扫","Scan a code"), icon: "qrcode.viewfinder", primary: false) {
            model.begin(host: false)
        }.padding(.top, 11)
        Spacer(minLength: 24)
        Label(tr("仅用蓝牙连接 · 不保存聊天记录","Bluetooth only · No saved chat history"), systemImage: "lock")
            .font(.caption).foregroundColor(.captionInk)
    }
    private func help(_ string: String) -> some View {
        Text(string).font(.subheadline).foregroundColor(.captionInk).multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true).padding(.top, 10)
    }
    @ViewBuilder private var joining: some View {
        ZStack {
            Text("NearTalk").font(.headline)
            HStack {
                Button(action: model.home) {
                    Image(systemName: "chevron.left").frame(width: 44, height: 44)
                }.accessibilityLabel(tr("返回","Back"))
                Spacer()
            }
        }
        Spacer(minLength: 22)
        switch model.screen {
        case .code:
            Text(tr("请对方扫一扫","Ready to scan")).font(.title2.bold())
            help(tr("让对方打开 NearTalk，点击「扫一扫」。","Ask the other person to tap Scan a code."))
            CodePicture(code: model.code).frame(maxWidth: 320).padding(.vertical, 22)
            Text(tr("等待扫码  ·  \(model.seconds) 秒","Waiting  ·  \(model.seconds) s"))
                .font(.headline.monospacedDigit()).foregroundColor(.foliage)
            help(tr("只给眼前的人看，切勿转发二维码。","Keep this code private. Never forward it."))
        case .scan:
            Text(tr("对准对方的连接码","Scan their NearTalk code")).font(.title2.bold())
            Scanner(found: model.scanned, denied: model.cameraFailed)
                .aspectRatio(1, contentMode: .fit).frame(maxWidth: 350)
                .clipShape(RoundedRectangle(cornerRadius: 22))
                .overlay(Image(systemName: "viewfinder").resizable().scaledToFit()
                    .fontWeight(.ultraLight).foregroundColor(.leaf).padding(36).allowsHitTesting(false))
                .padding(.vertical, 22)
            help(model.badCode ? tr("请扫描 NearTalk 生成的连接码","Use a code created in NearTalk") :
                    tr("正在寻找附近的连接码…","Looking for a nearby code…"))
        case .connecting:
            ProgressView().controlSize(.large)
            Text(model.status).font(.title2.bold()).padding(.top, 22)
            help(tr("请保持两台手机靠近，停留在此页面。","Keep both phones close and NearTalk open."))
        case .failure:
            Image(systemName: "info.circle").font(.largeTitle).foregroundColor(.forest)
            help(model.reason)
            if model.showSettings {
                Button(tr("系统设置","Open settings")) {
                    if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                }.padding(.top, 16)
            }
        default: EmptyView()
        }
        Spacer(minLength: 28)
        if model.screen == .failure {
            WideButton(title: tr("重试","Try again")) { model.begin(host: model.isHost) }.padding(.bottom, 12)
        }
        WideButton(title: model.screen == .failure ? tr("返回首页","Back to home") : tr("取消","Cancel"),
                   primary: false, action: model.home)
    }
    private var chat: some View {
        VStack(spacing: 12) {
            HStack {
                Circle().fill(Color.foliage).frame(width: 9, height: 9)
                Text(tr("已连接","Connected")).font(.title2.bold())
                Spacer()
                Button(tr("结束","End")) { leave = true }
                    .font(.headline).frame(minWidth: 70, minHeight: 44)
                    .background(.white, in: RoundedRectangle(cornerRadius: 16))
            }
            VStack(spacing: 6) {
                let peer = Languages.name(model.peerLanguage)
                Text(tr("我用 \(languageName)   /   对方用 \(peer)", "Me · \(languageName)   /   Peer · \(peer)"))
                    .font(.subheadline.bold()).foregroundColor(.forest)
                let prefix = model.isHost ? tr("双向验证 ","Handshake ") : tr("扫码后连接 ","Scan to chat ")
                Text(model.role).font(.subheadline.bold()).foregroundColor(.foliage)
                Text(prefix + "\(model.elapsed) ms" + (model.standby ? tr(" · 有备用翻译"," · Backup ready") : ""))
                    .font(.caption).foregroundColor(.captionInk)
            }.multilineTextAlignment(.center).padding(12).frame(maxWidth: .infinity)
                .background(Color.mintWash, in: RoundedRectangle(cornerRadius: 16))
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 13) {
                        Label(tr("端到端加密 · 退出后清空","Encrypted · Cleared on exit"), systemImage: "lock")
                            .font(.caption).foregroundColor(.captionInk)
                        ForEach(model.lines) { line in
                            MessageBubble(item: line)
                        }
                        Color.clear.frame(height: 1).id("bottom")
                    }.padding(.vertical, 5)
                }.scrollDismissesKeyboard(.interactively)
                    .onChange(of: model.lines.last?.id) { _ in proxy.scrollTo("bottom", anchor: .bottom) }
                    .onChange(of: model.lines.last?.translationState) { _ in proxy.scrollTo("bottom", anchor: .bottom) }
                    .onChange(of: editing) { showing in
                        if showing {
                            DispatchQueue.main.asyncAfter(deadline: .now() + 0.32) { proxy.scrollTo("bottom", anchor: .bottom) }
                        }
                    }
            }
            Button {
                model.send(Languages.example(model.language), clearDraft: false)
            } label: {
                Label(tr("发送测试消息","Send test message"), systemImage: "checkmark")
                    .font(.subheadline.bold()).padding(.horizontal, 16).frame(minHeight: 44)
                    .background(.white, in: Capsule()).overlay(Capsule().stroke(Color.rule))
            }.disabled(!model.available)
            if model.draft.utf8.count > Conversation.maxBytes {
                Text(tr("这条消息超过 600 字节，请分开发送。","Please split messages above 600 UTF-8 bytes."))
                    .font(.caption).foregroundColor(.red)
            }
            HStack {
                TextField(tr("输入消息","Message"), text: $model.draft, axis: .vertical)
                    .focused($editing).lineLimit(1...3).padding(14)
                    .background(.white, in: RoundedRectangle(cornerRadius: 20))
                    .overlay(RoundedRectangle(cornerRadius: 20).stroke(Color.rule))
                Button { model.send(model.draft, clearDraft: true) } label: {
                    Image(systemName: "arrow.up").font(.title3.bold()).foregroundColor(.white)
                        .frame(width: 50, height: 50).background(Color.foliage, in: Circle())
                }.accessibilityLabel(tr("发送","Send"))
                    .disabled(!model.available || model.draft.utf8.count > Conversation.maxBytes ||
                              Conversation.trimmed(model.draft).isEmpty)
            }
        }.padding(.horizontal, 20).padding(.vertical, 12).frame(maxWidth: 530)
    }
}

private struct MessageBubble: View {
    let item: LineItem
    var body: some View {
        VStack(alignment: item.mine ? .trailing : .leading, spacing: 4) {
            VStack(alignment: .leading, spacing: 6) {
                if case .done(let value) = item.translationState {
                    Text(verbatim: item.mine ? item.text : value)
                    Text(verbatim: item.mine ? value : item.text)
                        .font(.subheadline).foregroundColor(item.mine ? .mintWash : .captionInk)
                    if item.fromOpus {
                        Text("OPUS-MT · Helsinki-NLP").font(.caption)
                    } else {
                        Image("Attribution").resizable().scaledToFit().frame(width: 176, height: 16)
                            .padding(5).background(.white, in: RoundedRectangle(cornerRadius: 5))
                            .accessibilityLabel("Powered by Google Translate")
                    }
                } else {
                    Text(verbatim: item.text)
                    if item.translationState == .working {
                        Text(tr("翻译中…","Translating…")).font(.caption)
                    } else if item.translationState == .failed {
                        Text(tr("未能翻译 · 保留原文","Translation unavailable")).font(.caption)
                    }
                }
            }.foregroundColor(item.mine ? .white : .ink).padding(13)
                .background(item.mine ? Color.foliage : .white, in: RoundedRectangle(cornerRadius: 17))
            if item.mine {
                if let ms = item.roundTrip {
                    Text(tr("已送达  ·  往返 \(ms) ms", "Delivered  ·  RTT \(ms) ms"))
                        .font(.caption).foregroundColor(.captionInk)
                } else {
                    Text(tr("发送中…","Sending…")).font(.caption).foregroundColor(.captionInk)
                }
            }
        }.padding(item.mine ? .leading : .trailing, 42)
            .frame(maxWidth: .infinity, alignment: item.mine ? .trailing : .leading)
    }
}
