package app.neartalk;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class ConversationTest {
    static final class Radio implements Conversation.Events {
        final ArrayDeque<byte[]> out = new ArrayDeque<>();
        final ArrayList<String> messages = new ArrayList<>();
        final ArrayList<Integer> acks = new ArrayList<>();
        String language;
        boolean ended, capable, opusCapable;
        final Set<Integer> opusIds=new HashSet<>();
        int backupID;
        final Map<Integer,String> patches=new HashMap<>();
        @Override public void transmit(List<byte[]> parts) {
            for(byte[] p:parts) assertTrue(p.length>0 && p.length<=20);
            out.addAll(parts);
        }
        @Override public void connected(String peer){ language=peer; }
        @Override public boolean canTranslate(String from,String to){return capable;}
        @Override public boolean canUseOpus(String from,String to){return opusCapable;}
        @Override public void opusTranslated(int id,String value){opusIds.add(id);translated(id,value);}
        @Override public void translated(int id,String value){patches.put(id,value);}
        @Override public void backupRequested(int id){backupID=id;}
        @Override public void received(int id,String msg){ messages.add(msg); }
        @Override public void delivered(int id){ acks.add(id); }
        @Override public void remoteLeft(){ ended=true; }
    }
    static final class Pair {
        final Radio left=new Radio(),right=new Radio();
        final Wire.Invitation original=Wire.Invitation.create();
        final Conversation h=new Conversation(original,true,"zh-Hans",left);
        final Conversation c=new Conversation(Wire.Invitation.parse(original.encode()),false,"fr",right);
        void flush() throws Exception {
            int n=10000;
            while((!left.out.isEmpty() || !right.out.isEmpty()) && n-->0){
                if(!left.out.isEmpty()) c.consume(left.out.remove());
                if(!right.out.isEmpty()) h.consume(right.out.remove());
            }
            assertTrue(n>0);
        }
        void pair() throws Exception {
            assertFalse(h.canSend()); assertFalse(c.canSend());
            c.start();flush();
            assertTrue(h.canSend() && c.canSend());
            assertEquals("fr",left.language);
            assertEquals("zh-Hans",right.language);
        }
    }
    @Test public void contacts() throws Exception {
        Pair pair=new Pair();pair.pair();
        for(int i=0;i<80;i++) {
            String a="你好 👋 / こんにちは / café / مرحبا "+i;
            String b="Árvíz "+i;
            pair.h.sendText(a,i);pair.c.sendText(b,i);
            pair.flush();
            assertEquals(a,pair.right.messages.get(i));
            assertEquals(b,pair.left.messages.get(i));
            assertEquals(Integer.valueOf(i+1),pair.left.acks.get(i));
            assertEquals(Integer.valueOf(i+1),pair.right.acks.get(i));
        }
        pair.c.leave();pair.flush();
        assertTrue(pair.left.ended);
        assertFalse(pair.h.canSend());
    }
    @Test public void limits() throws Exception {
        Pair p=new Pair();p.pair();
        String max="🌍".repeat(150);
        for(int i=0;i<4;i++) p.c.sendText(max,1);
        assertFalse(p.c.canSend());
        assertFalse(p.c.expired(16001));assertTrue(p.c.expired(16002));
        p.flush();assertTrue(p.c.canSend());
        assertEquals(max,p.left.messages.get(3));
        assertThrows(Exception.class,()->p.c.sendText(max+"!",0));
        assertThrows(Exception.class,()->p.c.sendText("   ",0));
        assertFalse(p.c.expired(Long.MAX_VALUE));
    }
    @Test public void whitespaceAndUtf8Limits() throws Exception {
        Pair p=new Pair();p.pair();
        for(int ch=0;ch<=0xffff;ch++){
            if(ch>32 && ch!=0x85 && ch!=0xa0 && ch!=0x1680 && (ch<0x2000 || ch>0x200b)
                    && ch!=0x2028 && ch!=0x2029 && ch!=0x202f && ch!=0x205f && ch!=0x3000 && ch!=0xfeff)continue;
            String only=Character.toString((char)ch);
            assertThrows(Exception.class,()->p.c.sendText(only,0));
        }
        assertEquals(1,p.c.sendText("\u3000Hi\u3000",0));
        p.flush();
        assertEquals("\u3000Hi\u3000",p.left.messages.get(0));
        for(String s:List.of("x".repeat(600),"中".repeat(200),"🌍".repeat(150))){
            assertThrows(Exception.class,()->p.c.sendText(s+"!",0));
            p.c.sendText(s,0);p.flush();
        }
        assertEquals(4,p.right.acks.size());
    }
    @Test public void tolerateOldWhitespaceSender() throws Exception {
        for(boolean legacy:List.of(false,true)){
            String raw=Wire.Invitation.create().encode();
            if(legacy)raw="NT2:"+raw.substring(4);
            Radio receiver=new Radio();
            Conversation host=new Conversation(Wire.Invitation.parse(raw),true,"en",receiver);
            Wire client=new Wire(Wire.Invitation.parse(raw),false);
            for(byte[] part:client.seal(Wire.HELLO,Wire.bytes("fr")))host.consume(part);
            for(byte[] part:client.seal(Wire.READY,new byte[]{1}))host.consume(part);
            for(byte[] part:client.seal(Wire.TEXT,Wire.numbered(1,"\u3000")))host.consume(part);
            for(byte[] part:client.seal(Wire.TRANSLATION,Wire.numbered(1,"\u00a0")))host.consume(part);
            for(byte[] part:client.seal(Wire.TEXT,Wire.numbered(2,"OK")))host.consume(part);
            assertEquals(List.of("…","OK"),receiver.messages);
            assertTrue(receiver.patches.containsKey(1));assertNull(receiver.patches.get(1));
            int receipts=0;
            for(byte[] part:receiver.out){
                byte[] frame=client.accept(part);
                if(frame!=null && frame[0]==Wire.RECEIPT)receipts++;
            }
            assertTrue(host.isReady());assertEquals(2,receipts);
        }
    }
    @Test public void invalidInvitations() {
        String qr=Wire.Invitation.create().encode();
        assertEquals(84,qr.length());
        assertEquals(qr,Wire.Invitation.parse(qr).encode());
        assertNull(Wire.Invitation.parse(qr+"x"));
        assertNull(Wire.Invitation.parse("NT1"+qr.substring(3)));
        assertNull(Wire.Invitation.parse(qr.toUpperCase(Locale.ROOT)));
        assertNull(Wire.Invitation.parse("https://example.com"));
        assertNull(Wire.Invitation.parse(null));
        assertNotEquals(qr,Wire.Invitation.create().encode());
    }
    @Test public void rejectCorruptOrDuplicateTransport() throws Exception {
        Pair p=new Pair();p.c.start();
        ArrayList<byte[]> frames=new ArrayList<>(p.right.out);
        p.flush();
        assertThrows(Exception.class,()->{for(byte[] b:frames)p.h.consume(b);});
        Pair q=new Pair();q.c.start();
        q.right.out.getLast()[0]^=1;
        assertThrows(Exception.class,q::flush);
        assertFalse(q.h.isReady());
        Pair r=new Pair();r.c.start();
        assertThrows(Exception.class,()->{while(!r.right.out.isEmpty())r.c.consume(r.right.out.remove());});
        Pair a=new Pair(),b=new Pair();a.c.start();
        assertThrows(Exception.class,()->{while(!a.right.out.isEmpty())b.h.consume(a.right.out.remove());});
    }
    @Test public void invalidFraming() {
        for(byte[] input:new byte[][]{{},{0,0},{0,28},{7,42},new byte[21]}){
            Wire w=new Wire(Wire.Invitation.create(),true);
            assertThrows(Exception.class,()->w.accept(input));
        }
    }
    @Test public void agreementAndAttachment() throws Exception {
        for(int mask=0; mask<4; mask++) {
            Pair p=new Pair();p.left.capable=(mask&1)!=0;p.right.capable=(mask&2)!=0;p.pair();
            Conversation.Node host=p.h.node(), scanner=p.c.node();
            if(mask==0){
                assertEquals(Conversation.Node.NONE,host);assertEquals(host,scanner);
                p.c.sendText("Hello",0);p.flush();assertFalse(p.c.attach(1,"Salut"));
                continue;
            }
            boolean h=p.left.capable;
            assertEquals(h?Conversation.Node.LOCAL:Conversation.Node.PEER,host);
            assertEquals(h?Conversation.Node.PEER:Conversation.Node.LOCAL,scanner);
            Conversation primary=h?p.h:p.c, other=h?p.c:p.h;
            assertEquals(mask==3,primary.hasBackup());assertEquals(mask==3,other.hasBackup());
            Radio sink=h?p.right:p.left;
            for(int j=1;j<=4;j++){
                primary.sendText("Bonjour "+j,1);
                other.sendText("你好 "+j,1);
            }
            p.flush();
            assertFalse(other.attach(1,"not authorized"));
            assertFalse(primary.attach(5,"future"));
            assertTrue(primary.attach(2,"🌎".repeat(450)));
            assertTrue(primary.attach(3,"we".repeat(901)));
            assertTrue(primary.attach(4,null));
            assertTrue(primary.attach(1,"Uno"));
            assertFalse(primary.attach(1,"Duplicate"));
            p.flush();
            assertEquals(4,sink.patches.size());assertEquals(4,sink.messages.size());
            assertEquals("Uno",sink.patches.get(1));assertNull(sink.patches.get(3));assertNull(sink.patches.get(4));
            assertEquals("🌎".repeat(450),sink.patches.get(2));
            assertFalse(other.askBackup(1));
            assertEquals(mask==3,primary.askBackup(2));
            if(mask==3){
                p.flush();
                assertEquals(2,sink.backupID);
                assertTrue(other.attach(2,"Depuis le téléphone de secours"));
                p.flush();assertEquals("Depuis le téléphone de secours",p.left.patches.get(2));
            }
        }
    }
    @Test public void sameLanguageDoesNotTranslate() throws Exception {
        Radio a=new Radio(),b=new Radio();a.capable=b.capable=true;
        Wire.Invitation ticket=Wire.Invitation.create();
        Conversation h=new Conversation(ticket,true,"zh-Hans",a);
        Conversation c=new Conversation(Wire.Invitation.parse(ticket.encode()),false,"zh-Hant",b);
        c.start();
        while(!a.out.isEmpty()||!b.out.isEmpty()){
            if(!a.out.isEmpty())c.consume(a.out.remove());
            if(!b.out.isEmpty())h.consume(b.out.remove());
        }
        assertEquals(Conversation.Node.NONE,h.node());assertEquals(Conversation.Node.NONE,c.node());
        assertFalse(h.hasBackup());
    }
    @Test public void variedSplits() throws Exception {
        for(int length=1;length<=600;length++) {
            Pair p=new Pair();p.pair();
            String content="a".repeat(length);
            p.h.sendText(content,1);
            p.flush();
            assertEquals(content,p.right.messages.get(0));
        }
    }
}
