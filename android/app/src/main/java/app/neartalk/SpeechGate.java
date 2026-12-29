package app.neartalk;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.io.File;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Silero VAD v6.3. Checks a whole 16 kHz mono recording without cropping it. */
final class SpeechGate implements AutoCloseable {
    private static final int RATE=16000, STEP=512, HISTORY=64, STATE=256;
    private static final int MIN_SAMPLES=RATE*160/1000;
    private static final float THRESHOLD=0.50f;

    private final OrtEnvironment env;
    private OrtSession session;

    SpeechGate(File model) throws OrtException {
        env=OrtEnvironment.getEnvironment();
        env.setTelemetry(false);
        try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
            options.setIntraOpNumThreads(1);
            options.setInterOpNumThreads(1);
            options.addConfigEntry("session.intra_op.allow_spinning","0");
            session=env.createSession(model.getAbsolutePath(),options);
        }
    }

    private static FloatBuffer direct(int size) {
        return ByteBuffer.allocateDirect(size*Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    private static FloatBuffer reset(FloatBuffer buffer) {
        // Use the Buffer signature shared by older Android and desktop JDKs.
        ((Buffer)buffer).rewind();
        return buffer;
    }

    // Keep all recurrence local to this button press. Reuse the native tensors
    // for every step, including on long stretches of silence.
    synchronized boolean hasSpeech(short[] pcm) throws Exception {
        if(session==null)throw new IllegalStateException("Speech gate is closed");
        if(pcm==null || pcm.length<MIN_SAMPLES)return false;
        FloatBuffer audio=direct(HISTORY+STEP), state=direct(STATE), next=direct(STATE), score=direct(1);
        try(OnnxTensor x=OnnxTensor.createTensor(env,audio,new long[]{1,HISTORY+STEP});
            OnnxTensor h=OnnxTensor.createTensor(env,state,new long[]{2,1,STATE/2});
            OnnxTensor sr=OnnxTensor.createTensor(env,(long)RATE);
            OnnxTensor p=OnnxTensor.createTensor(env,score,new long[]{1,1});
            OnnxTensor hNext=OnnxTensor.createTensor(env,next,new long[]{2,1,STATE/2})){
            Map<String,OnnxTensor> inputs=new HashMap<>(),outputs=new HashMap<>();
            inputs.put("input",x);
            inputs.put("state",h);
            inputs.put("sr",sr);
            outputs.put("output",p);
            outputs.put("stateN",hNext);
            return detect(pcm,window->{
                reset(audio).put(window);
                try(OrtSession.Result result=session.run(inputs,outputs)){
                    if(result.size()!=2)throw new IllegalStateException("Incomplete VAD output");
                    reset(state).put(reset(next));
                    return score.get(0);
                }
            });
        }
    }

    interface Probability { float read(float[] window) throws Exception; }

    // One decision for each new 32 ms of audio. The preceding 4 ms are context
    // only. Never count either the context or a padded tail as extra speech.
    static boolean detect(short[] pcm,Probability probability) throws Exception {
        if(pcm==null || pcm.length<MIN_SAMPLES)return false;
        float[] window=new float[HISTORY+STEP];
        int duration=0;
        for(int offset=0;offset<pcm.length;){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            int real=Math.min(STEP,pcm.length-offset);
            for(int i=0;i<real;i++)window[HISTORY+i]=pcm[offset+i]/32768f;
            if(real<STEP)Arrays.fill(window,HISTORY+real,window.length,0f);
            float value=probability.read(window);
            if(!(value>=0f && value<=1f))throw new IllegalStateException("Invalid speech probability");
            duration=value>=THRESHOLD?duration+real:0;
            if(duration>=MIN_SAMPLES)return true;
            System.arraycopy(window,STEP,window,0,HISTORY);
            offset+=real;
        }
        return false;
    }

    @Override public synchronized void close() {
        OrtSession current=session;
        session=null;
        if(current!=null)try{current.close();}
        catch(OrtException e){throw new IllegalStateException("Cannot close speech gate",e);}
    }
}
