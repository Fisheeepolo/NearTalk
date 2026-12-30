package app.neartalk;

import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import android.os.Build;
import java.util.Arrays;

/** ONNX Runtime settings shared by translation, dictation and speech detection. */
final class OnDeviceOrt {
    private OnDeviceOrt() {}

    static void configure(OrtSession.SessionOptions options, int threads) throws OrtException {
        options.setIntraOpNumThreads(threads);
        options.setInterOpNumThreads(1);
        options.addConfigEntry("session.intra_op.allow_spinning", "0");
        // Android's arm64 emulator can report SME2 yet trap on RDSVL during
        // KleidiAI weight packing. Keep the default CPU kernels on real devices.
        if ("ranchu".equals(Build.HARDWARE) && Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a")) {
            options.addConfigEntry("mlas.disable_kleidiai", "1");
        }
    }
}
