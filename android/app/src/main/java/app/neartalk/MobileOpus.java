package app.neartalk;

import ai.onnxruntime.*;
import java.io.File;
import java.io.IOException;
import java.nio.*;
import java.util.*;

/**
 * CPU inference for the two pinned Marian OPUS-MT models.
 * A session is owned by one translation worker. Inputs are local text only.
 * No application messages, transport or service calls are handled in this class.
 */
final class MobileOpus implements AutoCloseable {
    private static final int VOCAB=65001, PAD=65000, EOS=0, SIZE=512, HEADS=8, LAYERS=6, LIMIT=65;
    private final OrtEnvironment env;
    private final OrtSession encoder, decoder;
    private final OpusTokens tokens;
    private final String sourceLanguage;
    private static final int beam=4;
    private static final String[] KEYS={"decoder.key","decoder.value","encoder.key","encoder.value"};

    MobileOpus(File dir, String lang, int threads) throws IOException,OrtException {
        if(!("en".equals(lang) || "zh".equals(lang)))
            throw new IllegalArgumentException("Unexpected language");
        sourceLanguage=lang;
        tokens=new OpusTokens(new File(dir,lang+".dict"));
        env=OrtEnvironment.getEnvironment();
        env.setTelemetry(false);
        try(OrtSession.SessionOptions opts=new OrtSession.SessionOptions()) {
            opts.setIntraOpNumThreads(threads);
            opts.setInterOpNumThreads(1);
            opts.setMemoryPatternOptimization(false);
            opts.setCPUArenaAllocator(false);
            opts.addConfigEntry("session.intra_op.allow_spinning","0");
            encoder=env.createSession(new File(dir,lang+"-encoder.onnx").getPath(),opts);
            try {
                decoder=env.createSession(new File(dir,lang+"-decoder.onnx").getPath(),opts);
            } catch (OrtException | RuntimeException | LinkageError | OutOfMemoryError err) {
                encoder.close();
                throw err;
            }
        }
    }
    @Override public void close() throws OrtException {
        try { decoder.close(); } finally { encoder.close(); }
    }

