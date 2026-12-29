package app.neartalk;

import java.text.Normalizer;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/** Local display hints. Tone and money checks are specific to English/Chinese. Never overwrite a user's text. */
final class MessageChecks {
    private MessageChecks() {}
    enum Note { NONE, AMBIGUOUS, CURRENCY, AMOUNT, TONE }
    private static final Pattern ATTENTION=Pattern.compile("(?i)^excuse\\s+me[ .!?。…]*$");
    private static final Pattern INSULT=Pattern.compile("傻[逼比]|你有病吧|\\b(idiot|asshole|dumbass|dickhead)\\b");
    private static final Pattern[] MONEY={
        Pattern.compile("人民币|[0-9]\\s*元|(?<![a-z])(?:cny|yuan|rmb)(?![a-z])"),
        Pattern.compile("美元|美金|\\$|(?<![a-z])(?:usd|dollars?)(?![a-z])"),
        Pattern.compile("欧元|€|(?<![a-z])(?:eur|euros?)(?![a-z])"),
        Pattern.compile("英镑|£|(?<![a-z])gbp(?![a-z])")
    };
    private static final Pattern NUM=Pattern.compile("[-+]?\\s*[0-9]+(?:\\.[0-9]+)?");
    private static final Pattern[] PREFIX={
        Pattern.compile("(?:人民币|\\bcny|\\brmb)\\s*$"),Pattern.compile("(?:美元|美金|\\$|\\busd)\\s*$"),
        Pattern.compile("(?:€|欧元|\\beur)\\s*$"),Pattern.compile("(?:£|英镑|\\bgbp)\\s*$")
    };
    private static final Pattern[] SUFFIX={
        Pattern.compile("^\\s*(?:人民币|元|(?:rmb|yuan|cny)\\b)"), Pattern.compile("^\\s*(?:美元|美金|\\$|(?:usd|dollars?)\\b)"),
        Pattern.compile("^\\s*(?:欧元|€|(?:eur|euros?)\\b)"),Pattern.compile("^\\s*(?:英镑|£|gbp\\b)")
    };
    private static int currencies(String s) {
        int mask=0;
        for(int i=0;i<MONEY.length;i++) if(MONEY[i].matcher(s).find()) mask|=1<<i;
        return mask;
    }
    private static java.util.List<String> amounts(String s) {
        java.util.ArrayList<String> a=new java.util.ArrayList<>();
        String clean=s.replace('−','-').replaceAll("(?<=\\d),(?=\\d{3}(?!\\d))","")
                .replaceAll("([-+])\\s*([$£€])\\s*([0-9])","$2$1$3");
        var m=NUM.matcher(clean);
        while(m.find()){
            int currency=-1;
            String prefix=clean.substring(Math.max(0,m.start()-12),m.start());
            String suffix=clean.substring(m.end(),Math.min(clean.length(),m.end()+12));
            for(int i=0;i<SUFFIX.length;i++){
                if(SUFFIX[i].matcher(suffix).find()){currency=i;break;}
            }
            if(currency<0)for(int i=0;i<PREFIX.length;i++){
                if(PREFIX[i].matcher(prefix).find()){currency=i;break;}
            }
            String value=new java.math.BigDecimal(m.group().replaceAll("\\s+","")).stripTrailingZeros().toPlainString();
            a.add(currency+"="+value);
        }
        java.util.Collections.sort(a);
        return a;
    }
    private static String norm(String s) {
        return Normalizer.normalize(s,Normalizer.Form.NFKC).trim().toLowerCase(Locale.ROOT);
    }
    static Note warning(String text,String value) {
        String src=norm(text),dst=norm(value);
        if (ATTENTION.matcher(src).matches()) return Note.AMBIGUOUS;
        if (INSULT.matcher(src).find() || INSULT.matcher(dst).find()) return Note.TONE;
        int a=currencies(src),b=currencies(dst);
        if(a!=b && (a!=0 || b!=0)) return Note.CURRENCY;
        if(a!=0 && !amounts(src).equals(amounts(dst))) return Note.AMOUNT;
        return Note.NONE;
    }
    // Compare literal booking/gate codes and 24-hour clock fields locally.
    // Formatting, transliteration and 12-hour notation can trigger a reminder.
    private static final Pattern DETAIL=Pattern.compile(
        "(?<![A-Za-z0-9])([A-Z]{1,3})([0-9]{1,4})(?![A-Za-z0-9])|(?<![0-9])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![0-9])");
    private static final Pattern TRANSLATED=Pattern.compile(
        "(?<![A-Za-z0-9])([A-Za-z]{1,3})[\\p{Zs}\\s-]*([0-9]{1,4})(?![A-Za-z0-9]|\\s*:\\s*[0-9])|(?<![0-9])([01]?[0-9]|2[0-3])\\s*:\\s*([0-5][0-9])(?![0-9])");
    private static java.util.Set<String> details(String text,Pattern pattern){
        String normalized=Normalizer.normalize(text,Normalizer.Form.NFKC);
        StringBuilder clean=new StringBuilder();
        for(int i=0;i<normalized.length();){
            int cp=normalized.codePointAt(i);
            int d=Character.digit(cp,10);
            if(d>=0)clean.append((char)('0'+d));
            else clean.appendCodePoint(cp);
            i+=Character.charCount(cp);
        }
        java.util.Set<String> found=new java.util.LinkedHashSet<>();
        var m=pattern.matcher(clean);
        while(m.find()){
            if(m.group(1)!=null)found.add(m.group(1).toUpperCase(Locale.ROOT)+m.group(2));
            else found.add((m.group(3).length()==1?"0":"")+m.group(3)+":"+m.group(4));
        }
        return found;
    }
    static String missingDetails(String original,String translated){
        java.util.Set<String> values=details(original,DETAIL);
        if(values.isEmpty())return "";
        values.removeAll(details(translated,TRANSLATED));
        StringJoiner result=new StringJoiner(" · ");
        int count=0;
        for(String code:values) {
            if(count++==4){result.add("…");break;}
            result.add(code);
        }
        return result.toString();
    }
    private static final Pattern SHORT_RUN=Pattern.compile("([一-鿿])\\1{2,4}[。.!]?");
    // Screen decoder loops, without treating numbers, laughter or emphasis as failed translations.
    static boolean loops(String src,String dst) {
        String s=norm(dst).replaceAll("\\s+","");
        if(s.length()<3)return false;
        String source=norm(src).replaceAll("\\s+","");
        if(repeated(source))return false;
        if(s.length()<=6 && SHORT_RUN.matcher(s).matches()
                && "哈呵嘻嘿啊哦嗯哇".indexOf(s.charAt(0))<0 && source.matches("[a-z]+[.!]?")){
            return !repeated(source.replaceFirst("[.!]$",""));
        }
        return s.length()>=6 && repeated(s);
    }
    // Collapse only exact, whole-sentence runs with the same end punctuation.
    // Do not trim ordinary repeated words, or a user who actually repeated a sentence.
    static String singleSentence(String src,String dst) {
        if(!loops(src,dst))return dst;
        java.util.regex.Matcher m=Pattern.compile("^([^。！？.!?]+[。！？.!?])(?:\\s*\\1){2,}$").matcher(dst.trim());
        return m.matches()?m.group(1):dst;
    }
    private static boolean repeated(String s) {
        for(int k=1;k*3<=s.length();k++) {
            if(s.length()%k==0 && s.regionMatches(k,s,0,s.length()-k)) return true;
        }
        return false;
    }
}
