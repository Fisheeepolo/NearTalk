package app.neartalk;

/** Common interface shared by BleLink (offline BLE) and RelayLink (online HTTPS/WSS). */
interface ChatLink {
    boolean canSend();
    int post(String message);
    Conversation.Node node();
    boolean prefersOpus();
    boolean localOpus();
    boolean legacy();
    boolean hasBackup();
    boolean attach(int id, String value);
    boolean attach(int id, String value, boolean opus);
    boolean askBackup(int id);
    void leave();
    void close();

    default boolean isOnlineRelay() { return false; }
    default String serviceToken() { return ""; }
    default boolean serverTranslationAvailable() { return false; }
}
