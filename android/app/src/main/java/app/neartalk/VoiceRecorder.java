package app.neartalk;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.SystemClock;
import java.io.IOException;
import java.util.Arrays;

/** A single hold. PCM never goes to storage, the network or Bluetooth. */
final class VoiceRecorder {
    private volatile boolean stop,cancel;
    void finish(){stop=true;}
    void cancel(){cancel=true;stop=true;}
    boolean cancelled(){return cancel;}

    short[] read(Context app,Runnable ready,Runnable limit) throws Exception {
        if(stop)return new short[0];
        if(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
            throw new SecurityException("Microphone unavailable");
        final int rate=VoiceFlow.RATE;
        int bytes=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(bytes<=0)throw new IOException("Unsupported microphone");
        short[] samples=new short[VoiceFlow.MAX_SAMPLES];
        AudioRecord source=null;
        try{
            source=new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setSampleRate(rate).build())
                    .setBufferSizeInBytes(Math.max(rate,bytes*2)).build();
            if(stop)return new short[0];
            source.startRecording();
            if(source.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Microphone busy");
            long start=SystemClock.elapsedRealtime(),lastRead=start;
            ready.run();
            int size=0;
            while(!cancel && size<samples.length){
                long now=SystemClock.elapsedRealtime();
                if(now-start>=VoiceFlow.SECONDS*1000L)break;
                boolean drain=stop;
                int count=source.read(samples,size,Math.min(1600,samples.length-size),AudioRecord.READ_NON_BLOCKING);
                if(count<0)throw new IOException("Microphone interrupted");
                if(count>0){size+=count;lastRead=now;}
                if(drain)break;
                if(count==0){
                    if(now-lastRead>1700)throw new IOException("Microphone timeout");
                    Thread.sleep(10);
                }
            }
            if(!stop)limit.run();
            return cancel?new short[0]:Arrays.copyOf(samples,size);
        }finally{
            Arrays.fill(samples,(short)0);
            if(source!=null){
                try{if(source.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING)source.stop();}
                finally{source.release();}
            }
        }
    }
}
