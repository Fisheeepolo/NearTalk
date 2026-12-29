package app.neartalk;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Parallel phrase lists. Only explicit row selections can show another language. */
final class TravelPhrases {
    static final int COUNT=12;
    private final Map<String,String[]> lines=new LinkedHashMap<>();

    private final Map<String,String> names=new LinkedHashMap<>(),regions=new LinkedHashMap<>();

    TravelPhrases(InputStream asset) throws IOException {this(asset,null);}
    TravelPhrases(InputStream asset,InputStream extra) throws IOException {
        read(asset,false);
        if(!lines.containsKey("en") || !lines.containsKey("zh-Hans"))throw new IOException("Missing defaults");
        if(extra!=null)read(extra,true);
    }
    private void read(InputStream asset,boolean extra) throws IOException {
        Set<String> languages=new HashSet<>(Arrays.asList(Wire.LANGS));
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(asset,StandardCharsets.UTF_8))){
            String row;
            while((row=reader.readLine())!=null){
                String[] f=row.split("\t",-1);
                if(extra){
                    if(f.length!=COUNT+3 || !f[0].matches("[A-Z]{2}") || !f[1].matches("[a-z]{2}") ||
                            Wire.blank(f[2]) || languages.contains(f[1]) || lines.containsKey(f[1]) ||
                            regions.put(f[0],f[1])!=null)throw new IOException("Invalid regional phrase row");
                    names.put(f[1],f[2]);
                    f[2]=f[1];
                    f=Arrays.copyOfRange(f,2,f.length);
                }else if(f.length!=COUNT+1 || !languages.remove(f[0]))throw new IOException("Invalid language row");
                Set<String> unique=new HashSet<>();
                for(int i=1;i<f.length;i++) {
                    if(Wire.blank(f[i]) || f[i].indexOf('\ufffd')>=0 || !unique.add(f[i]))
                        throw new IOException("Invalid phrase");
                }
                lines.put(f[0],Arrays.copyOfRange(f,1,f.length));
            }
        }
    }
    String name(String tag){return names.containsKey(tag)?names.get(tag):Wire.display(tag);}
    String forRegion(String region){return regions.get(region);}
    String[] tags(){return lines.keySet().toArray(new String[0]);}
    String line(String language,int index){return lines.get(language)[index];}
    String[] initial(String a,String b){
        if(!lines.containsKey(a))a="en".equals(b)?"zh-Hans":"en";
        if(!lines.containsKey(b) || a.equals(b))b="en".equals(a)?"zh-Hans":"en";
        return new String[]{a,b};
    }
}
