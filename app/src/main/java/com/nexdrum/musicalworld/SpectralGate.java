package com.nexdrum.musicalworld;

import java.util.Arrays;

/** Causal STFT. Only microphone complex bins enter the inverse FFT.
 * Periodic Hann, 8x overlap, exact squared-window normalization.
 * One microphone channel; the louder song channel defines each bin's ceiling.
 */
public final class SpectralGate {
    public final int n, hop;
    private final double[] window, norm, left, right, mic, ola, re, im, mask, cos, sin;
    private final int[] rev;
    private int pos, count;
    private double gain, bypass, windowSum;
    private int[] bandStart,bandEnd;
    private int spectrumInterval,spectrumCountdown;
    private volatile SpectrumFrame latestSpectrum;
    public static final class SpectrumFrame {
        public final float[] song, environment, gated;
        SpectrumFrame(int bands){song=new float[bands];environment=new float[bands];gated=new float[bands];}
    }
    /** Optional log-frequency peak monitor. Enable on the audio thread before processing. */
    public void enableSpectrum(int sampleRate){
        if(sampleRate<=60)throw new IllegalArgumentException("Invalid sample rate");
        final int bands=96;
        bandStart=new int[bands];bandEnd=new int[bands];
        double ratio=(sampleRate/2.0)/30.0;
        for(int i=0;i<bands;i++){
            double lo=30*Math.pow(ratio,i/(double)bands);
            double hi=30*Math.pow(ratio,(i+1)/(double)bands);
            int a=Math.max(1,Math.min(n/2,(int)Math.ceil(lo*n/sampleRate)));
            int b=Math.max(1,Math.min(n/2,(int)Math.floor(hi*n/sampleRate)));
            if(b<a){a=b=Math.max(1,Math.min(n/2,(int)Math.round(Math.sqrt(lo*hi)*n/sampleRate)));}
            bandStart[i]=a;bandEnd[i]=b;
        }
        spectrumInterval=Math.max(1,(int)Math.ceil(sampleRate/(25.0*hop)));
        spectrumCountdown=0;
    }
    public SpectrumFrame latestSpectrum(){return latestSpectrum;}
    private static double binGain(double environmental,double ceiling,double depth,double inputGain){
        double limited=environmental>0?Math.min(inputGain,ceiling/environmental):0;
        return 1-depth+depth*limited;
    }
    private void publishSpectrum(double depth,double inputGain){
        if(bandStart==null)return;
        if(spectrumCountdown>0){spectrumCountdown--;return;}
        spectrumCountdown=spectrumInterval-1;
        SpectrumFrame snap=new SpectrumFrame(bandStart.length);
        for(int i=0;i<bandStart.length;i++){
            double songPeak=0,envPeak=0,outPeak=0;
            for(int k=bandStart[i];k<=bandEnd[i];k++){
                double normalization=(k==n/2?1:2)/windowSum;
                double environmental=Math.hypot(re[k],im[k]);
                songPeak=Math.max(songPeak,mask[k]*normalization);
                envPeak=Math.max(envPeak,environmental*normalization);
                outPeak=Math.max(outPeak,environmental*binGain(environmental,mask[k],depth,inputGain)*normalization);
            }
            snap.song[i]=(float)songPeak;
            snap.environment[i]=(float)envPeak;
            snap.gated[i]=(float)outPeak;
        }
        latestSpectrum=snap; // Published once, then read-only by UI.
    }
    public SpectralGate(int size) {
        if (size < 2048 || size > 16384 || Integer.bitCount(size) != 1)
            throw new IllegalArgumentException("Unsupported FFT size");
        n=size; hop=n/8;
        window=new double[n]; norm=new double[n]; left=new double[n];
        right=new double[n]; mic=new double[n]; ola=new double[n];
        re=new double[n]; im=new double[n]; mask=new double[n/2+1];
        cos=new double[n/2]; sin=new double[n/2]; rev=new int[n];
        int bits=Integer.numberOfTrailingZeros(n);
        for(int i=0;i<n;i++){
            window[i]=0.5-0.5*Math.cos(2*Math.PI*i/n);
            windowSum+=window[i];
            rev[i]=Integer.reverse(i) >>> (32-bits);
        }
        for(int i=0;i<n;i++){
            double s=0;
            for(int j=0;j<8;j++){double w=window[(i+j*hop)%n];s+=w*w;}
            norm[i]=window[i]/s;
        }
        for(int k=0;k<n/2;k++){cos[k]=Math.cos(2*Math.PI*k/n);sin[k]=Math.sin(2*Math.PI*k/n);}
    }
    private void fft(boolean inverse){
        for(int i=0;i<n;i++){int j=rev[i];if(j>i){
            double t=re[i];re[i]=re[j];re[j]=t;t=im[i];im[i]=im[j];im[j]=t;
        }}
        for(int m=2;m<=n;m*=2){int half=m/2,step=n/m;
            for(int a=0;a<n;a+=m)for(int b=0;b<half;b++){
                int p=a+b,q=p+half,k=b*step;
                double c=cos[k],s=(inverse?1:-1)*sin[k];
                double tr=c*re[q]-s*im[q],ti=s*re[q]+c*im[q];
                re[q]=re[p]-tr;im[q]=im[p]-ti;re[p]+=tr;im[p]+=ti;
            }
        }
        if(inverse)for(int i=0;i<n;i++){re[i]/=n;im[i]/=n;}
    }
    private void transform(double[] input){
        for(int i=0;i<n;i++){re[i]=input[(pos+i)%n]*window[i];im[i]=0;}
        fft(false);
    }
    private void accumulate(double[] input){
        transform(input);
        for(int k=0;k<=n/2;k++){
            // Identical FFT/window scaling for song and mic: raw magnitudes are comparable.
            double a=Math.hypot(re[k],im[k]);
            mask[k]=Math.max(mask[k],a);
        }
    }
    private void frame(double depth,double inputGain){
        Arrays.fill(mask,0);
        accumulate(left);accumulate(right);
        transform(mic);
        publishSpectrum(depth,inputGain);
        for(int k=0;k<=n/2;k++){
            double environmental=Math.hypot(re[k],im[k]);
            // Adjustable capture sensitivity is applied only inside the ceiling.
            // At full depth: magnitude = min(inputGain * environmental, song).
            // No time-domain preamp clipping; phase is unchanged.
            double g=binGain(environmental,mask[k],depth,inputGain);
            re[k]*=g;im[k]*=g;
            if(k>0&&k<n/2){re[n-k]*=g;im[n-k]*=g;}
        }
        fft(true);
        for(int i=0;i<n;i++)ola[(pos+i)%n]+=re[i]*norm[i];
    }
    /** Equal-length buffers; transparency crossfades to delay-matched dry mic. */
    public void process(float[] songL,float[] songR,float[] input,float[] output,int length,
                        double depth,double volume,boolean transparent){
        process(songL,songR,input,output,length,depth,volume,transparent,0);
    }
    /** Sensitivity in dB, applied only to the gated component, not dry or transparency. */
    public void process(float[] songL,float[] songR,float[] input,float[] output,int length,
                        double depth,double volume,boolean transparent,double sensitivityDb){
        double inputGain=Math.pow(10,Math.max(0,Math.min(36,sensitivityDb))/20);
        depth=Math.max(0,Math.min(1,depth));volume=Math.max(0,Math.min(1,volume));
        for(int i=0;i<length;i++){
            gain+=(volume-gain)*0.005;
            bypass+=((transparent?1:0)-bypass)*0.005;
            double y=(ola[pos]*(1-bypass)+mic[pos]*bypass)*gain;
            output[i]=(float)Math.max(-1,Math.min(1,y));
            ola[pos]=0;
            left[pos]=songL[i];right[pos]=songR[i];mic[pos]=input[i];
            pos=(pos+1)%n;
            if(++count==hop){count=0;frame(depth,inputGain);}
        }
    }
}
