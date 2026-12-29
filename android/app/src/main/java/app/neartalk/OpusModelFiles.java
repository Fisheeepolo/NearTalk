package app.neartalk;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Six fixed, versioned artifacts. A partial model must never count as a working pair. */
final class OpusModelFiles {
    record Entry(String name,long bytes,String sha,String source) {}
    private static final String[] NAMES={"en.dict","en-encoder.onnx","en-decoder.onnx",
            "zh.dict","zh-encoder.onnx","zh-decoder.onnx"};
    final List<Entry> entries;
    final long total;
    private final File dir;

    OpusModelFiles(File dir,InputStream manifest) throws IOException {
        this.dir=dir;
        long count=0;
        List<Entry> items=new ArrayList<>();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(manifest,StandardCharsets.UTF_8))) {
            for(String name:NAMES) {
                String row=reader.readLine();
                String[] fields=row==null?new String[0]:row.split(" ");
                if(fields.length!=4 || !fields[0].equals(name) || !fields[1].matches("[0-9]{1,9}") ||
                        !fields[2].matches("[a-f0-9]{64}") ||
                        !(name.endsWith(".dict")?fields[3].equals("-"):
                        fields[3].startsWith("https://huggingface.co/Xenova/opus-mt-"))) throw new IOException("Invalid manifest");
                long size=Long.parseLong(fields[1]);
                if(size<=0)throw new IOException("Empty model");
                items.add(new Entry(name,size,fields[2],fields[3]));
                count+=size;
            }
            if(reader.readLine()!=null) throw new IOException("Unexpected file");
        }
        entries=Collections.unmodifiableList(items);
        total=count;
    }
    File folder(){return dir;}
    File file(Entry e){return new File(dir,e.name());}
    boolean complete() {
        for(Entry e:entries) if(file(e).length()!=e.bytes())return false;
        return true;
    }
    long missing() {
        long n=0;
        for(Entry e:entries)if(file(e).length()!=e.bytes())n+=e.bytes();
        return n;
    }
    boolean hasFiles(){String[] files=dir.list();return files!=null && files.length>0;}
    private MessageDigest digest() {
        try{return MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    private static String hex(byte[] bytes) {
        StringBuilder b=new StringBuilder(bytes.length*2);
        for(byte v:bytes)b.append(Character.forDigit((v>>4)&15,16)).append(Character.forDigit(v&15,16));
        return b.toString();
    }
    boolean valid(Entry e) throws IOException {
        if(file(e).length()!=e.bytes())return false;
        try(InputStream in=new FileInputStream(file(e))) {
            MessageDigest hash=digest();
            byte[] chunk=new byte[131072];
            for(int n;(n=in.read(chunk))!=-1;)hash.update(chunk,0,n);
            return e.sha().equals(hex(hash.digest()));
        }
    }
    void install(Entry e,InputStream in,LongConsumer progress,BooleanSupplier cancel) throws IOException {
        if(!dir.isDirectory() && !dir.mkdirs())throw new IOException("Directory unavailable");
        File part=new File(dir,e.name()+".part");
        try {
            MessageDigest hash=digest();
            try(FileOutputStream out=new FileOutputStream(part)) {
                long done=0;
                byte[] buffer=new byte[131072];
                for(int n;(n=in.read(buffer))!=-1;) {
                    if(cancel.getAsBoolean())throw new InterruptedIOException();
                    if((done+=n)>e.bytes())throw new IOException("Wrong model size");
                    hash.update(buffer,0,n);
                    out.write(buffer,0,n);
                    progress.accept(done);
                }
                if(done!=e.bytes() || !hex(hash.digest()).equals(e.sha()))throw new IOException("Model verification failed");
                out.getFD().sync();
            }
            if(cancel.getAsBoolean())throw new InterruptedIOException();
            if(!part.renameTo(file(e)))throw new IOException("Model commit failed");
        } finally {
            if(part.exists())part.delete();
        }
    }
    boolean erase() {
        boolean ok=true;
        for(Entry e:entries) {
            File f=file(e),partial=new File(dir,e.name()+".part");
            if(f.exists() && !f.delete())ok=false;
            if(partial.exists() && !partial.delete())ok=false;
        }
        return ok;
    }
}
