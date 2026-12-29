package app.neartalk;

/** Recording and playback policy independent of Android views and Bluetooth. */
final class VoiceFlow {
    static final int RATE=16000, SECONDS=15, MAX_SAMPLES=RATE*SECONDS;
    enum Engine { SYSTEM, LOCAL, NO_PACK, UNSUPPORTED }

    static String localTag(String tag,boolean cantonese){
        if(tag==null)return null;
        return switch(tag){
            case "zh-Hans","zh-Hant" -> cantonese?"yue":"zh";
            case "ja","en","ko" -> tag;
            default -> null;
        };
    }

    static Engine choose(String tag,boolean cantonese,boolean preferPack,boolean packReady,boolean systemReady){
        String local=localTag(tag,cantonese);
        // A request for Cantonese must not silently open a Mandarin recognizer.
        if(local!=null && packReady && (preferPack || !systemReady || "yue".equals(local)))return Engine.LOCAL;
        if(systemReady)return Engine.SYSTEM;
        return local==null?Engine.UNSUPPORTED:Engine.NO_PACK;
    }

    /** Never echo an outgoing translation, or automatically announce a flagged translation. */
    static boolean canAutoRead(boolean shared,boolean outgoing,boolean flagged){
        return !flagged && (shared || !outgoing);
    }

    // Some platform services finish before the finger is lifted. A result never sends a message.
    static final class Turn {
        private boolean lifted,finished,closed;
        private String draft;
        boolean lift(){
            if(closed || lifted)return false;
            lifted=true;return true;
        }
        boolean finished(){return finished;}
        boolean lifted(){return lifted;}
        void result(String text){
            if(closed || finished)return;
            draft=text;finished=true;
        }
        String take(){
            if(!lifted || !finished || closed)return null;
            String value=draft;
            discard();
            return value;
        }
        void discard(){closed=true;draft=null;}
    }
    private VoiceFlow(){}
}
