package app.neartalk;

import org.junit.Test;
import static org.junit.Assert.*;

public class RelayInviteTest {
    @Test
    public void encodesAndParsesR1StrictlySeparatedFromBle() {
        Wire.Invitation crypto = Wire.Invitation.create();
        String roomId = "abcdefghijklmnopqrstuv";
        String guestTicket = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-abcde";
        String url = RelayInvite.buildUrl("https://47.116.21.242/neartalk/", roomId, guestTicket, crypto);

        assertTrue(url.startsWith("https://47.116.21.242/neartalk/#R1:"));
        // BLE GuestLink must reject R1 URLs (strict separation)
        assertNull(GuestLink.parse(url));

        RelayInvite parsed = RelayInvite.parse(url);
        assertNotNull(parsed);
        assertEquals(roomId, parsed.roomId);
        assertEquals(guestTicket, parsed.guestTicket);
        assertEquals(crypto.service, parsed.crypto.service);
        assertFalse(parsed.crypto.legacy);

        // BLE NT3 must not parse as R1
        assertNull(RelayInvite.parse(crypto.encode()));
        assertNull(RelayInvite.parse(GuestLink.invitation(crypto.encode())));
        assertNull(RelayInvite.parse("R1:short:ticket:" + crypto.encode().substring(4)));

        parsed.wipe();
        crypto.wipe();
    }

    @Test
    public void onlineTranslatorLanguageSupportRules() {
        assertTrue(OnlineTranslator.supportsPair("zh-Hans", "en"));
        assertTrue(OnlineTranslator.supportsPair("ko", "zh-Hans"));
        assertTrue(OnlineTranslator.supportsPair("zh-Hans", "de"));
        assertTrue(OnlineTranslator.supportsPair("zh-Hans", "it"));
        assertFalse(OnlineTranslator.supportsPair("zh-Hans", "zh-Hant"));
        assertFalse(OnlineTranslator.supportsPair("en", "en"));
        assertFalse(OnlineTranslator.supportsPair("eo", "en"));
    }
}
