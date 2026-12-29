package app.neartalk;

import android.os.SharedMemory;
import android.system.ErrnoException;
import androidx.annotation.RequiresApi;
import java.nio.ByteBuffer;

/** A process-local anonymous mapping. No backing file or handle is shared with a peer. */
@RequiresApi(27)
final class SpeechMemory extends SenseVoice.Workspace {
    private boolean mapped;

    @Override ByteBuffer allocate(int bytes) {
        // Android's allocateDirect may charge the whole output to the managed heap.
        // At 15 seconds, one output can exceed an older device's entire Java heap.
        try(SharedMemory memory=SharedMemory.create("NearTalk ASR",bytes)){
            ByteBuffer region=memory.mapReadWrite();
            mapped=true;
            // Closing the descriptor leaves this local mapping valid until unmap().
            return region;
        }catch(ErrnoException | UnsupportedOperationException | SecurityException unavailable){
            mapped=false;
            return super.allocate(bytes);
        }
    }

    @Override void free(ByteBuffer buffer) {
        if(mapped){
            mapped=false;
            SharedMemory.unmap(buffer);
        }
    }
}
