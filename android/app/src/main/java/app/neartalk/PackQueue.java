package app.neartalk;

import java.util.*;

/** Each requested language keeps its own one-time mobile data consent. */
final class PackQueue {
    private final LinkedHashMap<String,Boolean> pending=new LinkedHashMap<>();
    void request(String code,boolean cellular){
        pending.merge(code,cellular,(before,now)->before||now);
    }
    boolean contains(String code){return pending.containsKey(code);}
    boolean allowsCellular(String code){return Boolean.TRUE.equals(pending.get(code));}
    boolean isEmpty(){return pending.isEmpty();}
    void remove(String code){pending.remove(code);}
    void removeAll(Collection<String> downloaded){pending.keySet().removeAll(downloaded);}
    void clear(){pending.clear();}
    void failAll(Set<String> failed){failed.addAll(pending.keySet());clear();}
    String next(boolean wifi,boolean online){
        for(Map.Entry<String,Boolean> item:pending.entrySet())
            if(wifi || (online && item.getValue()))return item.getKey();
        return null;
    }
}
