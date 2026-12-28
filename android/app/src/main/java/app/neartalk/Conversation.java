package app.neartalk;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A single-use authenticated handshake and acknowledged, ordered UTF-8 messages. */
final class Conversation {
    interface Events {
        void transmit(List<byte[]> parts);
        void connected(String language);
        void received(String message);
        void delivered(int id);
        void remoteLeft();
    }
    private final Wire box;
    private final Events events;
    private final String language;
    private final boolean host;
    private String peerLanguage;
    private int expected;
    private int nextId=1, incomingId=1;
    private final Map<Integer,Long> outstanding=new LinkedHashMap<>();
    static final int LIMIT=4;

    Conversation(Wire.Invitation ticket, boolean host, String language, Events events) {
        this.host=host;
        this.box=new Wire(ticket,host);
        this.events=events;
        this.language=language;
        expected=host?Wire.HELLO:-1;
    }
    boolean isReady() { return expected==0; }
    boolean canSend() { return isReady() && outstanding.size()<LIMIT; }
    boolean expired(long now) {
        return !outstanding.isEmpty() && now-outstanding.values().iterator().next()>16000;
    }
    void start() throws Exception {
        require(!host && expected==-1);
        expected=Wire.WELCOME;
        send(Wire.HELLO,Wire.bytes(language));
    }
    int sendText(String text, long now) throws Exception {
        require(canSend() && !text.trim().isEmpty() && Wire.bytes(text).length<=Wire.MAX_TEXT);
        int id=nextId++;
        outstanding.put(id,now);
        send(Wire.TEXT,Wire.numbered(id,text));
        return id;
    }
    void leave() throws Exception {
        if(isReady()) {
            expected=-2;
            send(Wire.BYE,new byte[0]);
        }
    }
    void consume(byte[] part) throws Exception {
        if(expected==-2) return;
        byte[] p=box.accept(part);
        if(p==null) return;
        int type=p[0]&255;
        byte[] data=Arrays.copyOfRange(p,1,p.length);
        if(!isReady()) {
            require(type==expected);
            if(type==Wire.HELLO || type==Wire.WELCOME) {
                peerLanguage=Wire.string(data);
                require(Arrays.asList(Wire.LANGS).contains(peerLanguage));
                expected=host?Wire.READY:Wire.CONFIRM;
                if(host) send(Wire.WELCOME,Wire.bytes(language));
                else send(Wire.READY,new byte[0]);
            } else {
                require(data.length==0);
                expected=0;
                if(host) send(Wire.CONFIRM,new byte[0]);
                events.connected(peerLanguage);
            }
            return;
        }
        switch(type) {
            case Wire.TEXT:
                require(data.length>=5 && data.length<=Wire.MAX_TEXT+4);
                int id=ByteBuffer.wrap(data).getInt();
                require(id==incomingId++);
                String text=Wire.string(Arrays.copyOfRange(data,4,data.length));
                require(!text.trim().isEmpty());
                events.received(text);
                send(Wire.RECEIPT,Wire.numbered(id,""));
                break;
            case Wire.RECEIPT:
                require(data.length==4);
                int ack=ByteBuffer.wrap(data).getInt();
                require(outstanding.remove(ack)!=null);
                events.delivered(ack);
                break;
            case Wire.BYE:
                require(data.length==0);
                expected=-2;
                events.remoteLeft();
                break;
            default: throw new IllegalArgumentException("Unexpected record");
        }
    }
    private void send(int kind, byte[] payload) throws Exception {
        events.transmit(box.seal(kind,payload));
    }
    private static void require(boolean ok) {
        if(!ok) throw new IllegalArgumentException("NT1 state mismatch");
    }
    void close() { box.close(); outstanding.clear(); expected=-2; }
}
