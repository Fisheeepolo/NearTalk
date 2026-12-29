package app.neartalk;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

import static org.junit.Assert.*;

public final class TravelPhrasesTest {
    private static final String FILE="../../shared/travel.tsv";
    @Test public void alignedAcrossLanguages() throws Exception {
        TravelPhrases book=new TravelPhrases(new FileInputStream(FILE));
        assertTrue(book.tags().length>=35);
        for(String a:book.tags())for(String b:book.tags())if(!a.equals(b)){
            assertArrayEquals(new String[]{a,b},book.initial(a,b));
            for(int i=0;i<TravelPhrases.COUNT;i++){
                assertFalse(Wire.blank(book.line(a,i)));
                assertFalse(Wire.blank(book.line(b,i)));
            }
        }
        assertTrue(book.line("zh-Hans",9).contains("没有取消"));
        assertTrue(book.line("en",9).contains("didn't cancel"));
        assertTrue(book.line("en",5).contains("No ice"));
        assertTrue(book.line("zh-Hans",8).contains("今天请别打扫"));
        assertArrayEquals(new String[]{"zh-Hans","en"},book.initial("unknown","en"));
        assertArrayEquals(new String[]{"en","zh-Hans"},book.initial("en","en"));
        assertArrayEquals(new String[]{"ja","en"},book.initial("ja","unknown"));
    }
    @Test public void regionalPhrasesAreNeverModelCodes() throws Exception {
        TravelPhrases book=new TravelPhrases(new FileInputStream(FILE),new FileInputStream("../../shared/phrase-only.tsv"));
        assertEquals(Wire.LANGS.length+9,book.tags().length);
        for(String region:"KH LA MM NP LK MN UZ KZ RS".split(" ")){
            String tag=book.forRegion(region);
            assertNotNull(tag);
            assertFalse(Arrays.asList(Wire.LANGS).contains(tag));
            assertNotEquals(tag,book.name(tag));
            for(int i=0;i<TravelPhrases.COUNT;i++)assertFalse(Wire.blank(book.line(tag,i)));
        }
        assertNull(book.forRegion("MY"));
        assertEquals("my",book.forRegion("MM"));
        assertEquals("km",book.forRegion("KH"));
    }
    @Test public void brokenListsNeverShiftIntent() throws Exception {
        String original=new String(Files.readAllBytes(Paths.get(FILE)),StandardCharsets.UTF_8);
        String row=original.substring(0,original.indexOf('\n')).trim();
        String[] f=row.split("\t");
        for(String broken:Arrays.asList("",original+"\n"+row,original.replace(row,row+"\textra"),
                original.replace(f[1],""),original.replace(f[1],f[2]),original.replace(f[1],"\ufffd"),
                original.replace("zh-Hans","no-such-tag"))){
            assertThrows(IOException.class,()->new TravelPhrases(
                    new ByteArrayInputStream(broken.getBytes(StandardCharsets.UTF_8))));
        }
    }
}
