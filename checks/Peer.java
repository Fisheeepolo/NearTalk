package app.neartalk;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

// CLI bridge for a synthetic ATT channel. No Bluetooth permissions or phone needed.
public final class Peer implements Conversation.Events {
    private static void say(String event) {System.out.println(event);}
    private static String encode(byte[] data){return Base64.getEncoder().encodeToString(data);}
    private static byte[] decode(String b){return Base64.getDecoder().decode(b);}
    @Override public void transmit(List<byte[]> parts){for(byte[] b:parts)say("part "+encode(b));}
    @Override public void connected(String lang){say("ready "+lang);}
    @Override public void received(String text){say("text "+encode(Wire.bytes(text)));}
    @Override public void delivered(int id){say("ack "+id);}
    @Override public void remoteLeft(){say("left");}
    public static void main(String[] args) throws Exception {
        Peer peer=new Peer();
        BufferedReader r=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8));
        Conversation chat=null;
        for(String command;(command=r.readLine())!=null;){
            String[] pieces=command.split(" ",2);
            switch(pieces[0]) {
                case "host":
                    Wire.Invitation invite=Wire.Invitation.create();
                    say("invite "+invite.encode());
                    chat=new Conversation(invite,true,"zh-Hans",peer);
                    break;
                case "join":
                    chat=new Conversation(Wire.Invitation.parse(pieces[1]),false,"fr",peer);
                    chat.start();
                    break;
                case "in": chat.consume(decode(pieces[1]));break;
                case "send":chat.sendText(Wire.string(decode(pieces[1])),0);break;
                case "end":chat.leave();break;
                default:throw new IllegalStateException();
            }
            say("done");System.out.flush();
        }
    }
}
