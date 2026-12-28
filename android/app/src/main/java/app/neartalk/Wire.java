package app.neartalk;

import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** NT1 is independent of Android. See PROTOCOL.md and the matching Swift implementation. */
final class Wire {
    static final UUID PIPE = UUID.fromString("c559c978-1a29-438d-a829-30b6304b7801");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    static final int HELLO=1, WELCOME=2, READY=3, CONFIRM=4, TEXT=5, RECEIPT=6, BYE=7;
    static final int MAX_TEXT=600, MAX_RECORD=33+MAX_TEXT, CHUNK=20;
    static final String[] LANGS={"zh-Hans","zh-Hant","en","ja","ko","fr","de","es","it",
            "pt","ru","ar","hi","id","th","vi","tr","nl","pl","uk","ms","fa","bn","sv"};
    static final String[] NAMES={"简体中文","繁體中文","English","日本語","한국어","Français","Deutsch","Español","Italiano",
            "Português","Русский","العربية","हिन्दी","Bahasa Indonesia","ไทย","Tiếng Việt","Türkçe","Nederlands","Polski","Українська","Bahasa Melayu","فارسی","বাংলা","Svenska"};

    static final class Invitation {
        final UUID service;
        private final byte[] key;
        private Invitation(UUID service, byte[] key) { this.service=service; this.key=key; }
        static Invitation create() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            return new Invitation(UUID.randomUUID(), key);
        }
        String encode() {
            return "NT1:"+service+":"+Base64.getUrlEncoder().withoutPadding().encodeToString(key);
        }
        static Invitation parse(String code) {
            if (code==null || code.length()!=84 || !code.startsWith("NT1:") || code.charAt(40)!=':')
                return null;
            try {
                UUID u=UUID.fromString(code.substring(4,40));
                byte[] k=Base64.getUrlDecoder().decode(code.substring(41));
                Invitation inv=new Invitation(u,k);
                if (u.version()!=4 || u.variant()!=2 || k.length!=32 || !code.equals(inv.encode())) return null;
                return inv;
            } catch (IllegalArgumentException ignored) { return null; }
        }
        void wipe() { Arrays.fill(key,(byte)0); }
    }

    static String display(String lang) {
        int i=Arrays.asList(LANGS).indexOf(lang);
        return i<0 ? lang : NAMES[i];
    }
    static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    static String string(byte[] value) throws Exception {
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(value)).toString();
    }
    static byte[] numbered(int id, String text) {
        byte[] b=bytes(text);
        return ByteBuffer.allocate(4+b.length).putInt(id).put(b).array();
    }

    final Invitation invitation;
    private final String tx,rx;
    private long sent,received;
    private final ByteBuffer pending=ByteBuffer.allocate(MAX_RECORD+2);
    private int needed=-1;
    Wire(Invitation invitation, boolean host) {
        this.invitation=invitation;
        String base="NT1|"+invitation.service+"|";
        tx=base+(host?"H|":"C|");
        rx=base+(host?"C|":"H|");
    }

    List<byte[]> seal(int kind, byte[] payload) throws GeneralSecurityException {
        if(payload.length>MAX_TEXT+4) throw new IllegalArgumentException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(invitation.key,"AES"));
        c.updateAAD(bytes(tx+sent));
        byte[] nonce=c.getIV();
        if(nonce.length!=12) throw new GeneralSecurityException("Bad IV length");
        byte[] body=c.doFinal(ByteBuffer.allocate(1+payload.length).put((byte)kind).put(payload).array());
        int len=nonce.length+body.length;
        byte[] frame=ByteBuffer.allocate(len+2).putShort((short)len).put(nonce).put(body).array();
        sent++;
        List<byte[]> parts=new ArrayList<>();
        for(int offset=0;offset<frame.length;offset+=CHUNK)
            parts.add(Arrays.copyOfRange(frame,offset,Math.min(frame.length,offset+CHUNK)));
        return parts;
    }

    /** One ATT value per call. A frame never crosses into another ATT value's message. */
    byte[] accept(byte[] part) throws GeneralSecurityException {
        if(part.length==0 || part.length>CHUNK || part.length>pending.remaining())
            throw new GeneralSecurityException("Bad fragment");
        pending.put(part);
        if(needed<0 && pending.position()>=2) {
            needed=Short.toUnsignedInt(pending.getShort(0));
            if(needed<29 || needed>MAX_RECORD) throw new GeneralSecurityException("Bad size");
        }
        if(needed<0 || pending.position()<needed+2) return null;
        if(pending.position()!=needed+2) throw new GeneralSecurityException("Extra data");
        byte[] frame=pending.array();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(invitation.key,"AES"),new GCMParameterSpec(128,frame,2,12));
        c.updateAAD(bytes(rx+received));
        byte[] plain=c.doFinal(frame,14,needed-12);
        received++;
        pending.clear();
        needed=-1;
        return plain;
    }
    void close() {
        invitation.wipe();
        Arrays.fill(pending.array(),(byte)0);
    }
}
