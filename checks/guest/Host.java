package app.neartalk;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

// A host for checks/guest.mjs. All input, including the invitation, stays in the test process pipes.
public final class Host implements Conversation.Events {
    private static void say(String line) { System.out.println(line); }
    private static String encode(byte[] bytes) { return Base64.getEncoder().encodeToString(bytes); }
    private static byte[] decode(String text) { return Base64.getDecoder().decode(text); }
    private Conversation chat;
    private Wire oldWire;
    private int rank;
    public void transmit(List<byte[]> parts) { for(byte[] part : parts) say("part " + encode(part)); }
    public void connected(String language) { say("ready " + language + " " + chat.node()); }
    public boolean canTranslate(String from, String to) { return rank >= 1; }
    public boolean canUseOpus(String from, String to) { return rank >= 2; }
    public void received(int id, String text) { say("text " + id + " " + encode(Wire.bytes(text))); }
    public void delivered(int id) { say("ack " + id); }
    public void remoteLeft() { say("left"); }
    public void translated(int id, String text) { throw new AssertionError("Guest promised no translations"); }
    public void backupRequested(int id) { throw new AssertionError("No backup expected"); }

    // New Conversation.sendText rejects blank messages. To exercise a legacy
    // sender, use the actual framing layer with explicit application records.
    private void oldClient(byte[] part) throws Exception {
        byte[] frame = oldWire.accept(part);
        if (frame == null) return;
        switch (frame[0]) {
            case Wire.HELLO:
                transmit(oldWire.seal(Wire.WELCOME, Wire.bytes("zh-Hans")));
                break;
            case Wire.READY:
                if (frame.length != 2 || frame[1] != 0) throw new AssertionError("Guest rank");
                transmit(oldWire.seal(Wire.CONFIRM, new byte[]{(byte)rank}));
                say("ready en LOCAL");
                break;
            case Wire.RECEIPT:
                if (frame.length != 5) throw new AssertionError("Receipt size");
                say("ack " + ByteBuffer.wrap(frame, 1, 4).getInt());
                break;
            default: throw new AssertionError("Unexpected guest packet");
        }
    }
    private void command(String line) throws Exception {
        String[] args = line.split(" ");
        switch(args[0]) {
            case "start":
                if (chat != null) chat.close();
                if (oldWire != null) oldWire.close();
                chat = null;
                oldWire = null;
                rank = Integer.parseInt(args[2]);
                String code = Wire.Invitation.create().encode();
                if (args[1].equals("NT2")) code = "NT2" + code.substring(3);
                if (args.length == 5 && args[4].equals("old"))
                    oldWire = new Wire(Wire.Invitation.parse(code), true);
                else chat = new Conversation(Wire.Invitation.parse(code), true, args[3], this);
                say("code " + code);
                break;
            case "in":
                if (oldWire != null) oldClient(decode(args[1]));
                else chat.consume(decode(args[1]));
                break;
            case "legacy":
                int type = args[1].equals("text") ? Wire.TEXT :
                        args[1].equals("opus") ? Wire.OPUS_TRANSLATION : Wire.TRANSLATION;
                String raw = args[3].equals("-") ? "" : Wire.string(decode(args[3]));
                transmit(oldWire.seal(type, Wire.numbered(Integer.parseInt(args[2]), raw)));
                break;
            case "text": chat.sendText(Wire.string(decode(args[1])), 0); break;
            case "translation":
                String text = args[3].equals("-") ? null : Wire.string(decode(args[3]));
                if (!chat.attach(Integer.parseInt(args[1]), text, args[2].equals("opus")))
                    throw new AssertionError("Translation rejected");
                break;
            case "end": chat.leave(); break;
            default: throw new AssertionError("Unknown command");
        }
    }
    public static void main(String[] args) throws Exception {
        Host host = new Host();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null;) {
                host.command(line);
                say("done");
                System.out.flush();
            }
        } finally {
            if (host.chat != null) host.chat.close();
            if (host.oldWire != null) host.oldWire.close();
        }
    }
}
