package app.neartalk;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public final class MessageChecksTest {
    private static String check(String a,String b){return MessageChecks.missingDetails(a,b);}
    @Test public void warnsOnlyAboutMissingIdentifiers(){
        assertEquals("B12",check("咱们早上07:45在B12号登机口碰头吧。","Meet at the gate at 7:45."));
        assertEquals("B12",check("B12","B21, XB12, B123, B12X, 2B12"));
        assertEquals("19:45",check("B21 19:45","Porte B21 à 07:45"));
        assertEquals("B12 · 07:45",check("B12 07:45 B12","B21 19:45"));
        assertEquals("18:00",check("จนถึง18:00","6:00 pagi"));
        assertEquals("B12",check("Ｂ１２","门口见"));
        assertEquals("A1 · A2 · A3 · A4 · …",check("A1 A2 A3 A4 A5 A6","x"));
    }
    @Test public void handlesFormattingAndLocalizedDigits(){
        assertEquals("",check("B12 07:45","b-12 ７：４５"));
        assertEquals("",check("B12 07:45","الساعة ٠٧:٤٥ البوابة B ١٢"));
        assertEquals("",check("B１２ ７：４５","07:45 B-१२"));
        assertEquals("",check("Gate B12","B\u00a012"));
        assertEquals("",check("hola 36 euros 25:88 abc12","x"));
    }
}
