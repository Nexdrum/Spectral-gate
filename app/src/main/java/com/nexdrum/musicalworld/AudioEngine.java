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
    private boolean routeVerified;
    private final Listener listener;
    private final int size;
    private final Thread thread;
    volatile boolean stopped, transparent, paused;
    private long writtenFrames;
    volatile double depth=1,volume=.35,sensitivityDb=12;
    private static final int RATE=48000;
    volatile long positionMs,durationMs=-1;
    volatile SpectralGate.SpectrumFrame spectrum;
    AudioEngine(Context c,Uri song,AudioDeviceInfo headphone,int size,Listener listener){
        context=c.getApplicationContext();this.song=song;this.headphone=headphone;
        this.size=size;this.listener=listener;thread=new Thread(this,"MusicalWorld-audio");
    }
    void start(){thread.start();}
    void stop(){stopped=true;thread.interrupt();}
    void setPaused(boolean value){paused=value;}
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
    static boolean isBluetooth(AudioDeviceInfo d){
        if(d==null)return false;
        int t=d.getType();
        return t==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t==AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            || t==AudioDeviceInfo.TYPE_BLE_HEADSET || t==AudioDeviceInfo.TYPE_BLE_SPEAKER
            || t==AudioDeviceInfo.TYPE_HEARING_AID;
    }
    static boolean isSelectable(AudioDeviceInfo d){
        return isHeadphone(d) || (d!=null && d.getType()==AudioDeviceInfo.TYPE_BLE_SPEAKER);
    }
    static String describe(AudioDeviceInfo d){
        if(d==null)return "not routed yet";
        String type;
        switch(d.getType()){
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:type="Bluetooth media (A2DP)";break;
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:type="Bluetooth call audio (SCO)";break;
            case AudioDeviceInfo.TYPE_BLE_HEADSET:type="Bluetooth LE headset";break;
            case AudioDeviceInfo.TYPE_BLE_SPEAKER:type="Bluetooth LE speaker classification";break;
            case AudioDeviceInfo.TYPE_HEARING_AID:type="Hearing aid";break;
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:type="Phone speaker";break;
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:type="Phone earpiece";break;
            default:type="Audio device type "+d.getType();
        }
        return d.getProductName()+" · "+type;
    }
    static AudioDeviceInfo[] candidates(AudioManager am){
        java.util.ArrayList<AudioDeviceInfo> list=new java.util.ArrayList<>();
        for(AudioDeviceInfo d:am.getDevices(AudioManager.GET_DEVICES_OUTPUTS))if(isSelectable(d))list.add(d);
        list.sort((a,b)->Integer.compare(rank(a),rank(b)));
        return list.toArray(new AudioDeviceInfo[0]);
    }
    private static int rank(AudioDeviceInfo d){
        if(d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO)return 3;
        if(d.getType()==AudioDeviceInfo.TYPE_BLE_SPEAKER)return 2;
        return 0;
    }
    private boolean allowedRoute(AudioDeviceInfo d){
        // Never allow the phone speaker. An LE speaker classification is accepted only
        // when explicitly selected by the listener as their headphones.
        if(d==null)return false;
        if(d.getId()==headphone.getId() && d.getType()==headphone.getType())return true;
        // Android can change Bluetooth profile on the same physical endpoint.
        if(!isBluetooth(headphone)||!isBluetooth(d)||!isHeadphone(d))return false;
        String a=headphone.getAddress(),b=d.getAddress();
        return a!=null&&!a.isEmpty()&&a.equals(b);
    }
    private void verifyRoute(AudioTrack track) throws IOException {
        if(!allowedRoute(track.getRoutedDevice())){
            track.setVolume(0f);
            throw new IOException("Output route changed: "+describe(track.getRoutedDevice())+". Select your headphones in Android media output.");
        }
    }
    private void awaitRoute(AudioTrack track,short[] silence) throws IOException {
        routeVerified=false;
        track.setVolume(0f);
        long deadline=System.nanoTime()+4_000_000_000L;
        while(!stopped && System.nanoTime()<deadline){
            if(allowedRoute(track.getRoutedDevice()))return;
            int n=track.write(silence,0,silence.length,AudioTrack.WRITE_NON_BLOCKING);
            if(n<0)throw new IOException("Audio output failed: "+n);
            writtenFrames+=n/2;
            try{Thread.sleep(10);}catch(InterruptedException ex){stopped=true;return;}
        }
        if(!stopped)throw new IOException("Could not route to "+describe(headphone)+". Actual output: "+describe(track.getRoutedDevice())+". Select headphones in Android media output and retry.");
    }
    private void write(AudioTrack track,short[] data) throws IOException{
        int p=0;
        while(p<data.length&&!stopped){
            if(routeVerified)verifyRoute(track);
            int n=track.write(data,p,data.length-p,AudioTrack.WRITE_NON_BLOCKING);
            if(n<0)throw new IOException("Audio output failed: "+n);
            if(n==0){try{Thread.sleep(2);}catch(InterruptedException e){stopped=true;}}
            else {p+=n;writtenFrames+=n/2;}
        }
    }
    private void drain(AudioTrack track) throws IOException {
        long deadline=System.nanoTime()+2_000_000_000L;
        while(!stopped&&!paused&&Integer.toUnsignedLong(track.getPlaybackHeadPosition())<writtenFrames&&System.nanoTime()<deadline){
            verifyRoute(track);
            try{Thread.sleep(5);}catch(InterruptedException ex){stopped=true;}
        }
    }
    @Override public void run(){
        AudioRecord record=null;AudioTrack track=null;
        String ending="Stopped";
        try(SongDecoder decoder=new SongDecoder(context,song,RATE)){
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            if(stopped)return;
            AudioManager am=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
            durationMs=decoder.durationMs();
            SpectralGate gate=new SpectralGate(size);
            gate.enableSpectrum(RATE);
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
                .setPerformanceMode(isBluetooth(headphone)?AudioTrack.PERFORMANCE_MODE_NONE:AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build();
            if(record.getState()!=AudioRecord.STATE_INITIALIZED||track.getState()!=AudioTrack.STATE_INITIALIZED)
                throw new IOException("Could not initialize audio");
            // A preferred route is a hint, not a guarantee. Verify the actual route below.
            track.setPreferredDevice(headphone);
            for(AudioDeviceInfo d:am.getDevices(AudioManager.GET_DEVICES_INPUTS)){
                if(d.getType()==AudioDeviceInfo.TYPE_BUILTIN_MIC){record.setPreferredDevice(d);break;}
            }
            short[] pcm=new short[hop],out=new short[hop*2];
            float[] mic=new float[hop],l=new float[hop],r=new float[hop],y=new float[hop];
            // Prime with silence only. Refuse to emit microphone audio on a speaker.
            track.setVolume(0f);
            track.play();
            awaitRoute(track,out);
            if(stopped)return;
            record.startRecording();
            if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Microphone could not start");
            // Microphone activation can trigger a Bluetooth route change.
            awaitRoute(track,out);
            if(stopped)return;
            routeVerified=true;
            verifyRoute(track);
            track.setVolume(1f);
            listener.update("Live • "+describe(track.getRoutedDevice())+(raw?" • raw mic requested":" • voice-recognition mic"),false);
            int tail=0;
            long songFrames=0;
            while(!stopped){
                if(paused){
                    // Freeze the decoder and its position; release mic capture while paused.
                    track.setVolume(0f);track.pause();track.flush();writtenFrames=0;
                    record.stop();spectrum=null;
                    listener.update("Paused",false);
                    while(paused&&!stopped){
                        try{Thread.sleep(20);}catch(InterruptedException ex){stopped=true;}
                    }
                    if(stopped)break;
                    // Discard old environmental overlap; the song decoder stays in place.
                    gate=new SpectralGate(size);gate.enableSpectrum(RATE);
                    java.util.Arrays.fill(out,(short)0);
                    track.play();awaitRoute(track,out);
                    if(stopped)break;
                    record.startRecording();
                    if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Microphone could not resume");
                    awaitRoute(track,out);
                    if(stopped)break;
                    routeVerified=true;verifyRoute(track);track.setVolume(1f);
                    listener.update("Live • "+describe(track.getRoutedDevice()),false);
                    if(paused)continue;
                }
                verifyRoute(track);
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
                gate.process(l,r,mic,y,hop,depth,volume,transparent,sensitivityDb);
                for(int i=0;i<hop;i++){
                    short v=(short)Math.round(y[i]*32767);
                    out[2*i]=v;out[2*i+1]=v;
                }
                verifyRoute(track);
                write(track,out);
                if(stopped)break;
                songFrames+=frames;
                positionMs=songFrames*1000/RATE;
                spectrum=gate.latestSpectrum();
                if(frames==0){tail+=hop;if(tail>=size){drain(track);if(!stopped)ending="Song finished";break;}}
            }
        }catch(Exception e){if(!stopped)ending=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
        finally{
            if(track!=null){try{track.pause();track.flush();}catch(Exception ignored){}track.release();}
            if(record!=null){try{record.stop();}catch(Exception ignored){}record.release();}
            listener.update(ending,true);
        }
    }
}
