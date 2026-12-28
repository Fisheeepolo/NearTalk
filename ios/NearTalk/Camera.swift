import AVFoundation
import SwiftUI
import CoreImage

struct CodePicture: View {
    let code: String
    private let bitmap: UIImage?
    init(code: String) {
        self.code = code
        bitmap = Self.draw(code)
    }
    private static func draw(_ value: String) -> UIImage? {
        guard let filter = CIFilter(name: "CIQRCodeGenerator") else { return nil }
        filter.setValue(Data(value.utf8), forKey: "inputMessage")
        filter.setValue("M", forKey: "inputCorrectionLevel")
        guard let result = filter.outputImage else { return nil }
        let large = result.transformed(by: CGAffineTransform(scaleX: 16, y: 16))
        guard let cg = CIContext().createCGImage(large, from: large.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
    var body: some View {
        if let bitmap {
            Image(uiImage: bitmap).interpolation(.none).resizable().scaledToFit()
                .padding(26).background(.white, in: RoundedRectangle(cornerRadius: 22))
                .accessibilityLabel(tr("一次性连接码", "One-time code"))
        } else {
            Text(tr("无法生成二维码，请返回重试。", "Cannot create a code. Please try again."))
        }
    }
}

final class CameraPreview: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    var preview: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    override func layoutSubviews() {
        super.layoutSubviews()
        guard let connection = preview.connection, connection.isVideoOrientationSupported else { return }
        switch window?.windowScene?.interfaceOrientation {
        case .landscapeLeft: connection.videoOrientation = .landscapeLeft
        case .landscapeRight: connection.videoOrientation = .landscapeRight
        case .portraitUpsideDown: connection.videoOrientation = .portraitUpsideDown
        default: connection.videoOrientation = .portrait
        }
    }
}

struct Scanner: UIViewRepresentable {
    var found: (String) -> Void
    var denied: () -> Void
    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIView(context: Context) -> CameraPreview {
        let view = CameraPreview()
        view.backgroundColor = .black
        view.preview.videoGravity = .resizeAspectFill
        view.preview.session = context.coordinator.session
        context.coordinator.start()
        return view
    }
    func updateUIView(_ view: CameraPreview, context: Context) {}
    static func dismantleUIView(_ view: CameraPreview, coordinator: Coordinator) {
        view.preview.session = nil
        coordinator.stop()
    }
    final class Coordinator: NSObject, AVCaptureMetadataOutputObjectsDelegate {
        let session = AVCaptureSession()
        private let queue = DispatchQueue(label: "app.neartalk.camera")
        private var active = true
        private let scanner: Scanner
        init(_ scanner: Scanner) { self.scanner = scanner }
        func start() {
            AVCaptureDevice.requestAccess(for: .video) { [weak self] granted in
                DispatchQueue.main.async {
                    guard let self, self.active else { return }
                    guard granted else { self.scanner.denied(); return }
                    self.queue.async { [weak self] in self?.configure() }
                }
            }
        }
        private func configure() {
            guard let camera = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
                    ?? AVCaptureDevice.default(for: .video),
                  let input = try? AVCaptureDeviceInput(device: camera),
                  session.canAddInput(input) else { unavailable(); return }
            session.beginConfiguration()
            session.addInput(input)
            let output = AVCaptureMetadataOutput()
            guard session.canAddOutput(output) else { session.commitConfiguration(); unavailable(); return }
            session.addOutput(output)
            guard output.availableMetadataObjectTypes.contains(.qr) else {
                session.commitConfiguration(); unavailable(); return
            }
            output.setMetadataObjectsDelegate(self, queue: .main)
            output.metadataObjectTypes = [.qr]
            session.commitConfiguration()
            session.startRunning()
        }
        private func unavailable() {
            DispatchQueue.main.async { [weak self] in
                if let self, self.active { self.scanner.denied() }
            }
        }
        func stop() {
            active = false
            queue.async { [session] in
                if session.isRunning { session.stopRunning() }
            }
        }
        func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput metadataObjects: [AVMetadataObject],
                            from connection: AVCaptureConnection) {
            guard active else { return }
            for case let code as AVMetadataMachineReadableCodeObject in metadataObjects {
                if let value = code.stringValue { scanner.found(value) }
            }
        }
    }
}
