package com.nexdrum.musicalworld;
import org.junit.Test;
import static org.junit.Assert.*;

public class SpectralGateTest {
    private static final int N=2048, LEN=N*8;
    private float[] tone(int bin){float[] a=new float[LEN];for(int i=0;i<LEN;i++)a[i]=(float)(.25*Math.sin(2*Math.PI*bin*i/N));return a;}
    private float[] run(float[] song,float[] mic,double depth,boolean bypass){
        float[] out=new float[LEN];new SpectralGate(N).process(song,song,mic,out,LEN,depth,1,bypass);return out;
    }
    private double rms(float[] a){double s=0;for(int i=N*4;i<LEN;i++)s+=a[i]*a[i];return Math.sqrt(s/(LEN-N*4));}
    @Test public void silentMic(){assertEquals(0,rms(run(tone(20),new float[LEN],1,false)),0);}
    @Test public void silentSong(){assertEquals(0,rms(run(new float[LEN],tone(20),1,false)),0);}
    @Test public void rejectsUnrelatedBin(){assertTrue(rms(run(tone(20),tone(80),1,false))<1e-5);}
    @Test public void passesMatchingBin(){assertEquals(rms(tone(20)),rms(run(tone(20),tone(20),1,false)),.002);}
    @Test public void dryReconstruction(){float[] mic=tone(20),out=run(new float[LEN],mic,0,false);for(int i=N*4;i<LEN;i++)assertEquals(mic[i-N],out[i],1e-5);}
    private float[] scale(float[] a,double gain){float[] b=a.clone();for(int i=0;i<b.length;i++)b[i]*=gain;return b;}
    @Test public void capsLoudEnvironment(){float[] quiet=scale(tone(20),.2),loud=scale(tone(20),3);assertEquals(rms(quiet),rms(run(quiet,loud,1,false)),1e-5);}
    @Test public void doesNotBoostQuietEnvironment(){float[] quiet=scale(tone(20),.2),loud=scale(tone(20),3);assertEquals(rms(quiet),rms(run(loud,quiet,1,false)),1e-5);}
    @Test public void capsBelowOldReference(){float[] quiet=scale(tone(20),.004);assertEquals(rms(quiet),rms(run(quiet,tone(20),1,false)),1e-5);}
    @Test public void sensitiveInputStillCapped(){
        float[] quiet=scale(tone(20),.2),faint=scale(tone(20),.04),out=new float[LEN];
        new SpectralGate(N).process(quiet,quiet,faint,out,LEN,1,1,false,36);
        assertEquals(rms(quiet),rms(out),1e-5);
    }
    @Test public void transparency(){assertEquals(rms(tone(20)),rms(run(new float[LEN],tone(20),1,true)),.002);}
}
