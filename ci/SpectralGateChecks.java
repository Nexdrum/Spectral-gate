package com.nexdrum.musicalworld;

/** Dependency-free equivalents of the six DSP regression tests. */
public final class SpectralGateChecks {
    private static final int N=2048, LEN=N*8;
    private static float[] tone(int bin){float[] a=new float[LEN];for(int i=0;i<LEN;i++)a[i]=(float)(.25*Math.sin(2*Math.PI*bin*i/N));return a;}
    private static float[] run(float[] song,float[] mic,double depth,boolean bypass){
        float[] out=new float[LEN];new SpectralGate(N).process(song,song,mic,out,LEN,-24,depth,1,bypass);return out;
    }
    private static double rms(float[] a){double s=0;for(int i=N*4;i<LEN;i++)s+=a[i]*a[i];return Math.sqrt(s/(LEN-N*4));}
    private static void check(String name,boolean pass){
        if(!pass)throw new AssertionError(name);
        System.out.println("PASS: "+name);
    }
    public static void main(String[] args){
        float[] tone=tone(20),zero=new float[LEN];
        check("silent microphone",rms(run(tone,zero,1,false))==0);
        check("silent song",rms(run(zero,tone,1,false))==0);
        check("unrelated frequency rejection",rms(run(tone,tone(80),1,false))<1e-5);
        check("matching frequency",Math.abs(rms(tone)-rms(run(tone,tone,1,false)))<=.002);
        float[] dry=run(zero,tone,0,false);
        double max=0;for(int i=N*4;i<LEN;i++)max=Math.max(max,Math.abs(tone[i-N]-dry[i]));
        check("dry overlap-add reconstruction",max<=1e-5);
        check("transparency",Math.abs(rms(tone)-rms(run(zero,tone,1,true)))<=.002);
    }
}
