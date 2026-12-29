package app.neartalk;

import java.nio.FloatBuffer;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SenseFeaturesTest {
    private static FloatBuffer raw(short[] pcm) {
        float[] scale=new float[560];
        Arrays.fill(scale,1f);
        return new SenseFeatures().extract(pcm,new float[560],scale);
    }

    @Test public void snipsPartialWindowsAndRoundsUpBySixFrames() {
        assertEquals(0,SenseFeatures.rows(0));
        assertEquals(0,raw(new short[399]).remaining());
        assertEquals(560,raw(new short[400]).remaining());
        assertEquals(1,SenseFeatures.rows(1359));
        assertEquals(2,SenseFeatures.rows(1360));
        assertEquals(250,SenseFeatures.rows(15*16000));
        assertEquals(500,SenseFeatures.rows(30*16000));
    }

    @Test public void removesConstantOffsetAndAppliesCmvnToEachStackPosition() {
        short[] samples=new short[1360];
        Arrays.fill(samples,Short.MIN_VALUE);
        float[] shift=new float[560],scale=new float[560];
        for(int i=0;i<560;i++) {
            shift[i]=(i-101)*0.25f;
            scale[i]=0.01f*(i+1);
        }
        FloatBuffer data=new SenseFeatures().extract(samples,shift,scale);
        assertTrue(data.isDirect());
        float floor=(float)Math.log(Math.ulp(1f));
        for(int i=0;i<1120;i++)assertEquals((floor+shift[i%560])*scale[i%560],data.get(),0.0001f);
    }

    @Test public void deterministicSignalMatchesIndependentKaldiFilterbank() {
        // Reference values from kaldi-native-fbank 1.24.0, Hamming, dither 0,
        // 80 bins (20 Hz to Nyquist), raw 16-bit magnitudes. No recorded audio required.
        short[] signal=new short[2320];
        for(int i=0;i<signal.length;i++)signal[i]=(short)((i*997+811)%32003-16000);
        FloatBuffer data=raw(signal);
        int[] bins={0,5,30,50,79,240,292,332,550,559};
        float[][] expected={
            {13.429418f,14.119515f,18.091314f,20.106129f,23.541567f,13.429418f,24.812647f,14.777258f,22.505119f,23.428434f},
            {15.630280f,14.865745f,17.807287f,19.838196f,23.428434f,14.049475f,24.815086f,16.085552f,22.538330f,23.454102f},
            {15.233971f,14.777726f,17.831762f,19.908087f,23.454102f,13.319550f,24.815792f,16.242634f,22.582111f,23.488220f}
        };
        for(int i=0;i<expected.length;i++)
            for(int k=0;k<bins.length;k++)assertEquals(expected[i][k],data.get(560*i+bins[k]),0.0003f);
        for(int k=0;k<80;k++)for(int repeat=1;repeat<=3;repeat++) {
            assertEquals(data.get(k),data.get(80*repeat+k),0f);
            assertEquals(data.get(1120+240+k),data.get(1120+240+80*repeat+k),0f);
        }
    }

    @Test public void freshClipNeverReusesThePreviousTail() {
        SenseFeatures features=new SenseFeatures();
        float[] zero=new float[560],one=new float[560];
        Arrays.fill(one,1f);
        short[] previous=new short[4200];
        for(int i=0;i<previous.length;i++)previous[i]=(short)(i*777);
        features.extract(previous,zero,one);
        short[] silence=new short[1760];
        assertEquals(raw(silence),features.extract(silence,zero,one));
        assertThrows(IllegalArgumentException.class,()->features.extract(silence,one,new float[559]));
    }
}
