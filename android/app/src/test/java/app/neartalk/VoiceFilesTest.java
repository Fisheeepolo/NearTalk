package app.neartalk;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class VoiceFilesTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private String manifest() throws Exception{
        return new String(Files.readAllBytes(new File("src/main/assets/voice/manifest.txt").toPath()),StandardCharsets.UTF_8);
    }
    private ModelFiles read(String contents) throws IOException{
        return new ModelFiles(temp.getRoot(),new ByteArrayInputStream(contents.getBytes(StandardCharsets.UTF_8)),ModelFiles.Type.VOICE);
    }
    @Test public void independentPacksAndGuardedPaths() throws Exception{
        String text=manifest();
        ModelFiles pack=read(text);
        assertEquals(241753838L,pack.total);
        assertEquals(3,pack.entries.size());
        assertEquals(pack.total,pack.missing());
        assertFalse(pack.complete());
        assertNotEquals(ModelFiles.Type.OPUS.directory,ModelFiles.Type.VOICE.directory);
        assertThrows(IOException.class,()->read(text.replace("tokens.txt","../tokens.txt")));
        assertThrows(IOException.class,()->read(text.replace("https:","http:")));
        assertThrows(IOException.class,()->read(text.replace("raw.githubusercontent.com","example.org")));
        assertThrows(IOException.class,()->read(text.substring(text.indexOf('\n')+1)));
    }
    @Test public void badDataDoesNotPublish() throws Exception{
        ModelFiles pack=read(manifest());ModelFiles.Entry weight=pack.entries.get(0);
        assertThrows(IOException.class,()->pack.install(weight,new ByteArrayInputStream(new byte[19]),v->{},()->false));
        assertFalse(pack.hasFiles());
        assertFalse(pack.complete());
    }
}
