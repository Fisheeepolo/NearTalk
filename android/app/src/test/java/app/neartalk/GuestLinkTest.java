package app.neartalk;

import org.junit.Test;
import static org.junit.Assert.*;

public class GuestLinkTest {
    @Test public void reusableDownloadAndPrivateInvitation() {
        String raw=Wire.Invitation.create().encode();
        String url=GuestLink.invitation(raw);
        assertTrue(url.startsWith("https://fisheeepolo.github.io/NearTalk/#NT3:"));
        assertFalse(GuestLink.DOWNLOAD.contains(raw));
        assertEquals(GuestLink.DOWNLOAD.split("#")[0],url.split("#")[0]);
        assertNull(GuestLink.parse(GuestLink.DOWNLOAD));
        assertNull(GuestLink.parse(url.replace(".github.io",".example.org")));
        assertNull(GuestLink.parse(url.replace('#','?')));
        assertNull(GuestLink.parse(url+"suffix"));
        assertNull(GuestLink.parse(null));
        assertEquals(raw,GuestLink.parse(url).encode());
        assertEquals(raw,GuestLink.parse(raw).encode());
        assertThrows(IllegalArgumentException.class,()->GuestLink.invitation("invalid"));
    }
}
