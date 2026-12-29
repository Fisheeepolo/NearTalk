package app.neartalk;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Local inference for csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17.
 * Input/output contract: export-onnx.py and the model's custom metadata. No audio logging.
 * The four initial logits describe language, emotion, event and text normalization.
 */
final class SenseVoice implements AutoCloseable {
    static final int MAX_SAMPLES=30*SenseFeatures.RATE;
    private static final int VOCAB=25055, PREFIX=4;
    private static final long[] ONE={1};
    private final OrtEnvironment env;
    private final OrtSession session;
    private final SenseFeatures features=new SenseFeatures();
    private final float[] offset,scale;
    private final Map<String,Integer> languages=new HashMap<>();
    private final int textNorm;
    private final String[] words;
    private final float[] scores=new float[VOCAB];
    private final Workspace workspace;
    private boolean closed;

    // All operations, including resizing, take place on the same inference worker.
    // A view can be reused only after its previous native tensors have closed.
    static class Workspace implements AutoCloseable {
        private ByteBuffer storage;
        ByteBuffer allocate(int bytes){return ByteBuffer.allocateDirect(bytes);}
        void free(ByteBuffer buffer){}

        final FloatBuffer view(int frames){
            if(frames<=0 || frames>SenseFeatures.rows(MAX_SAMPLES)+PREFIX)
                throw new IllegalArgumentException("Invalid speech output length");
            int size=frames*VOCAB;
            if(storage==null || storage.capacity()/Float.BYTES<size){
                close();
                int capacity=(frames+31)/32*32*VOCAB;
                storage=allocate(capacity*Float.BYTES);
            }
            FloatBuffer view=storage.order(ByteOrder.nativeOrder()).asFloatBuffer();
            ((Buffer)view).limit(size);
            return view;
        }
        @Override public final void close(){
            if(storage==null)return;
            ByteBuffer old=storage;
            storage=null;
            free(old);
        }
    }

