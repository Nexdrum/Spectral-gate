package com.nexdrum.musicalworld;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import android.os.Process;
import java.io.IOException;

final class AudioEngine implements Runnable {
    interface Listener { void update(String message,boolean finished); }
    private final Context context;
    private final Uri song;
    private final AudioDeviceInfo headphone;
    private final Listener listener;
    private final int size;
    private final Thread thread;
    volatile boolean stopped, transparent;
    volatile double reference=-24,depth=1,volume=.35;
    private static final int RATE=48000;
    AudioEngine(Context c,Uri song,AudioDeviceInfo headphone,int size,Listener listener){
        context=c.getApplicationContext();this.song=song;this.headphone=headphone;
        this.size=size;this.listener=listener;thread=new Thread(this,"MusicalWorld-audio");
    }
    void start(){thread.start();}
    void stop(){stopped=true;thread.interrupt();}
    static boolean isHeadphone(AudioDeviceInfo d){
        if(d==null)return false;
        switch(d.getType()){
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
            case AudioDeviceInfo.TYPE_HEARING_AID:
                return true;
            default:return false;
        }
    }
    static AudioDeviceInfo findHeadphone(AudioManager am){
        for(AudioDeviceInfo d:am.getDevices(AudioManager.GET_DEVICES_OUTPUTS))if(isHeadphone(d))return d;
        return null;
    }
    private void write(AudioTrack track,short[] data) throws IOException{
        int p=0;
        while(p<data.length&&!stopped){
            int n=track.write(data,p,data.length-p,AudioTrack.WRITE_NON_BLOCKING);
            if(n<0)throw new IOException("Audio output failed: "+n);
            if(n==0){try{Thread.sleep(2);}catch(InterruptedException e){stopped=true;}}
            else p+=n;
        }
    }
    @Override public void run(){
        AudioRecord record=null;AudioTrack track=null;
        String ending="Stopped";
        try(SongDecoder decoder=new SongDecoder(context,song,RATE)){
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            if(stopped)return;
            AudioManager am=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
            SpectralGate gate=new SpectralGate(size);
            int hop=gate.hop;
            int minIn=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            int minOut=AudioTrack.getMinBufferSize(RATE,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT);
            if(minIn<=0||minOut<=0)throw new IOException("48 kHz audio is not supported by this device");
            boolean raw="true".equalsIgnoreCase(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
            record=new AudioRecord.Builder()
                .setAudioSource(raw?MediaRecorder.AudioSource.UNPROCESSED:MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(minIn,hop*8)).build();
            track=new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(minOut,hop*8))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build();
            if(record.getState()!=AudioRecord.STATE_INITIALIZED||track.getState()!=AudioTrack.STATE_INITIALIZED)
                throw new IOException("Could not initialize audio");
            if(!track.setPreferredDevice(headphone))throw new IOException("Headphone route unavailable");
            short[] pcm=new short[hop],out=new short[hop*2];
            float[] mic=new float[hop],l=new float[hop],r=new float[hop],y=new float[hop];
            // Prime with silence only. Refuse to emit microphone audio on a speaker.
            track.play();
            for(int i=0;i<12&&!stopped&&!isHeadphone(track.getRoutedDevice());i++)write(track,out);
            if(stopped)return;
            if(!isHeadphone(track.getRoutedDevice()))throw new IOException("Connect headphones; speaker playback is disabled");
            record.startRecording();
            if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Microphone could not start");
            listener.update(raw?"Live • raw microphone requested":"Live • voice-recognition microphone (device may process audio)",false);
            int tail=0;
            while(!stopped){
                if(!isHeadphone(track.getRoutedDevice()))throw new IOException("Headphones disconnected");
                int read=0;
                while(read<hop&&!stopped){
                    int got=record.read(pcm,read,hop-read,AudioRecord.READ_NON_BLOCKING);
                    if(got<0)throw new IOException("Microphone error: "+got);
                    if(got==0){try{Thread.sleep(2);}catch(InterruptedException e){stopped=true;}}
                    else read+=got;
                }
                if(stopped)break;
                for(int i=0;i<hop;i++)mic[i]=pcm[i]/32768f;
                int frames=decoder.fill(l,r);
                gate.process(l,r,mic,y,hop,reference,depth,volume,transparent);
                for(int i=0;i<hop;i++){
                    short v=(short)Math.round(y[i]*32767);
                    out[2*i]=v;out[2*i+1]=v;
                }
                if(!isHeadphone(track.getRoutedDevice()))throw new IOException("Headphones disconnected");
                write(track,out);
                if(frames==0){tail+=hop;if(tail>=size){ending="Song finished";break;}}
            }
        }catch(Exception e){if(!stopped)ending=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
        finally{
            if(track!=null){try{track.pause();track.flush();}catch(Exception ignored){}track.release();}
            if(record!=null){try{record.stop();}catch(Exception ignored){}record.release();}
            listener.update(ending,true);
        }
    }
}
