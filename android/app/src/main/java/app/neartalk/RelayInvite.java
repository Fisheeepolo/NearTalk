package app.neartalk;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Online relay invitation (#R1:<roomId>:<guestTicket>:<sessionUuid>:<key>).
 * Strictly separated from BLE NT2/NT3 invitations; never carries hostTicket.
 */
final class RelayInvite {
    static final String DEFAULT_WEB_BASE = "https://47.116.21.242/neartalk";

    private static final Pattern PATTERN = Pattern.compile(
            "^R1:([A-Za-z0-9_-]{16,32}):([A-Za-z0-9_-]{32,48}):([0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}):([A-Za-z0-9_-]{42}[AEIMQUYcgkosw048])$"
    );

    final String roomId;
    final String guestTicket;
    final Wire.Invitation crypto;

    private RelayInvite(String roomId, String guestTicket, Wire.Invitation crypto) {
        this.roomId = roomId;
        this.guestTicket = guestTicket;
        this.crypto = crypto;
    }

    static String encodeFragment(String roomId, String guestTicket, Wire.Invitation crypto) {
        if (roomId == null || !roomId.matches("^[A-Za-z0-9_-]{16,32}$")) {
            throw new IllegalArgumentException("Invalid roomId");
        }
        if (guestTicket == null || !guestTicket.matches("^[A-Za-z0-9_-]{32,48}$")) {
            throw new IllegalArgumentException("Invalid guestTicket");
        }
        if (crypto == null || crypto.legacy) {
            throw new IllegalArgumentException("Relay requires NT3 crypto invitation");
        }
        String nt3 = crypto.encode(); // NT3:<uuid>:<key>
        String suffix = nt3.substring(4); // <uuid>:<key>
        return "R1:" + roomId + ":" + guestTicket + ":" + suffix;
    }

    static String buildUrl(String webBase, String roomId, String guestTicket, Wire.Invitation crypto) {
        String base = (webBase == null || webBase.isBlank()) ? DEFAULT_WEB_BASE : webBase.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base + "/#" + encodeFragment(roomId, guestTicket, crypto);
    }

    static RelayInvite parse(String input) {
        if (input == null) return null;
        String fragment = input.trim();
        int hashIdx = fragment.indexOf('#');
        if (hashIdx >= 0) {
            fragment = fragment.substring(hashIdx + 1);
        }
        if (fragment.length() > 256 || !fragment.startsWith("R1:")) return null;
        Matcher m = PATTERN.matcher(fragment);
        if (!m.matches()) return null;
        String roomId = m.group(1);
        String guestTicket = m.group(2);
        String uuid = m.group(3);
        String key = m.group(4);
        Wire.Invitation crypto = Wire.Invitation.parse("NT3:" + uuid + ":" + key);
        if (crypto == null) return null;
        return new RelayInvite(roomId, guestTicket, crypto);
    }

    void wipe() {
        crypto.wipe();
    }
}