    SenseVoice(File dir,int threads) throws Exception {
        this(dir,threads,new Workspace());
    }
    SenseVoice(File dir,int threads,Workspace workspace) throws Exception {
        this.workspace=workspace;
        if(threads<1)throw new IllegalArgumentException("Invalid thread count");
        words=readTokens(new File(dir,"tokens.txt"));
        env=OrtEnvironment.getEnvironment();
        env.setTelemetry(false);
        try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(Math.min(4,threads));
            options.setInterOpNumThreads(1);
            options.setMemoryPatternOptimization(false);
            options.setCPUArenaAllocator(false);
            options.addConfigEntry("session.intra_op.allow_spinning","0");
            session=env.createSession(new File(dir,"model.int8.onnx").getPath(),options);
        }
        try {
            Map<String,String> meta=session.getMetadata().getCustomMetadata();
            if(!"sense_voice_ctc".equals(meta.get("model_type")) || !"0".equals(meta.get("normalize_samples"))
                    || number(meta,"lfr_window_size")!=SenseFeatures.STACK
                    || number(meta,"lfr_window_shift")!=SenseFeatures.STRIDE || number(meta,"vocab_size")!=VOCAB)
                throw new IOException("Incompatible speech model");
            for(String lang:new String[]{"zh","en","ja","ko","yue"})languages.put(lang,number(meta,"lang_"+lang));
            textNorm=number(meta,"with_itn");
            offset=vector(meta.get("neg_mean"),false);
            scale=vector(meta.get("inv_stddev"),true);
        } catch(Exception | LinkageError | OutOfMemoryError failure) {
            try {session.close();} catch(OrtException ignored) {}
            throw failure;
        }
    }

    private static int number(Map<String,String> meta,String key) throws IOException {
        try {return Integer.parseInt(meta.get(key));}
        catch(NumberFormatException e){throw new IOException("Missing speech metadata: "+key,e);}
    }

    static float[] vector(String values,boolean positive) throws IOException {
        String[] fields=values==null?new String[0]:values.split(",",-1);
        if(fields.length!=SenseFeatures.DIM)throw new IOException("Invalid normalization size");
        float[] result=new float[fields.length];
        for(int i=0;i<result.length;i++){
            try {result[i]=Float.parseFloat(fields[i]);}
            catch(NumberFormatException e){throw new IOException("Invalid normalization number",e);}
            if(!Float.isFinite(result[i]) || (positive && result[i]<=0))
                throw new IOException("Invalid normalization value");
        }
        return result;
    }

    static String[] readTokens(File file) throws IOException {
        if(file.length()>2_000_000L)throw new IOException("Unexpected token file size");
        String[] table=new String[VOCAB];
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(new FileInputStream(file),StandardCharsets.UTF_8))) {
            int id=0;
            for(String line;(line=reader.readLine())!=null;id++) {
                int p=line.lastIndexOf(' ');
                if(p<=0 || id>=VOCAB || !line.substring(p+1).equals(Integer.toString(id)))
                    throw new IOException("Invalid speech token index");
                String token=line.substring(0,p);
                if(id==0 && !"<unk>".equals(token))throw new IOException("Invalid speech blank");
                if(id>2 && !(token.startsWith("<|") && token.endsWith("|>")))
                    table[id]=token.replace('▁',' ');
            }
            if(id!=VOCAB)throw new IOException("Incomplete speech token list");
        }
        return table;
    }

    // Silence is also checked by a separate activity detector before this engine is called.
    static boolean usable(short[] pcm) {
        if(pcm==null || pcm.length>MAX_SAMPLES)throw new IllegalArgumentException("Invalid recording length");
        if(pcm.length<SenseFeatures.RATE/10)return false;
        for(int i=1;i<pcm.length;i++)if(pcm[i]!=pcm[0])return true;
        return false;
    }

    synchronized String recognize(short[] pcm,String language) throws Exception {
        if(closed)throw new IllegalStateException("Speech engine closed");
        Integer code=languages.get(language);
        if(code==null)throw new IllegalArgumentException("Unsupported speech language");
        if(!usable(pcm))return "";
        int rows=SenseFeatures.rows(pcm.length);
        FloatBuffer input=features.extract(pcm,offset,scale);
        int frames=rows+PREFIX;
        // ORT writes straight to a reusable buffer. getFloatBuffer() would copy the entire
        // output (~25 MB at 15 s), and a multidimensional Java array would duplicate it again.
        FloatBuffer prediction=workspace.view(frames);
        try(OnnxTensor x=OnnxTensor.createTensor(env,input,new long[]{1,rows,SenseFeatures.DIM});
            OnnxTensor length=integer(rows);
            OnnxTensor lang=integer(code);
            OnnxTensor norm=integer(textNorm);
            OnnxTensor logits=OnnxTensor.createTensor(env,prediction,new long[]{1,frames,VOCAB})) {
            Map<String,OnnxTensor> tensors=new HashMap<>();
            tensors.put("x",x);
            tensors.put("x_length",length);
            tensors.put("language",lang);
            tensors.put("text_norm",norm);
            try(OrtSession.Result ignored=session.run(tensors,Collections.singletonMap("logits",logits))) {
                ((Buffer)prediction).position(PREFIX*VOCAB);
                return decode(prediction,words,scores);
            }
        }
    }

    private OnnxTensor integer(int n) throws OrtException {
        return OnnxTensor.createTensor(env,IntBuffer.wrap(new int[]{n}),ONE);
    }

    // Greedy CTC. A blank separates two legitimate occurrences of the same token.
    static String decode(FloatBuffer logits,String[] tokens,float[] row) {
        if(row.length==0 || tokens.length!=row.length || logits.remaining()%row.length!=0)
            throw new IllegalArgumentException("Invalid CTC data");
        StringBuilder result=new StringBuilder();
        int previous=-1;
        while(logits.hasRemaining()) {
            logits.get(row);
            int best=0;
            for(int i=1;i<row.length;i++)if(row[i]>row[best])best=i;
            if(best!=0 && best!=previous && tokens[best]!=null)result.append(tokens[best]);
            previous=best;
        }
        // The normalization head can emit a bare stop even for a very brief click.
        for(int i=0;i<result.length();) {
            int cp=result.codePointAt(i);
            if(Character.isLetterOrDigit(cp))return result.toString().trim();
            i+=Character.charCount(cp);
        }
        return "";
    }

    @Override public synchronized void close() {
        if(closed)return;
        closed=true;
        try {session.close();}
        catch(OrtException e){throw new IllegalStateException("Speech session close failed",e);}
        finally {workspace.close();}
    }
}
