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
        boolean ended;
        @Override public void transmit(List<byte[]> parts) {
            for(byte[] p:parts) assertTrue(p.length>0 && p.length<=20);
            out.addAll(parts);
        }
        @Override public void connected(String peer){ language=peer; }
        @Override public void received(String msg){ messages.add(msg); }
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
    @Test public void invalidInvitations() {
        String qr=Wire.Invitation.create().encode();
        assertEquals(84,qr.length());
        assertEquals(qr,Wire.Invitation.parse(qr).encode());
        assertNull(Wire.Invitation.parse(qr+"x"));
        assertNull(Wire.Invitation.parse("NT2"+qr.substring(3)));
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
        for(byte[] input:new byte[][]{{},{0,0},{0,28},{3,0},new byte[21]}){
            Wire w=new Wire(Wire.Invitation.create(),true);
            assertThrows(Exception.class,()->w.accept(input));
        }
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
