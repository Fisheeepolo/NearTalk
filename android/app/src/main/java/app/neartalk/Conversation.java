package app.neartalk;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;

/** A single-use authenticated handshake and acknowledged, ordered UTF-8 messages. */
final class Conversation {
    enum Node { NONE, LOCAL, PEER }
    interface Events {
        void transmit(List<byte[]> parts);
        void connected(String language);
        boolean canTranslate(String from, String to);
        void received(int id, String message);
        void translated(int id, String translation);
        void backupRequested(int id);
        void delivered(int id);
        void remoteLeft();
    }
    private final Wire box;
    private final Events events;
    private final String language;
    private final boolean host;
    private String peerLanguage;
    private Node node=Node.NONE;
    private boolean available, both;
    private int expected;
    // The selected device translates either locally or by attaching to its own sent text.
    // Only IDs are retained here. Both directions start at 1 and use separate windows.
    static final int HISTORY=150;
    private static final class Window {
        private final LinkedHashSet<Integer> ids=new LinkedHashSet<>();
        void add(int id) {
            ids.add(id);
            if(ids.size()>HISTORY) ids.remove(ids.iterator().next());
        }
        boolean take(int id) { return ids.remove(id); }
    }
    private final Window toTranslate=new Window(), awaiting=new Window(), standby=new Window();
    Node node() { return node; }
    boolean hasBackup() { return both; }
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
        if(node==Node.LOCAL) toTranslate.add(id);
        else if(both) standby.add(id);
        send(Wire.TEXT,Wire.numbered(id,text));
        return id;
    }
    boolean attach(int id,String result) throws Exception {
        if(!isReady() || !toTranslate.take(id)) return false;
        if(result==null || result.trim().isEmpty() || Wire.bytes(result).length>Wire.MAX_TRANSLATION) result="";
        send(Wire.TRANSLATION,Wire.numbered(id,result));
        return true;
    }
    boolean askBackup(int id) throws Exception {
        if(!isReady() || node!=Node.LOCAL || !both || id<1 || id>=incomingId || incomingId-id>HISTORY) return false;
        awaiting.add(id);
        send(Wire.BACKUP,Wire.numbered(id,""));
        return true;
    }
    private byte[] capability() {
        return new byte[]{(byte)(available?1:0)};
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
                available=!Wire.model(language).equals(Wire.model(peerLanguage)) &&
                        events.canTranslate(language,peerLanguage);
                expected=host?Wire.READY:Wire.CONFIRM;
                if(host) send(Wire.WELCOME,Wire.bytes(language));
                else send(Wire.READY,capability());
            } else {
                require(data.length==1 && (data[0]==0 || data[0]==1));
                boolean peer=data[0]==1;
                require(!peer || !Wire.model(language).equals(Wire.model(peerLanguage)));
                both=available && peer;
                node=available && (host || !peer)?Node.LOCAL:(peer?Node.PEER:Node.NONE);
                expected=0;
                if(host) send(Wire.CONFIRM,capability());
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
                if(node==Node.PEER) awaiting.add(id);
                events.received(id,text);
                send(Wire.RECEIPT,Wire.numbered(id,""));
                break;
            case Wire.TRANSLATION:
                require(data.length>=4 && data.length<=4+Wire.MAX_TRANSLATION);
                int ref=ByteBuffer.wrap(data).getInt();
                require(ref>0 && ref<incomingId);
                if(incomingId-ref>HISTORY) break;
                require(awaiting.take(ref));
                String value=Wire.string(Arrays.copyOfRange(data,4,data.length));
                require(value.isEmpty() || !value.trim().isEmpty());
                events.translated(ref,value.isEmpty()?null:value);
                break;
            case Wire.BACKUP:
                require(data.length==4 && both && node==Node.PEER);
                int request=ByteBuffer.wrap(data).getInt();
                require(request>0 && request<nextId);
                if(nextId-request>HISTORY) break;
                require(standby.take(request));
                toTranslate.add(request);
                events.backupRequested(request);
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
        if(!ok) throw new IllegalArgumentException("NT2 state mismatch");
    }
    void close() { box.close(); outstanding.clear(); expected=-2; }
}
