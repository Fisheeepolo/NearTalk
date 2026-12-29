package app.neartalk;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import static app.neartalk.Conversation.Node.*;
import app.neartalk.MessageChecks.Note;

public class OpusTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    static final class Link {
        final ConversationTest.Radio a=new ConversationTest.Radio(), b=new ConversationTest.Radio();
        final Conversation host,guest;
        Link(String langA, String langB, int rankA,int rankB,boolean old) throws Exception {
            a.capable=rankA==1;
            b.capable=rankB==1;
            a.opusCapable=rankA==2;
            b.opusCapable=rankB==2;
            String code=Wire.Invitation.create().encode();
            assertTrue(code.startsWith("NT3:"));
            assertNull(Wire.Invitation.parse("NT4:"+code.substring(4)));
            if(old)code="NT2:"+code.substring(4);
            host=new Conversation(Wire.Invitation.parse(code),true,langA,a);
            guest=new Conversation(Wire.Invitation.parse(code),false,langB,b);
            guest.start();
            pump();
            assertTrue(host.canSend() && guest.canSend());
            assertEquals(old,guest.legacy());
        }
        void pump() throws Exception {
            int limit=5000;
            while(!a.out.isEmpty() || !b.out.isEmpty()){
                assertTrue(--limit>0);
                if(!a.out.isEmpty())guest.consume(a.out.remove());
                if(!b.out.isEmpty())host.consume(b.out.remove());
            }
        }
    }

    @Test public void selectionMatrixBothLanguages() throws Exception {
        for(String first:List.of("en","zh-Hans"))for(int h=0;h<=2;h++)for(int g=0;g<=2;g++){
            Link link=new Link(first,first.equals("en")?"zh-Hans":"en",h,g,false);
            assertEquals(h+g==0?NONE:h>=g?LOCAL:PEER,link.host.node());
            assertEquals(h+g==0?NONE:h>=g?PEER:LOCAL,link.guest.node());
            assertEquals(h>0 && g>0,link.host.hasBackup());
            assertEquals(link.host.hasBackup(),link.guest.hasBackup());
            assertEquals(h==2 || g==2,link.host.prefersOpus());
            assertEquals(link.host.prefersOpus(),link.guest.prefersOpus());
            assertEquals(h==2,link.host.localOpus());
            assertEquals(g==2,link.guest.localOpus());
        }
    }
    @Test public void scopeAndLegacy() throws Exception {
        for(String lang:List.of("fr","zh-Hant","en")){
            Link p=new Link("en",lang,2,2,false);
            assertEquals(NONE,p.host.node());assertFalse(p.guest.prefersOpus());
        }
        Link old=new Link("en","zh-Hans",1,2,true);
        assertEquals(LOCAL,old.host.node());
        assertFalse(old.guest.localOpus());
        int id=old.host.sendText("Excuse me?",0);
        assertFalse(old.host.attach(id,"打扰一下",true));
        assertTrue(old.host.attach(id,"劳驾"));
        old.pump();
        assertEquals("劳驾",old.b.patches.get(id));
        assertTrue(old.b.opusIds.isEmpty());
    }
    @Test public void resultIsTaggedByActualProvider() throws Exception {
        Link p=new Link("zh-Hans","en",0,2,false);
        int first=p.guest.sendText("Where is it?",0);
        int second=p.guest.sendText("Hello",1);
        int third=p.guest.sendText("More",2);
        assertTrue(p.guest.attach(second,"你好",false)); // local ML Kit fallback
        assertTrue(p.guest.attach(first,"它在哪儿？",true));
        assertFalse(p.guest.attach(first,"duplicate",true));
        assertTrue(p.guest.attach(third,"x".repeat(Wire.MAX_TRANSLATION+1),true));
        p.pump();
        assertEquals(Set.of(first),p.a.opusIds);
        assertEquals("它在哪儿？",p.a.patches.get(first));
        assertEquals("你好",p.a.patches.get(second));
        assertTrue(p.a.patches.containsKey(third));assertNull(p.a.patches.get(third));
        assertEquals(3,p.b.acks.size());
    }
    @Test public void backupEitherProvider() throws Exception {
        for(int other:List.of(1,2)){
            Link p=new Link("en","zh-Hans",2,other,false);
            int id=p.guest.sendText("再见",0);p.pump();
            assertTrue(p.host.askBackup(id));p.pump();
            assertEquals(id,p.b.backupID);
            assertTrue(p.guest.attach(id,"Goodbye",other==2));
            p.pump();
            assertEquals("Goodbye",p.a.patches.get(id));
            assertEquals(other==2,p.a.opusIds.contains(id));
        }
    }
    @Test public void warningsNeverRewrite() {
        assertEquals(Note.AMBIGUOUS,MessageChecks.warning("  ExCuSe   me？","劳驾"));
        assertEquals(Note.NONE,MessageChecks.warning("Excuse me, where is the shop?","商店在哪里？"));
        assertEquals(Note.TONE,MessageChecks.warning("What an idiot!","真笨！"));
        assertEquals(Note.CURRENCY,MessageChecks.warning("36元","36 dollars"));
        assertEquals(Note.AMOUNT,MessageChecks.warning("36元","38 yuan"));
        assertEquals(Note.NONE,MessageChecks.warning("1,200.00 元","1200 yuan"));
        assertEquals(Note.AMOUNT,MessageChecks.warning("100 dollars","-100 美元"));
        assertEquals(Note.AMOUNT,MessageChecks.warning("10 USD then 20 EUR","20美元，再付10欧元"));
        assertEquals(Note.NONE,MessageChecks.warning("10 USD then 20 EUR","20欧元和10美元"));
        assertEquals(Note.NONE,MessageChecks.warning("-$5","-5 美元"));
        assertEquals(Note.NONE,MessageChecks.warning("The eurostar","欧洲之星"));
        assertTrue(MessageChecks.loops("Good morning","早上好。 早上好。 早上好。"));
        assertFalse(MessageChecks.loops("Ha ha ha","哈哈哈哈哈哈"));
        assertFalse(MessageChecks.loops("Hello","你好"));
        assertEquals("早上好。",MessageChecks.singleSentence("Good morning.","早上好。 早上好。 早上好。"));
        assertEquals("哈！哈！哈！",MessageChecks.singleSentence("Ha! Ha! Ha!","哈！哈！哈！"));
        assertEquals("one two one two one two",MessageChecks.singleSentence("你好","one two one two one two"));
    }
    private static InputStream stream(String s){
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }
    private static String manifest() throws Exception {
        StringBuilder s=new StringBuilder();
        String sha=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(new byte[]{97,98,99}));
        for(String lang:List.of("en","zh"))for(String suffix:List.of(".dict","-encoder.onnx","-decoder.onnx")){
            s.append(lang).append(suffix).append(" 3 ").append(sha).append(" ")
                    .append(suffix.endsWith("dict")?"-":"https://huggingface.co/Xenova/opus-mt-example").append('\n');
        }
        return s.toString();
    }
    @Test public void verifiedFilesOnly() throws Exception {
        File folder=temp.newFolder();
        String manifest=manifest();
        assertThrows(IOException.class,()->new ModelFiles(folder,stream(manifest.replace("en.dict","../x")),ModelFiles.Type.OPUS));
        assertThrows(IOException.class,()->new ModelFiles(folder,stream(manifest.replace("https:","http:")),ModelFiles.Type.OPUS));
        assertThrows(IOException.class,()->new ModelFiles(folder,stream(manifest+"extra\n"),ModelFiles.Type.OPUS));
        ModelFiles files=new ModelFiles(folder,stream(manifest),ModelFiles.Type.OPUS);
        assertEquals(18,files.missing());
        assertFalse(files.complete());
        ModelFiles.Entry first=files.entries.get(0);
        for(String bad:List.of("ab","abcx","xyz")){
            assertThrows(IOException.class,()->files.install(first,stream(bad),n->{},()->false));
            assertFalse(files.hasFiles());
        }
        assertThrows(InterruptedIOException.class,()->files.install(first,stream("abc"),n->{},()->true));
        assertFalse(files.hasFiles());
        for(ModelFiles.Entry e:files.entries){
            files.install(e,stream("abc"),n->assertTrue(n<=3),()->false);
            assertTrue(files.valid(e));
        }
        assertTrue(files.complete());assertEquals(0,files.missing());
        assertThrows(IOException.class,()->files.install(first,stream("bad"),n->{},()->false));
        assertTrue(files.valid(first));
        Files.write(files.file(first).toPath(),new byte[]{98,97,100});
        assertFalse(files.valid(first)); // same size, changed bytes
        assertTrue(files.erase());assertFalse(files.hasFiles());
    }
    @Test public void tokenizationAndManifest() throws Exception {
        File dir=new File("src/main/assets/opus");
        ModelFiles files=new ModelFiles(dir,new FileInputStream(new File(dir,"manifest.txt")),ModelFiles.Type.OPUS);
        for(ModelFiles.Entry e:files.entries)if(e.name().endsWith(".dict"))assertTrue(files.valid(e));
        OpusTokens en=new OpusTokens(new File(dir,"en.dict"));
        assertArrayEquals(new long[]{2220,3937,6,0},en.encode("  Good   morning. "));
        assertThrows(IllegalArgumentException.class,()->en.encode(" "));
        assertThrows(IllegalArgumentException.class,()->en.encode("hello ".repeat(100)));
        OpusTokens zh=new OpusTokens(new File(dir,"zh.dict"));
        assertArrayEquals(new long[]{24606,9,0},zh.encode("早上好。"));
    }
}
