package com.nexdrum.musicalworld;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;

public final class MainActivity extends Activity {
    private static final int PICK=10,MIC=11;
    private static final int BG=0xff101017,PANEL=0xff211e2a,PINK=0xfff276bb,MUTED=0xffb5acbf;
    private Uri song;
    private AudioEngine engine;
    private TextView trackName,status,elapsedTime,totalTime;
    private ProgressBar songProgress;
    private SpectrumView spectrumView;
    private long selectedDuration=-1;
    private final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable monitorTick=new Runnable(){
        @Override public void run(){
            AudioEngine active=engine;
            if(active==null)return;
            showProgress(active.positionMs,active.durationMs>0?active.durationMs:selectedDuration);
            spectrumView.setSpectrum(active.spectrum);
            ui.postDelayed(this,40);
        }
    };
    private Button play,pick,transparency;
    private Spinner resolution;
    private AudioManager audioManager;
    private AudioFocusRequest focus;
    private boolean transparent;
    private int fft=8192;
    private double depth=1,volume=.35,sensitivityDb=12;
    private final BroadcastReceiver unplug=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){stop("Headphone route changed");}
    };
    private final AudioDeviceCallback deviceCallback=new AudioDeviceCallback(){
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices){
            for(AudioDeviceInfo d:devices)if(engine!=null&&AudioEngine.isSelectable(d)){stop("Audio device disconnected");break;}
        }
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        audioManager=(AudioManager)getSystemService(AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20),dp(20),dp(20),dp(20));scroll.addView(root);
        if(android.os.Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(dp(20)+bars.left,dp(20)+bars.top,dp(20)+bars.right,dp(20)+bars.bottom);return insets;
        });
        setContentView(scroll);
        TextView title=text("Musical World",34,PINK);title.setTypeface(null,Typeface.BOLD);root.addView(title);
        root.addView(text("LET THE WORLD PLAY YOUR MUSIC",12,MUTED));
        LinearLayout player=card(root);
        trackName=text("No song selected",20,Color.WHITE);player.addView(trackName);
        player.addView(text("Live spectral monitor",14,MUTED));
        spectrumView=new SpectrumView(this);
        player.addView(spectrumView,new LinearLayout.LayoutParams(-1,dp(200)));
        LinearLayout legend=new LinearLayout(this);legend.setOrientation(LinearLayout.VERTICAL);
        legend.addView(text("●  MP3 spectral ceiling",12,PINK));
        legend.addView(text("●  Environment (raw mic)",12,0xff67d6be));
        legend.addView(text("●  Gated output (before volume / transparency)",12,0xffb6a4ff));
        player.addView(legend);
        songProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        songProgress.setMax(10000);songProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(PINK));
        songProgress.setContentDescription("Song progress");player.addView(songProgress,new LinearLayout.LayoutParams(-1,dp(14)));
        LinearLayout times=new LinearLayout(this);times.setOrientation(LinearLayout.HORIZONTAL);
        elapsedTime=text("0:00",13,MUTED);totalTime=text("--:--",13,MUTED);totalTime.setGravity(Gravity.END);
        times.addView(elapsedTime,new LinearLayout.LayoutParams(0,-2,1));
        times.addView(totalTime,new LinearLayout.LayoutParams(0,-2,1));player.addView(times);
        player.addView(text("Song analysis position · MP3 is never played directly",11,MUTED));
        pick=button("Choose MP3");player.addView(pick);pick.setOnClickListener(v->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i,PICK);
        });
        play=button("Start performance");player.addView(play);play.setEnabled(false);
        play.setOnClickListener(v->{if(engine!=null)stop("Stopped");else startWithPermission();});
        transparency=button("Transparency: off");player.addView(transparency);transparency.setOnClickListener(v->{
            transparent=!transparent;
            transparency.setText(transparent?"Transparency: on":"Transparency: off");
            if(engine!=null)engine.transparent=transparent;
        });
        status=text("Connect wired or Bluetooth headphones and choose an MP3.",14,MUTED);player.addView(status);
        LinearLayout controls=card(root);
        controls.addView(text("Spectral controls",20,Color.WHITE));
        controls.addView(text("FFT resolution (changes next performance)",14,MUTED));
        resolution=new Spinner(this);
        String[] choices={"2,048 • responsive","4,096","8,192 • detailed","16,384 • fine"};
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        resolution.setAdapter(adapter);resolution.setSelection(2);controls.addView(resolution);
        resolution.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View view,int position,long id){fft=2048<<position;}
            public void onNothingSelected(AdapterView<?> parent){}
        });
        controls.addView(text("Spectral ceiling: actual song peaks.",14,MUTED));
        slider(controls,"Microphone sensitivity",36,12,p->{sensitivityDb=p;if(engine!=null)engine.sensitivityDb=p;return "+"+p+" dB";});
        controls.addView(text("Digital input sensitivity before the song ceiling. Transparency stays at normal microphone sensitivity.",12,MUTED));
        slider(controls,"Gate depth (100% = strict ceiling)",100,100,p->{depth=p/100.0;if(engine!=null)engine.depth=depth;return p+"%";});
        controls.addView(text("Below 100% blends in dry environment and relaxes the ceiling.",12,MUTED));
        slider(controls,"Output level",100,35,p->{volume=p/100.0;if(engine!=null)engine.volume=volume;return p+"%";});
        LinearLayout info=card(root);
        info.addView(text("Headphone safety",18,Color.WHITE));
        info.addView(text("Start at low volume. Spectral gating can hide alarms, traffic and other warnings. Transparency is not a safety system. Do not use while driving or operating machinery. Remove headphones when you need full awareness.",14,MUTED));
        root.addView(text("Local audio only • No internet permission • v0.1.5 prototype",12,MUTED));
        if(android.os.Build.VERSION.SDK_INT>=33)registerReceiver(unplug,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(unplug,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        audioManager.registerAudioDeviceCallback(deviceCallback,null);
        if(state!=null){
            String uri=state.getString("song");
            if(uri!=null){song=Uri.parse(uri);trackName.setText(displayName(song));play.setEnabled(true);loadDuration(song);}
        }
    }
    private String clock(long ms){
        if(ms<0)return "--:--";
        long sec=ms/1000;
        return sec>=3600?String.format(java.util.Locale.ROOT,"%d:%02d:%02d",sec/3600,sec/60%60,sec%60)
                :String.format(java.util.Locale.ROOT,"%d:%02d",sec/60,sec%60);
    }
    private void showProgress(long position,long duration){
        long shown=duration>0?Math.min(position,duration):position;
        elapsedTime.setText(clock(shown));
        totalTime.setText(clock(duration));
        songProgress.setProgress(duration>0?(int)Math.min(10000,Math.round(10000.0*shown/duration)):0);
    }
    private void loadDuration(Uri uri){
        selectedDuration=-1;showProgress(0,-1);spectrumView.setSpectrum(null);
        // Metadata only, off the UI thread. No song PCM or spectral pre-analysis.
        new Thread(()->{
            long value=-1;
            MediaMetadataRetriever reader=new MediaMetadataRetriever();
            try{reader.setDataSource(getApplicationContext(),uri);
                String duration=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if(duration!=null)value=Long.parseLong(duration);
            }catch(Exception ignored){}finally{try{reader.release();}catch(Exception ignored){}}
            final long result=value;
            runOnUiThread(()->{
                if(isDestroyed()||!uri.equals(song))return;
                selectedDuration=result;
                if(engine==null)showProgress(0,result);
            });
        },"MusicalWorld-metadata").start();
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(String s,int sp,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);t.setPadding(0,dp(5),0,dp(5));return t;}
    private GradientDrawable bg(int color,int radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;}
    private LinearLayout card(LinearLayout root){
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(dp(16),dp(12),dp(16),dp(12));layout.setBackground(bg(PANEL,16));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(16);root.addView(layout,p);return layout;
    }
    private Button button(String s){
        Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff633653));return b;
    }
    interface Change{String apply(int value);}
    private void slider(LinearLayout root,String label,int max,int initial,Change change){
        TextView value=text(label+" · "+change.apply(initial),14,Color.WHITE);root.addView(value);
        SeekBar bar=new SeekBar(this);bar.setMax(max);bar.setProgress(initial);root.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int p,boolean user){value.setText(label+" · "+change.apply(p));}
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });
    }
    private String displayName(Uri uri){
        try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst())return c.getString(0);
        }catch(Exception ignored){}
        return "Selected audio";
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK&&result==RESULT_OK&&data!=null&&data.getData()!=null){
            stop("Ready");song=data.getData();
            try{getContentResolver().takePersistableUriPermission(song,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
            trackName.setText(displayName(song));play.setEnabled(engine==null);loadDuration(song);
        }
    }
    private void startWithPermission(){
        if(song==null||engine!=null)return;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC);return;
        }
        start();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);
        if(request==MIC){if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)start();else status.setText("Microphone permission is required.");}
    }
    private void start(){
        if(song==null||engine!=null||isFinishing())return;
        AudioDeviceInfo[] devices=AudioEngine.candidates(audioManager);
        if(devices.length==0){
            StringBuilder msg=new StringBuilder("No headphones found. Connect Bluetooth headphones with Media audio enabled. Detected outputs:");
            for(AudioDeviceInfo d:audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS))msg.append("\n").append(AudioEngine.describe(d));
            status.setText(msg.toString());return;
        }
        if(devices.length==1 && !AudioEngine.isBluetooth(devices[0])){startOn(devices[0]);return;}
        String[] names=new String[devices.length];
        for(int i=0;i<devices.length;i++)names[i]=AudioEngine.describe(devices[i]);
        new AlertDialog.Builder(this).setTitle("Select your headphones")
            .setItems(names,(dialog,which)->{
                AudioDeviceInfo selected=devices[which];
                if(AudioEngine.isBluetooth(selected)){
                    new AlertDialog.Builder(this).setTitle("Confirm headphones")
                        .setMessage("Android may classify headphones as a Bluetooth speaker. Use this device only if it is your headphones, not an external speaker. Keep volume low.")
                        .setNegativeButton("Cancel",null)
                        .setPositiveButton("Use headphones",(d,w)->startOn(selected)).show();
                }else startOn(selected);
            }).setNegativeButton("Cancel",null).show();
    }
    private void startOn(AudioDeviceInfo headphone){
        if(engine!=null||song==null||isFinishing())return;
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener(change->{if(change<0)stop("Audio interrupted");}).build();
        if(audioManager.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){status.setText("Audio focus unavailable.");focus=null;return;}
        AudioEngine[] token=new AudioEngine[1];
        engine=new AudioEngine(this,song,headphone,fft,(message,finished)->runOnUiThread(()->{
            if(engine!=token[0])return;
            status.setText(message);
            if(finished){
                long duration=engine.durationMs>0?engine.durationMs:selectedDuration;
                boolean complete="Song finished".equals(message);
                showProgress(complete?(duration>0?duration:engine.positionMs):0,duration);
                ui.removeCallbacks(monitorTick);spectrumView.setSpectrum(null);
                engine=null;releaseFocus();play.setText("Start performance");play.setEnabled(song!=null);pick.setEnabled(true);resolution.setEnabled(true);
            }
        }));
        token[0]=engine;engine.depth=depth;engine.volume=volume;engine.sensitivityDb=sensitivityDb;engine.transparent=transparent;
        play.setText("Stop performance");pick.setEnabled(false);resolution.setEnabled(false);
        status.setText("Connecting microphone…");showProgress(0,selectedDuration);spectrumView.setSpectrum(null);engine.start();ui.removeCallbacks(monitorTick);ui.post(monitorTick);
    }
    private void releaseFocus(){if(focus!=null){audioManager.abandonAudioFocusRequest(focus);focus=null;}}
    private void stop(String message){
        if(engine!=null){engine.stop();play.setEnabled(false);status.setText(message+"…");}
        releaseFocus();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        // Keep the existing activity, decoder, microphone and audio thread alive.
        getWindow().getDecorView().requestApplyInsets();
    }
    @Override protected void onPause(){super.onPause();stop("Paused");}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);if(song!=null)out.putString("song",song.toString());}
    @Override protected void onDestroy(){ui.removeCallbacks(monitorTick);stop("Stopped");unregisterReceiver(unplug);audioManager.unregisterAudioDeviceCallback(deviceCallback);super.onDestroy();}
}
