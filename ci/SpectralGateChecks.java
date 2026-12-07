package com.nexdrum.musicalworld;

/** Dependency-free DSP regression tests. */
public final class SpectralGateChecks {
    private static final int N=2048, LEN=N*8;
    private static float[] tone(int bin){float[] a=new float[LEN];for(int i=0;i<LEN;i++)a[i]=(float)(.25*Math.sin(2*Math.PI*bin*i/N));return a;}
    private static float[] run(float[] song,float[] mic,double depth,boolean bypass){
        float[] out=new float[LEN];new SpectralGate(N).process(song,song,mic,out,LEN,depth,1,bypass);return out;
    }
    private static float[] sensitive(float[] song,float[] mic,double depth,boolean bypass,double db){
        float[] out=new float[LEN];new SpectralGate(N).process(song,song,mic,out,LEN,depth,1,bypass,db);return out;
    }
    private static double rms(float[] a){double s=0;for(int i=N*4;i<LEN;i++)s+=a[i]*a[i];return Math.sqrt(s/(LEN-N*4));}
    private static float[] scale(float[] a,double gain){float[] b=a.clone();for(int i=0;i<b.length;i++)b[i]*=gain;return b;}
    private static float[] mix(float[] a,float[] b){float[] out=a.clone();for(int i=0;i<out.length;i++)out[i]+=b[i];return out;}
    private static double amplitude(float[] a,int bin){
        double r=0,q=0;int start=N*4;
        for(int i=start;i<LEN;i++){double phase=2*Math.PI*bin*i/N;r+=a[i]*Math.cos(phase);q+=a[i]*Math.sin(phase);}
        return 2*Math.hypot(r,q)/(LEN-start);
    }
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
        float[] quiet=scale(tone,.2),loud=scale(tone,3);
        check("loud environment limited to actual song peak",Math.abs(amplitude(run(quiet,loud,1,false),20)-.05)<1e-5);
        check("quiet environment passes unchanged",Math.abs(amplitude(run(loud,quiet,1,false),20)-.05)<1e-5);
        check("weak song peak below old reference still enforced",Math.abs(amplitude(run(scale(tone,.004),loud,1,false),20)-.001)<1e-5);
        float[] target=mix(quiet,scale(tone(80),2));
        float[] env=mix(loud,scale(tone(80),.4));
        float[] mixed=run(target,env,1,false);
        check("independent bin ceilings",Math.abs(amplitude(mixed,20)-.05)<1e-5&&Math.abs(amplitude(mixed,80)-.1)<1e-5);
        float[] stereo=new float[LEN];new SpectralGate(N).process(quiet,tone,loud,stereo,LEN,1,1,false);
        check("louder stereo channel defines ceiling",Math.abs(amplitude(stereo,20)-.25)<1e-5);
        check("partial gate depth blends toward dry",Math.abs(amplitude(run(quiet,loud,.5,false),20)-.4)<1e-5);
        float[] opposite=scale(loud,-1),phaseOut=run(quiet,opposite,1,false);
        double err=0;for(int i=N*4;i<LEN;i++)err=Math.max(err,Math.abs(phaseOut[i]+quiet[i-N]));
        check("environmental phase retained",err<1e-5);
        float[] faint=scale(tone,.04);
        double db=20*Math.log10(4);
        check("sensitivity raises faint environmental input",Math.abs(amplitude(sensitive(tone,faint,1,false,db),20)-.04)<1e-5);
        check("high sensitivity cannot exceed song ceiling",Math.abs(amplitude(sensitive(quiet,faint,1,false,36),20)-.05)<1e-5);
        check("sensitivity cannot create energy from silence",rms(sensitive(tone,zero,1,false,36))==0);
        check("silent song remains silent at maximum sensitivity",rms(sensitive(zero,loud,1,false,36))==0);
        check("transparency ignores sensitivity",Math.abs(amplitude(sensitive(zero,faint,1,true,36),20)-.01)<1e-5);
        check("zero gate depth ignores sensitivity",Math.abs(amplitude(sensitive(zero,faint,0,false,36),20)-.01)<1e-5);
        check("partial depth blends unboosted microphone",Math.abs(amplitude(sensitive(quiet,faint,.5,false,36),20)-.03)<1e-5);
        SpectralGate monitored=new SpectralGate(N);monitored.enableSpectrum(48000);
        float[] monitoredOut=new float[LEN];
        monitored.process(quiet,quiet,loud,monitoredOut,LEN,1,1,false,0);
        SpectralGate.SpectrumFrame snapshot=monitored.latestSpectrum();
        check("live monitor publishes all three spectra",snapshot!=null&&snapshot.song.length==96&&snapshot.environment.length==96&&snapshot.gated.length==96);
        float songPeak=0,envPeak=0,gatedPeak=0;boolean capped=true;
        for(int i=0;i<96;i++){
            songPeak=Math.max(songPeak,snapshot.song[i]);envPeak=Math.max(envPeak,snapshot.environment[i]);gatedPeak=Math.max(gatedPeak,snapshot.gated[i]);
            if(snapshot.gated[i]>snapshot.song[i]+1e-6)capped=false;
        }
        check("spectrum reflects real song and microphone peaks",Math.abs(songPeak-.05)<1e-5&&Math.abs(envPeak-.75)<1e-5&&Math.abs(gatedPeak-.05)<1e-5&&capped);
        check("monitor does not alter synthesized samples",java.util.Arrays.equals(monitoredOut,run(quiet,loud,1,false)));
    }
}
