package app.neartalk;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The en-zh model sometimes repeats an isolated greeting until it runs out of
 * tokens. Match only a complete conventional reply. No substring replacement,
 * punctuation guessing, or modification of the original chat message.
 */
final class OpusShortReplies {
    private OpusShortReplies() {}
    private static final Pattern WORDS=Pattern.compile(
            "^[\\p{Zs}\\t]*([A-Za-z]+(?:[\\p{Zs}\\t]+[A-Za-z]+)*)[\\p{Zs}\\t]*([.!。！]?)[\\p{Zs}\\t]*$");

    static String lookup(String from,String text) {
        if(!"en".equals(from) || text.length()>48)return null;
        Matcher m=WORDS.matcher(text);
        if(!m.matches())return null;
        String key=m.group(1).toLowerCase(Locale.ROOT).replaceAll("[\\p{Zs}\\t]+"," ");
        String answer=switch(key) {
            case "good morning" -> "早上好";
            case "good afternoon" -> "下午好";
            case "good evening" -> "晚上好";
            case "good night" -> "晚安";
            case "hi", "hello", "hi there" -> "你好";
            case "bye", "goodbye" -> "再见";
            case "welcome" -> "欢迎";
            case "thanks", "thank you" -> "谢谢";
            case "no thanks", "no thank you" -> "不用了，谢谢";
            case "yes" -> "是的";
            case "no" -> "不";
            case "sorry" -> "对不起";
            default -> null;
        };
        if(answer==null)return null;
        return answer + switch(m.group(2)) {
            case "!", "！" -> "！";
            case ".", "。" -> "。";
            default -> "";
        };
    }
}
