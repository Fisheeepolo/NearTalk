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

/** NT3 is independent of Android. See PROTOCOL.md and the matching Swift implementation. */
final class Wire {
    static final UUID PIPE = UUID.fromString("c559c978-1a29-438d-a829-30b6304b7801");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    static final int HELLO=1, WELCOME=2, READY=3, CONFIRM=4, TEXT=5, RECEIPT=6, BYE=7, TRANSLATION=8, BACKUP=9, OPUS_TRANSLATION=10;
    static final int MAX_TEXT=600, MAX_TRANSLATION=1800, MAX_RECORD=33+MAX_TRANSLATION, CHUNK=20;
    static final String[] LANGS={
            "zh-Hans","zh-Hant","en","ja","ko","fr",
            "de","es","it","pt","ru","ar",
            "hi","id","th","vi","tr","nl",
            "pl","uk","ms","fa","bn","sv",
            "af","sq","be","bg","ca","hr",
            "cs","da","eo","et","fi","gl",
            "ka","el","gu","ht","he","hu",
            "is","ga","kn","lt","lv","mk",
            "mr","mt","no","ro","sk","sl",
            "sw","tl","ta","te","ur","cy"};
    static final String[] NAMES={
            "简体中文","繁體中文","English","日本語","한국어","Français",
            "Deutsch","Español","Italiano","Português","Русский","العربية",
            "हिन्दी","Bahasa Indonesia","ไทย","Tiếng Việt","Türkçe","Nederlands",
            "Polski","Українська","Bahasa Melayu","فارسی","বাংলা","Svenska",
            "Afrikaans","Shqip","Беларуская","Български","Català","Hrvatski",
            "Čeština","Dansk","Esperanto","Eesti","Suomi","Galego",
            "ქართული","Ελληνικά","ગુજરાતી","Kreyòl ayisyen","עברית","Magyar",
            "Íslenska","Gaeilge","ಕನ್ನಡ","Lietuvių","Latviešu","Македонски",
            "मराठी","Malti","Norsk","Română","Slovenčina","Slovenščina",
            "Kiswahili","Filipino","தமிழ்","తెలుగు","اردو","Cymraeg"};
    private static final String[] EXAMPLES={
            "请问，火车站在哪里？","請問，火車站在哪裡？","Where is the train station?","駅はどこですか？","기차역이 어디에 있나요?","Où est la gare ?",
            "Wo ist der Bahnhof?","¿Dónde está la estación de tren?","Dov'è la stazione ferroviaria?","Onde fica a estação de trem?","Где находится вокзал?","أين محطة القطار؟",
            "रेलवे स्टेशन कहाँ है?","Di mana stasiun kereta?","สถานีรถไฟอยู่ที่ไหน","Nhà ga ở đâu?","Tren istasyonu nerede?","Waar is het treinstation?",
            "Gdzie jest dworzec kolejowy?","Де залізничний вокзал?","Di manakah stesen kereta api?","ایستگاه قطار کجاست؟","রেলস্টেশন কোথায়?","Var ligger tågstationen?",
            "Waar is die treinstasie?","Ku është stacioni i trenit?","Дзе чыгуначны вакзал?","Къде е жп гарата?","On és l'estació de tren?","Gdje je željeznički kolodvor?",
            "Kde je vlakové nádraží?","Hvor er togstationen?","Kie estas la stacidomo?","Kus on raudteejaam?","Missä rautatieasema on?","Onde está a estación de tren?",
            "სად არის რკინიგზის სადგური?","Πού είναι ο σιδηροδρομικός σταθμός;","રેલવે સ્ટેશન ક્યાં છે?","Ki kote estasyon tren an ye?","איפה תחנת הרכבת?","Hol van a vasútállomás?",
            "Hvar er lestarstöðin?","Cá bhfuil an stáisiún traenach?","ರೈಲು ನಿಲ್ದಾಣ ಎಲ್ಲಿದೆ?","Kur yra geležinkelio stotis?","Kur ir dzelzceļa stacija?","Каде е железничката станица?",
            "रेल्वे स्टेशन कुठे आहे?","Fejn hu l-istazzjon tal-ferrovija?","Hvor er togstasjonen?","Unde este gara?","Kde je železničná stanica?","Kje je železniška postaja?",
            "Kituo cha treni kiko wapi?","Nasaan ang istasyon ng tren?","ரயில் நிலையம் எங்கே?","రైల్వే స్టేషన్ ఎక్కడ ఉంది?","ریلوے اسٹیشن کہاں ہے؟","Ble mae'r orsaf drenau?"};
    static String example(String tag) {
        int i=Arrays.asList(LANGS).indexOf(tag);
        return i<0?"Hello!":EXAMPLES[i];
    }
    /** Fixed wire whitespace rule shared by Android, Swift and Web Bluetooth. */
    static boolean blank(String text) {
        if(text==null)return true;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(c<=0x20 || c==0x85 || c==0xa0 || c==0x1680 || (c>=0x2000 && c<=0x200b) ||
                    c==0x2028 || c==0x2029 || c==0x202f || c==0x205f || c==0x3000 || c==0xfeff)continue;
            return false;
        }
        return true;
    }
    static String model(String tag) {return tag.startsWith("zh-")?"zh":tag;}

    static final class Invitation {
        final UUID service;
        private final byte[] key;
        final boolean legacy;
        private Invitation(UUID service, byte[] key, boolean legacy) {
            this.service=service; this.key=key; this.legacy=legacy;
        }
        String protocol() { return legacy?"NT2":"NT3"; }
        static Invitation create() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            return new Invitation(UUID.randomUUID(), key, false);
        }
        String encode() {
            return protocol()+":"+service+":"+Base64.getUrlEncoder().withoutPadding().encodeToString(key);
        }
        static Invitation parse(String code) {
            if (code==null || code.length()!=84 || (!code.startsWith("NT2:") && !code.startsWith("NT3:")) || code.charAt(40)!=':')
                return null;
            try {
                UUID u=UUID.fromString(code.substring(4,40));
                byte[] k=Base64.getUrlDecoder().decode(code.substring(41));
                Invitation inv=new Invitation(u,k,code.startsWith("NT2:"));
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
        String base=invitation.protocol()+"|"+invitation.service+"|";
        tx=base+(host?"H|":"C|");
        rx=base+(host?"C|":"H|");
    }

    List<byte[]> seal(int kind, byte[] payload) throws GeneralSecurityException {
        if(payload.length>MAX_TRANSLATION+4) throw new IllegalArgumentException();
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
