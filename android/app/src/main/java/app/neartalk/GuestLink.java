package app.neartalk;

/** A reusable download link and an ephemeral browser invitation never share key material. */
final class GuestLink {
    private GuestLink() {}
    private static final String BASE="https://fisheeepolo.github.io/NearTalk/#";
    static final String DOWNLOAD=BASE+"download";
    static String invitation(String raw) {
        Wire.Invitation checked=Wire.Invitation.parse(raw);
        if(checked==null)throw new IllegalArgumentException("Invalid invitation");
        checked.wipe();
        return BASE+raw;
    }
    static Wire.Invitation parse(String value) {
        if(value==null)return null;
        return Wire.Invitation.parse(value.startsWith(BASE)?value.substring(BASE.length()):value);
    }
}
