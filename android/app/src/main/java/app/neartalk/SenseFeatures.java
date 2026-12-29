package app.neartalk;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Arrays;

/**
 * Speech front end for the pinned 16 kHz SenseVoiceSmall model.
 * Parameter references: huggingface.co/FunAudioLLM/SenseVoiceSmall/blob/main/config.yaml
 * and the feature settings in k2-fsa/sherpa-onnx (offline-recognizer-sense-voice-impl.h).
 * All signal processing here is Java, with no platform microphone or native FFT dependency.
 */
final class SenseFeatures {
    static final int RATE=16000, FRAME=400, STEP=160, MEL=80, STACK=7, STRIDE=6, DIM=MEL*STACK;
    private static final int FFT=512, HALF=FFT/2;
    private static final int[] REVERSE=new int[FFT];
    private static final double[] COS=new double[HALF], SIN=new double[HALF];
    private static final float[] WINDOW=new float[FRAME];
    private static final int[] START=new int[MEL];
    private static final float[][] FILTERS=new float[MEL][];

    static {
        for(int i=0;i<FRAME;i++) WINDOW[i]=(float)(0.54-0.46*Math.cos(2*Math.PI*i/(FRAME-1)));
        for(int i=0;i<FFT;i++) REVERSE[i]=Integer.reverse(i) >>> (32-Integer.numberOfTrailingZeros(FFT));
        for(int i=0;i<HALF;i++) {
            double phase=-2*Math.PI*i/FFT;
            COS[i]=Math.cos(phase);
            SIN[i]=Math.sin(phase);
        }
        // 80 overlapping triangular filters spaced uniformly on the mel scale, 20 Hz to Nyquist.
        double low=mel(20), gap=(mel(RATE/2)-low)/(MEL+1);
        for(int channel=0;channel<MEL;channel++) {
            int first=HALF, last=0;
            float[] weights=new float[HALF];
            for(int k=0;k<HALF;k++) {
                double bin=(mel((double)k*RATE/FFT)-low)/gap;
                double w=1-Math.abs(bin-channel-1);
                if(w>0) {
                    weights[k]=(float)w;
                    first=Math.min(first,k);
                    last=k+1;
                }
            }
            START[channel]=first;
            FILTERS[channel]=Arrays.copyOfRange(weights,first,last);
        }
    }

    private static double mel(double hz){return 1127.0*Math.log1p(hz/700.0);}

    static int rows(int samples){
        if(samples<FRAME)return 0;
        return 1+(samples-FRAME)/(STEP*STRIDE);
    }

    // One reusable FFT workspace plus a seven-frame ring. Never build a full spectrogram.
    private final double[] real=new double[FFT],imag=new double[FFT];
    private final float[] ring=new float[DIM];

    FloatBuffer extract(short[] pcm,float[] offset,float[] scale) {
        if(offset.length!=DIM || scale.length!=DIM)throw new IllegalArgumentException("Invalid CMVN");
        int rows=rows(pcm.length);
        FloatBuffer out=ByteBuffer.allocateDirect(rows*DIM*Float.BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        if(rows==0)return out;
        int last=(pcm.length-FRAME)/STEP;
        int next=0;
        for(int row=0;row<rows;row++) {
            int center=row*STRIDE;
            int right=Math.min(last,center+STACK/2);
            while(next<=right) {
                spectrum(pcm,next*STEP,(next%STACK)*MEL);
                next++;
            }
            // Repeat only the boundary frames, preserving alignment at both ends.
            for(int j=0;j<STACK;j++) {
                int f=Math.min(last,Math.max(0,center-STACK/2+j));
                int start=(f%STACK)*MEL;
                for(int k=0;k<MEL;k++) {
                    int pos=j*MEL+k;
                    out.put((ring[start+k]+offset[pos])*scale[pos]);
                }
            }
        }
        ((Buffer)out).flip(); // Keep the API 26 Buffer signature.
        return out;
    }

    private void spectrum(short[] pcm,int start,int dst){
        int sum=0;
        for(int i=0;i<FRAME;i++)sum+=pcm[start+i];
        float mean=(float)sum/FRAME, previous=pcm[start]-mean;
        // The model's normalize_samples=0 requires PCM16 magnitudes, not unit-amplitude audio.
        Arrays.fill(imag,0);
        for(int i=0;i<FRAME;i++) {
            float sample=pcm[start+i]-mean;
            real[REVERSE[i]]=(sample-0.97f*previous)*WINDOW[i];
            previous=sample;
        }
        for(int i=FRAME;i<FFT;i++) real[REVERSE[i]]=0;
        for(int width=2;width<=FFT;width*=2) {
            int half=width/2;
            for(int base=0;base<FFT;base+=width) {
                int w=0;
                for(int i=base;i<base+half;i++,w+=FFT/width) {
                    int j=i+half;
                    double x=real[j]*COS[w]-imag[j]*SIN[w];
                    double y=real[j]*SIN[w]+imag[j]*COS[w];
                    real[j]=real[i]-x;
                    imag[j]=imag[i]-y;
                    real[i]+=x;
                    imag[i]+=y;
                }
            }
        }
        for(int k=0;k<HALF;k++)real[k]=real[k]*real[k]+imag[k]*imag[k];
        for(int channel=0;channel<MEL;channel++) {
            float[] weights=FILTERS[channel];
            int from=START[channel];
            double energy=0;
            for(int i=0;i<weights.length;i++)energy+=real[from+i]*weights[i];
            ring[dst+channel]=(float)Math.log(Math.max(Math.ulp(1.0f),energy));
        }
    }
}