    private final class Inputs implements AutoCloseable {
        final Map<String,OnnxTensor> map=new HashMap<>();
        void longs(String key,long[] data,long... shape) throws OrtException {
            map.put(key,OnnxTensor.createTensor(env,LongBuffer.wrap(data),shape));
        }
        void floats(String key,float[] data,long... shape) throws OrtException {
            map.put(key,OnnxTensor.createTensor(env,FloatBuffer.wrap(data),shape));
        }
        void bool(String key,boolean value) throws OrtException {
            map.put(key,OnnxTensor.createTensor(env,new boolean[]{value}));
        }
        @Override public void close() { for (OnnxTensor tensor:map.values()) tensor.close(); }
    }
    private static float[] values(OrtSession.Result result,String name) {
        FloatBuffer b=((OnnxTensor)result.get(name).orElseThrow(IllegalStateException::new)).getFloatBuffer();
        float[] value=new float[b.remaining()];
        b.get(value);
        return value;
    }
    private static long[] ones(int n) {long[] a=new long[n]; Arrays.fill(a,1L);return a;}
    private static float[] reorder(float[] input,int[] parents,int stride) {
        float[] array=new float[parents.length*stride];
        for(int i=0;i<parents.length;i++)
            System.arraycopy(input,parents[i]*stride,array,i*stride,stride);
        return array;
    }
    private record Hypothesis(int[] path, float score) {}
    private record Candidate(int parent,int id,float score) {}
    private static int[] extend(int[] path,int id) {
        int[] y=Arrays.copyOf(path,path.length+1);
        y[path.length]=id;
        return y;
    }
    // Retain the top 2*beam global candidates after log-softmax on each row.
    private Candidate[] best(float[] logits,List<Hypothesis> alive) {
        int rows=alive.size();
        Candidate[] top=new Candidate[2*beam];
        int n=0;
        float threshold=Float.NEGATIVE_INFINITY;
        for (int b=0;b<rows;b++) {
            int offset=b*VOCAB;
            float max=Float.NEGATIVE_INFINITY;
            for(int j=0;j<PAD;j++) max=Math.max(max,logits[offset+j]);
            double sum=0;
            for(int j=0;j<PAD;j++) sum+=Math.exp(logits[offset+j]-max);
            float logSum=(float)Math.log(sum), prior=alive.get(b).score();
            for(int j=0;j<PAD;j++) {
                float score=logits[offset+j]-max-logSum+prior;
                if(score<=threshold) continue;
                int p=Math.min(n,top.length-1);
                while(p>0 && top[p-1].score()<score) {
                    top[p]=top[p-1];
                    p--;
                }
                top[p]=new Candidate(b,j,score);
                if (n<top.length) n++;
                if (n==top.length) threshold=top[n-1].score();
            }
        }
        return top;
    }
    String translate(String text, java.util.function.BooleanSupplier cancelled) throws OrtException {
        if (cancelled.getAsBoolean()) return null;
        String fixed=OpusShortReplies.lookup(sourceLanguage,text);
        if(fixed!=null)return fixed;
        long[] ids=tokens.encode(text);
        float[] hidden;
        try (Inputs x=new Inputs()) {
            x.longs("input_ids",ids,1,ids.length);
            x.longs("attention_mask",ones(ids.length),1,ids.length);
            try (OrtSession.Result out=encoder.run(x.map)) {
                hidden=values(out,"last_hidden_state");
            }
        }
        List<Hypothesis> alive=new ArrayList<>(),finished=new ArrayList<>();
        alive.add(new Hypothesis(new int[0],0));
        Map<String,float[]> past=new HashMap<>();
        for (int step=0;step<LIMIT;step++) {
            if (cancelled.getAsBoolean()) return null;
            int batch=alive.size();
            long[] previous=new long[batch];
            for(int i=0;i<batch;i++) previous[i]=step==0?PAD:alive.get(i).path()[step-1];
            try (Inputs x=new Inputs()) {
                x.longs("encoder_attention_mask",ones(batch*ids.length),batch,ids.length);
                x.floats("encoder_hidden_states",hidden,batch,ids.length,SIZE);
                x.longs("input_ids",previous,batch,1);
                x.bool("use_cache_branch",step!=0);
                for(int i=0;i<LAYERS;i++) for(String type:KEYS) {
                    String k=i+"."+type;
                    // The unselected branch ignores a single dummy position on the first step.
                    int length=step==0?1:(type.startsWith("encoder")?ids.length:step);
                    x.floats("past_key_values."+k,step==0?new float[SIZE]:past.get(k),
                        batch,HEADS,length,SIZE/HEADS);
                }
                try (OrtSession.Result y=decoder.run(x.map)) {
                    Candidate[] top=best(values(y,"logits"),alive);
                    List<Hypothesis> next=new ArrayList<>();
                    int[] parents=new int[beam];
                    for(int rank=0;rank<top.length && next.size()<beam;rank++) {
                        Candidate c=top[rank];
                        int[] path=alive.get(c.parent()).path();
                        if(c.id()==EOS) {
                            if(rank<beam) finished.add(new Hypothesis(path,c.score()/(step+1)));
                        } else {
                            parents[next.size()]=c.parent();
                            next.add(new Hypothesis(extend(path,c.id()),c.score()));
                        }
                    }
                    if(finished.size()>=beam) {
                        finished.sort((a,b)->Float.compare(b.score(),a.score()));
                        if(finished.get(beam-1).score()>=top[0].score()/(step+1)) break;
                    }
                    if(next.isEmpty()) break;
                    if(next.size()!=beam) throw new IllegalStateException("Incomplete beam");
                    if(step==0) hidden=reorder(hidden,parents,ids.length*SIZE);
                    for(int i=0;i<LAYERS;i++) for(String type:KEYS) {
                        boolean cross=type.startsWith("encoder");
                        if(cross && step!=0) continue;
                        String k=i+"."+type;
                        float[] present=values(y,"present."+k);
                        past.put(k,reorder(present,parents,(cross?ids.length:step+1)*SIZE));
                    }
                    alive=next;
                }
            }
        }
        // Never display an unfinished sequence or an unrecognized token as a complete sentence.
        finished.sort((a,b)->Float.compare(b.score(),a.score()));
        for (Hypothesis h:finished) {
            String value=MessageChecks.singleSentence(text,tokens.decode(h.path()));
            if(!value.isEmpty() && !value.contains("⁇") && !MessageChecks.loops(text,value)) return value;
        }
        return null;
    }
}
