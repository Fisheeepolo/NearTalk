package app.neartalk;

import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.activity.ComponentActivity;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class QrCamera {
    static Bitmap draw(String ticket) throws WriterException {
        BitMatrix b=new QRCodeWriter().encode(ticket,BarcodeFormat.QR_CODE,740,740,
            Collections.singletonMap(EncodeHintType.ERROR_CORRECTION,ErrorCorrectionLevel.M));
        int w=b.getWidth();
        int[] pixels=new int[w*w];
        for(int y=0;y<w;y++) for(int x=0;x<w;x++)
            pixels[y*w+x]=b.get(x,y)?0xff082f2d:Color.WHITE;
        return Bitmap.createBitmap(pixels,w,w,Bitmap.Config.ARGB_8888);
    }

    private final ComponentActivity owner;
    private final QRCodeReader reader=new QRCodeReader();
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final Consumer<String> found;
    private ProcessCameraProvider provider;
    private volatile boolean closed;
    private byte[] mono;

    QrCamera(ComponentActivity owner,Consumer<String> found) {this.owner=owner;this.found=found;}
    void start(PreviewView surface,Runnable error) {
        ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(owner);
        future.addListener(()->{
            if(closed) return;
            try {
                provider=future.get();
                Preview preview=new Preview.Builder().build();
                preview.setSurfaceProvider(surface.getSurfaceProvider());
                ImageAnalysis analysis=new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                analysis.setAnalyzer(executor,this::read);
                CameraSelector selector=provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)?
                        CameraSelector.DEFAULT_BACK_CAMERA:CameraSelector.DEFAULT_FRONT_CAMERA;
                Camera camera=provider.bindToLifecycle(owner,selector,preview,analysis);
                surface.setOnClickListener(v->{
                    MeteringPoint point=surface.getMeteringPointFactory().createPoint(v.getWidth()/2f,v.getHeight()/2f);
                    camera.getCameraControl().startFocusAndMetering(new FocusMeteringAction.Builder(point).build());
                });
                camera.getCameraInfo().getCameraState().observe(owner,state->{
                    if(!closed && state.getError()!=null && state.getError().getCode()==CameraState.ERROR_CAMERA_DISABLED)
                        error.run();
                });
            }catch(Exception ex){if(!closed) error.run();}
        },ContextCompat.getMainExecutor(owner));
    }
    private void read(ImageProxy image) {
        try {
            if(closed) return;
            int w=image.getWidth(), h=image.getHeight();
            ImageProxy.PlaneProxy plane=image.getPlanes()[0];
            ByteBuffer buf=plane.getBuffer().duplicate();
            int start=buf.position(),stride=plane.getRowStride(),step=plane.getPixelStride();
            if(mono==null || mono.length!=w*h) mono=new byte[w*h];
            for(int y=0;y<h;y++) {
                int row=start+y*stride;
                if(step==1){buf.position(row);buf.get(mono,y*w,w);}
                else for(int x=0;x<w;x++) mono[y*w+x]=buf.get(row+x*step);
            }
            LuminanceSource pixels=new PlanarYUVLuminanceSource(mono,w,h,0,0,w,h,false);
            Result result=reader.decode(new BinaryBitmap(new HybridBinarizer(pixels)),
                    Collections.singletonMap(DecodeHintType.TRY_HARDER,Boolean.TRUE));
            String value=result.getText();
            owner.runOnUiThread(()->{if(!closed) found.accept(value);});
        }catch(ReaderException | RuntimeException ignored){
            // Most frames have no complete QR code.
        }finally{ reader.reset();image.close(); }
    }
    void close(){
        closed=true;
        if(provider!=null) provider.unbindAll();
        executor.shutdownNow();
    }
}
