package app.neartalk;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

/** JVM-only checks. These never open a microphone, session or real model. */
public final class SenseVoiceTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();

    @Test public void outputIsReusedUntilResizeAndReleasedExactlyOnce(){
        class Tracked extends SenseVoice.Workspace {
            int allocations,frees;
            ByteBuffer current;
            @Override ByteBuffer allocate(int bytes){
                assertNull(current);
                allocations++;
                return current=super.allocate(bytes);
            }
            @Override void free(ByteBuffer buffer){
                assertSame(current,buffer);
                current=null;
                frees++;
            }
        }
        Tracked out=new Tracked();
        FloatBuffer first=out.view(30);
        assertTrue(first.isDirect());
        assertEquals(ByteOrder.nativeOrder(),first.order());
        first.position(90);
        assertEquals(0,out.view(5).position());
        assertEquals(5*25055,out.view(5).remaining());
        assertEquals(1,out.allocations);
        assertEquals(0,out.frees);
        int longTurn=SenseFeatures.rows(VoiceFlow.MAX_SAMPLES)+4;
        assertEquals(longTurn*25055,out.view(longTurn).remaining());
        assertEquals(2,out.allocations);
        assertEquals(1,out.frees);
        out.close();out.close();
        assertNull(out.current);
        assertEquals(2,out.frees);
        assertThrows(IllegalArgumentException.class,()->out.view(-1));
        assertThrows(IllegalArgumentException.class,()->out.view(Integer.MAX_VALUE));
    }

    @Test public void blanksAndControlsSeparateTokensWithoutLeakingTags() {
        String[] words={null," 很","好"," now","!",null};
        int[] path={0,5,5,1,1,2,0,2,2,3,3,4,0,5};
        float[] output=new float[words.length*path.length];
        java.util.Arrays.fill(output,-12f);
        for(int i=0;i<path.length;i++)output[i*words.length+path[i]]=-0.1f;
        assertEquals("很好好 now!",SenseVoice.decode(FloatBuffer.wrap(output),words,new float[words.length]));
        assertEquals("",SenseVoice.decode(FloatBuffer.allocate(6),words,new float[6]));
        assertEquals("",SenseVoice.decode(FloatBuffer.wrap(new float[]{0,0,0,0,1,0}),words,new float[6]));
        assertEquals("7",SenseVoice.decode(FloatBuffer.wrap(new float[]{0,1}),new String[]{null,"7"},new float[2]));
        assertThrows(IllegalArgumentException.class,()->SenseVoice.decode(FloatBuffer.allocate(7),words,new float[6]));
    }

    @Test public void handlesTinySilenceAndDurationLimit() {
        short[] shortClip=new short[1599];
        shortClip[87]=100;
        assertFalse(SenseVoice.usable(shortClip));
        short[] clip=new short[1600];
        java.util.Arrays.fill(clip,(short)12);
        assertFalse(SenseVoice.usable(clip));
        clip[1500]=-30;
        assertTrue(SenseVoice.usable(clip));
        assertFalse(SenseVoice.usable(new short[30*16000]));
        assertThrows(IllegalArgumentException.class,()->SenseVoice.usable(new short[30*16000+1]));
        assertThrows(IllegalArgumentException.class,()->SenseVoice.usable(null));
    }

    @Test public void checksNormalizationSizeAndFiniteValues() throws Exception {
        String values=String.join(",",Collections.nCopies(560,"0.142"));
        assertEquals(560,SenseVoice.vector(values,true).length);
        assertThrows(IOException.class,()->SenseVoice.vector(null,true));
        assertThrows(IOException.class,()->SenseVoice.vector(values+",0",true));
        assertThrows(IOException.class,()->SenseVoice.vector(values.replaceFirst("0.142","NaN"),false));
        assertThrows(IOException.class,()->SenseVoice.vector(values.replaceFirst("0.142","Infinity"),true));
        assertThrows(IOException.class,()->SenseVoice.vector(values.replaceFirst("0.142","-0.1"),true));
        assertThrows(IOException.class,()->SenseVoice.vector(values.replaceFirst("0.142","zero"),false));
    }

    @Test public void checksTokenOrderingAndKeepsLiteralSymbols() throws Exception {
        File f=tmp.newFile("tokens.txt");
        String[] head={"<unk>","<s>","</s>","▁Good","bye","<","<|Speech|>","汉","▁","<|NEUTRAL|>","한","語"};
        try(BufferedWriter w=Files.newBufferedWriter(f.toPath(),StandardCharsets.UTF_8)) {
            for(int i=0;i<25055;i++)w.write((i<head.length?head[i]:"t"+i)+" "+i+"\n");
        }
        String[] table=SenseVoice.readTokens(f);
        for(int i:new int[]{0,1,2,6,9})assertNull(table[i]);
        assertEquals(" Good",table[3]);
        assertEquals("<",table[5]);
        assertEquals(" ",table[8]);
        assertEquals("한",table[10]);
        assertEquals("語",table[11]);
        for(String invalid:new String[]{"", "bad 0\n", "<unk> 0\n", "<unk> 0\n<bad> 2\n", "x\n"}) {
            Files.write(f.toPath(),invalid.getBytes(StandardCharsets.UTF_8));
            assertThrows(IOException.class,()->SenseVoice.readTokens(f));
        }
    }
}
