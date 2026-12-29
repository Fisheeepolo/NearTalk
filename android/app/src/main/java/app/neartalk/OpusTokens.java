package app.neartalk;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

/**
 * Restricted to our two pinned OPUS exports. A small unigram Viterbi decoder.
 * NFKC and whitespace handling approximate SentencePiece. Not a full replacement
 * for its normalization rules, unknown Unicode sequences, or arbitrary other tokenizers.
 */
final class OpusTokens {
    private record Token(int number, float score) {}
    private final HashMap<String,Token> source=new HashMap<>(46000);
    private final String[] target;
    private float worst=0;
    private int largest;
    private static String string(DataInputStream stream) throws IOException {
        byte[] b=new byte[stream.readUnsignedShort()];
        stream.readFully(b);
        return new String(b,StandardCharsets.UTF_8);
    }
    public OpusTokens(File file) throws IOException {
        try (DataInputStream stream=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            if (stream.readInt()!=65001) throw new IOException("Wrong OPUS vocabulary");
            target=new String[65001];
            for(int i=0;i<target.length;i++) target[i]=string(stream);
            int size=stream.readInt();
            if (size!=31997) throw new IOException("Wrong SentencePiece file");
            for(int i=0;i<size;i++) {
                String piece=string(stream);
                int id=stream.readInt();
                float score=stream.readFloat();
                if(id<0 || id>=65001 || piece.isEmpty()) throw new IOException("Invalid token");
                source.put(piece,new Token(id,score));
                largest=Math.max(piece.length(),largest);
                worst=Math.min(score,worst);
            }
        }
    }
    public long[] encode(String input) {
        if (input.length()>600) throw new IllegalArgumentException("Only short chats");
        String s=Normalizer.normalize(input,Normalizer.Form.NFKC)
            .replaceAll("[\\s\\p{Z}]+"," ").trim().replace(' ','▁');
        if (s.isEmpty()) throw new IllegalArgumentException("Empty message");
        s="▁"+s;
        int n=s.length();
        float[] best=new float[n+1];
        Arrays.fill(best,Float.NEGATIVE_INFINITY);
        best[0]=0;
        int[] prev=new int[n+1], token=new int[n+1];
        for(int i=0;i<n;i++) {
            if (best[i]==Float.NEGATIVE_INFINITY) continue;
            int one=i+Character.charCount(s.codePointAt(i));
            boolean found=false;
            for(int j=one;j<=Math.min(n,i+largest);j++) {
                Token p=source.get(s.substring(i,j));
                if (p==null) continue;
                if (j==one) found=true;
                float value=best[i]+p.score();
                if(value>best[j]) {
                    best[j]=value; prev[j]=i; token[j]=p.number();
                }
            }
            if (!found && best[i]+worst-10>best[one]) {
                best[one]=best[i]+worst-10; prev[one]=i; token[one]=-1;
            }
        }
        long[] reversed=new long[n+1];
        int used=0;
        for(int i=n;i>0;) {
            int end=i;
            if (token[i]>=0) {
                reversed[used++]=token[i];
                i=prev[i];
            } else {
                // SentencePiece returns the original surface for out-of-vocabulary spans.
                // Some spans still exist in Marian's shared, bilingual vocabulary.
                while(i>0 && token[i]<0) i=prev[i];
                String unknown=s.substring(i,end);
                int id=1;
                for(int j=2;j<target.length-1;j++) {
                    if(unknown.equals(target[j])) {id=j;break;}
                }
                reversed[used++]=id;
            }
        }
        if (used>96) throw new IllegalArgumentException("Source too long for OPUS");
        long[] ids=new long[used+1];
        for (int i=0;i<used;i++) ids[i]=reversed[used-1-i];
        ids[used]=0;
        return ids;
    }
    public String decode(int[] tokens) {
        StringBuilder text=new StringBuilder();
        for (int x:tokens) {
            if(x==0 || x==65000) break;
            text.append(x==1?" ⁇ ":target[x]);
        }
        return text.toString().replace('▁',' ').trim();
    }
}
