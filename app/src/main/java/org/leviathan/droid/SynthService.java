package org.leviathan.droid;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.midi.*;
import android.net.wifi.WifiManager;
import android.os.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class SynthService extends Service {
    static final String START="org.leviathan.droid.START", STOP="org.leviathan.droid.STOP";
    private static final String CHANNEL="synth", MIDI_OFF="OFF";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Object state=new Object();
    private final int[][] params=new int[4][Program.COUNT]; // engine, alpha, beta, sync depth, gain
    private final int[] bends={8192,8192,8192,8192};
    private Evolution.Session evolution;
    private int[] evolutionBends;
    private String evolutionOriginalStatus;
    private final MidiRouting routing=new MidiRouting();
    private boolean remoteBank=false,recallPending=false;
    private int remoteBankIndex=0,recallSerial=0;
    private int learnPart=-1,learnTarget=-1;
    private long learnUntil=0;
    private String learnStatus="",performanceStatus="Current performance";
    private final IBinder binder=new LocalBinder();
    private MidiManager midi;
    private VenomBridge venom;
    private ByteBusLan lan;
    ByteBusLan lan(){return lan;}
    VenomBridge venom(){return venom;}
    private MidiDevice device;
    private MidiOutputPort port;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private PowerManager power;
    private PowerManager.WakeLock wake;
    private final Object wifiGuard=new Object();
    private WifiManager wifi;
    private WifiManager.WifiLock wifiLock;
    private SharedPreferences prefs;
    private boolean enabled=false,foreground=false,focused=false,focusRequested=false,destroyed=false;
    private int rate=0,epoch=0,selectedId=-1,preferredPort=0;
    private String preferredMidi="",preferredRoute="";
    private long retryAt=0,midiRetryAt=0;
    private long packetTime=0;
    private short[] userFrames;
    private float[] model;
    private static final String MODEL_FILE="spectral.ldn";
    private String modelState="Factory decoder";
    private static final String FRAME_FILE="user-frames.pcm";
    private String audioState="Stopped",midiState="No MIDI source";
    private int audioMode=0,bufferChoice=-1,effectiveMode=1,previousXruns=-1,bufferGrowths=0;
    private int pcmChoice=0,rateChoice=0;
    private static final int[] RATE_REQUEST={0,44100,48000};
    private boolean adaptiveBuffer=true,scopeVisible=true,scopeClientVisible=false;
    private long lastBufferAttempt=0;
    private String bufferNotice="";
    private long audioTraceEpoch=0;
    private final int[] pan={50,50,50,50};
    private boolean monoMonitor=false;
    private final Runnable poll=new Runnable(){
        public void run(){
            if(destroyed)return;
            // Sample before recovery closes a failed stream and resets its state.
            samplePerfetto();
            if(enabled){
                int target=routeId();
                if(rate>0&&(NativeAudio.fault()!=0||target<0||(target>0&&NativeAudio.device()!=target))){
                    closeAudio();retryAt=SystemClock.elapsedRealtime()+750;
                }
                if(rate==0&&focused&&SystemClock.elapsedRealtime()>=retryAt)openAudio();
                if(rate>0)adaptBuffer();
            }
            if(selectedId==-1&&SystemClock.elapsedRealtime()>=midiRetryAt)autoConnect();
            main.postDelayed(this,500);
        }
    };
    public final class LocalBinder extends Binder { SynthService get(){return SynthService.this;} }
    @Override public IBinder onBind(Intent i){return binder;}
    @Override public void onCreate(){
        super.onCreate();
        prefs=getSharedPreferences("instrument",MODE_PRIVATE);
        for(int p=0;p<4;p++)pan[p]=Math.max(0,Math.min(100,prefs.getInt("stereoPan"+p,50)));
        monoMonitor=prefs.getBoolean("monoMonitor",false);applyStereo();
        // Wave 1 Activity.getPreferences() used the local Activity class name.
        // Migrate existing engine/macro settings once; never overwrite Wave 2.
        SharedPreferences legacy=getSharedPreferences("MainActivity",MODE_PRIVATE);
        for(int c=0;c<4;c++){
            int[] defaults=Program.DEFAULT.clone();defaults[0]=legacy.getInt("engine"+c,c);
            defaults[1]=legacy.getInt("macro"+c+"_0",32);defaults[2]=legacy.getInt("macro"+c+"_1",45);
            for(int k=0;k<Program.COUNT;k++)params[c][k]=Program.limit(k,prefs.getInt("p"+c+"_"+k,defaults[k]));
        }
        for(int c=0;c<4;c++){
            routing.setChannel(c,Math.max(0,Math.min(16,prefs.getInt("channel"+c,c+1))));
            int[] map=new int[4];
            for(int k=0;k<4;k++)map[k]=prefs.getInt("map"+c+"_"+k,MidiRouting.DEFAULT_CC[k]);
            routing.restore(c,map);
        }
        remoteBank=prefs.getBoolean("remoteBank",false);
        save();
        android.util.AtomicFile frameFile=new android.util.AtomicFile(new java.io.File(getFilesDir(),FRAME_FILE));
        try(java.io.DataInputStream in=new java.io.DataInputStream(frameFile.openRead())){
            short[] samples=new short[FrameWav.COUNT];
            for(int j=0;j<samples.length;j++)samples[j]=in.readShort();
            if(in.read()==-1)userFrames=samples;
        }catch(IOException ignored){}
        android.util.AtomicFile mf=new android.util.AtomicFile(new java.io.File(getFilesDir(),MODEL_FILE));
        try(java.io.InputStream in=mf.openRead()){
            model=ModelFile.decode(ModelFile.read(in));modelState="Custom decoder";
        }catch(java.io.FileNotFoundException ignored){}
        catch(IOException e){modelState="Invalid stored model; factory fallback";}
        preferredMidi=prefs.getString("midi","");
        preferredPort=prefs.getInt("port",0);
        preferredRoute=prefs.getString("route","");
        audioMode=Math.max(0,Math.min(2,prefs.getInt("audioMode",0)));
        pcmChoice=Math.max(0,Math.min(1,prefs.getInt("pcmChoice",0)));
        rateChoice=Math.max(0,Math.min(2,prefs.getInt("rateChoice",0)));
        bufferChoice=Math.max(-1,Math.min(3,prefs.getInt("bufferChoice",-1)));
        adaptiveBuffer=prefs.getBoolean("adaptiveBuffer",true);
        scopeVisible=prefs.getBoolean("scopeVisible",true);NativeAudio.setScopeEnabled(false);
        power=getSystemService(PowerManager.class);
        wifi=getApplicationContext().getSystemService(WifiManager.class);
        audio=getSystemService(AudioManager.class);
        midi=getSystemService(MidiManager.class);
        ByteBusLan.Fields lanFields=ByteBusLan.Fields.restore(
            prefs.getString("lanLocal",ByteBusLan.Fields.DEFAULT.local),
            prefs.getString("lanPeer",ByteBusLan.Fields.DEFAULT.peer),
            prefs.getInt("lanTx",ByteBusLan.Fields.DEFAULT.tx),
            prefs.getInt("lanRx",ByteBusLan.Fields.DEFAULT.rx));
        lan=new ByteBusLan(NativeAudio::lanWord,NativeAudio::setLanInput,this::setLanEnabled,lanFields,this::saveLanFields);
        // Read existing counters on the network worker, never the audio callback.
        lan.setHealthMetrics(()->{
            long[] timing=NativeAudio.callbackTiming();
            return new long[]{NativeAudio.callbackCount(),NativeAudio.deadlineMisses(),
                NativeAudio.xruns(),timing!=null&&timing.length>=6?timing[5]:-1};
        });
        venom=new VenomBridge(midi,lan);
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(this::focusChanged,main).build();
        if(midi!=null)midi.registerDeviceCallback(midiDevices,main);
        if(audio!=null)audio.registerAudioDeviceCallback(audioDevices,main);
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"Synth playback",NotificationManager.IMPORTANCE_LOW));
        autoConnect();main.post(poll);
    }
    @Override public int onStartCommand(Intent i,int flags,int startId){
        if(i==null||STOP.equals(i.getAction())){end();stopSelf();return START_NOT_STICKY;}
        if(START.equals(i.getAction())){
            if(!foreground){
                Intent launch=new Intent(this,MainActivity.class);
                PendingIntent content=PendingIntent.getActivity(this,0,launch,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
                PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,SynthService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
                Notification n=new Notification.Builder(this,CHANNEL).setContentTitle("Leviathan Droid")
                    .setContentText("External MIDI synthesizer active").setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentIntent(content).setOngoing(true)
                    .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Stop",stop).build()).build();
                startForeground(42,n);foreground=true;
            }
            if(!enabled){
                enabled=true;
                wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"LeviathanDroid:playback");
                wake.setReferenceCounted(false);wake.acquire();
                requestFocus();
            }else if(!focused){requestFocus();}
            else if(rate==0)openAudio();
        }
        return START_NOT_STICKY;
    }
    private void requestFocus(){
        if(audio==null){audioState="Audio manager unavailable";end();stopSelf();return;}
        int result=audio.requestAudioFocus(focus);
        focusRequested=result==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        focused=focusRequested;
        if(focused)openAudio();else{end();audioState="Audio focus denied; tap Start";stopSelf();}
    }
    private void focusChanged(int change){
        if(!enabled)return;
        if(change==AudioManager.AUDIOFOCUS_GAIN){focused=true;openAudio();}
        else if(change==AudioManager.AUDIOFOCUS_LOSS){end();audioState="Audio focus lost; tap Start";stopSelf();}
        else{focused=false;closeAudio();audioState="Audio focus paused";}
    }
    @SuppressWarnings("deprecation")
    private static int wifiLockMode(){
        return Build.VERSION.SDK_INT>=29?WifiManager.WIFI_MODE_FULL_LOW_LATENCY:WifiManager.WIFI_MODE_FULL_HIGH_PERF;
    }
    private void setLanEnabled(boolean active){
        NativeAudio.setLanEnabled(active);
        synchronized(wifiGuard){
            if(active){
                if(wifi!=null){
                    if(wifiLock==null){
                        wifiLock=wifi.createWifiLock(wifiLockMode(),"LeviathanDroid:bytebus");
                        if(wifiLock!=null)wifiLock.setReferenceCounted(false);
                    }
                    if(wifiLock!=null&&!wifiLock.isHeld())wifiLock.acquire();
                }
            }else if(wifiLock!=null&&wifiLock.isHeld()){
                wifiLock.release();
            }
        }
    }
    private void saveLanFields(ByteBusLan.Fields f){
        prefs.edit().putString("lanLocal",f.local).putString("lanPeer",f.peer)
            .putInt("lanTx",f.tx).putInt("lanRx",f.rx).apply();
    }
    private void end(){
        enabled=false;focused=false;
        if(lan!=null)lan.stop();
        synchronized(wifiGuard){if(wifiLock!=null&&wifiLock.isHeld())wifiLock.release();wifiLock=null;}
        if(venom!=null)venom.panic();
        closeAudio();if(focusRequested&&audio!=null)audio.abandonAudioFocusRequest(focus);
        focusRequested=false;
        if(wake!=null&&wake.isHeld())wake.release();wake=null;
        if(foreground){stopForeground(STOP_FOREGROUND_REMOVE);foreground=false;}
        audioState="Stopped";
    }
    // ATrace annotations appear alongside scheduler events in Perfetto.
    // API 28 retains ordinary playback; app counters require API 29.
    private static boolean tracing(){return Build.VERSION.SDK_INT>=29&&Trace.isEnabled();}
    private void samplePerfetto(){
        if(!tracing())return;
        synchronized(state){
            Trace.setCounter("LD.stream_epoch",audioTraceEpoch);
            Trace.setCounter("LD.stream_active",rate>0?1:0);
            if(rate<=0)return;
            Trace.setCounter("LD.sample_rate_hz",rate);
            Trace.setCounter("LD.initial_audio_tid",NativeAudio.callbackTid());
            Trace.setCounter("LD.callback_count",NativeAudio.callbackCount());
            Trace.setCounter("LD.mean_load_permille",NativeAudio.meanLoad());
            Trace.setCounter("LD.peak_load_permille",NativeAudio.peakLoad());
            Trace.setCounter("LD.over_budget_count",NativeAudio.deadlineMisses());
            Trace.setCounter("LD.xruns",NativeAudio.xruns());
            Trace.setCounter("LD.queue_drops",NativeAudio.dropped());
            Trace.setCounter("LD.buffer_frames",NativeAudio.bufferFrames());
            Trace.setCounter("LD.burst_frames",NativeAudio.burstFrames());
            Trace.setCounter("LD.fault",NativeAudio.fault());
            Trace.setCounter("LD.output_device",NativeAudio.device());
            Trace.setCounter("LD.output_format",NativeAudio.format());
            Trace.setCounter("LD.performance_mode",NativeAudio.performanceMode());
            Trace.setCounter("LD.reference_active",NativeAudio.referencePlaying()?1:0);
            Trace.setCounter("LD.thermal_status",power.getCurrentThermalStatus());
            long[] timing=NativeAudio.callbackTiming();
            if(timing!=null&&timing.length==6){
                Trace.setCounter("LD.timing_samples",timing[0]);
                Trace.setCounter("LD.load_samples",timing[1]);
                Trace.setCounter("LD.callback_p95_us_upper",timing[2]);
                Trace.setCounter("LD.callback_p99_us_upper",timing[3]);
                Trace.setCounter("LD.load_p95_permille_upper",timing[4]);
                Trace.setCounter("LD.load_p99_permille_upper",timing[5]);
            }
        }
    }
    private int startTraced(int target,int mode,int bursts,int format,int requestedRate){
        boolean trace=tracing();
        if(trace)Trace.beginSection("LD.audio_start");
        try{return NativeAudio.start(target,mode,bursts,format,requestedRate);}
        finally{if(trace)Trace.endSection();}
    }
    private void closeAudio(){synchronized(state){
        boolean trace=tracing();
        if(trace)Trace.beginSection("LD.audio_stop");
        try{NativeAudio.stop();rate=0;}
        finally{if(trace)Trace.endSection();}
    }}
    private void openAudio(){
        if(!enabled||!focused||rate>0)return;
        int target=routeId();
        if(target<0){audioState="Waiting for selected audio output";retryAt=SystemClock.elapsedRealtime()+1000;return;}
        synchronized(state){
            NativeAudio.setUserFrames(userFrames);
            if(!NativeAudio.setModel(model)){NativeAudio.setModel(null);modelState="Native validation failed; factory fallback";}
            effectiveMode=AudioPolicy.mode(audioMode,bluetoothAvailable(target));
            int r=startTraced(target,effectiveMode,AudioPolicy.initialBursts(bufferChoice,effectiveMode),pcmChoice,RATE_REQUEST[rateChoice]);
            // Auto tries shared compatibility mode if low-latency open fails.
            // Never silently substitute a different explicitly selected device.
            if(r<=0&&audioMode==0&&effectiveMode==1){
                effectiveMode=2;r=startTraced(target,2,AudioPolicy.initialBursts(bufferChoice,2),pcmChoice,RATE_REQUEST[rateChoice]);
            }
            if(r<=0){rate=0;audioState="Audio open failed ("+r+") / "+(pcmChoice==1?"PCM16":"Float")+" / requested "+(rateChoice==0?"native":RATE_REQUEST[rateChoice]+" Hz")+"; retrying";retryAt=SystemClock.elapsedRealtime()+1500;return;}
            rate=r;audioTraceEpoch++;previousXruns=NativeAudio.xruns();lastBufferAttempt=0;bufferGrowths=0;bufferNotice="";
            for(int c=0;c<4;c++){
                NativeAudio.send(0xc0|c,params[c][0],0,0);
                for(int k=1;k<5;k++)NativeAudio.send(0xb0|c,cc(k),params[c][k],0);
                for(int k=5;k<Program.COUNT;k++)NativeAudio.send(0x100|c,k,params[c][k],0);
                NativeAudio.send(0xe0|c,bends[c]&127,bends[c]>>7,0);
            }
        }
        audioState="Running";
    }
    private void adaptBuffer(){
        int xruns=NativeAudio.xruns();long now=SystemClock.elapsedRealtime();
        if(now-lastBufferAttempt<1000)return;
        int actual=NativeAudio.bufferFrames();
        int target=AudioPolicy.grow(actual,NativeAudio.burstFrames(),NativeAudio.capacityFrames(),previousXruns,xruns,adaptiveBuffer);
        previousXruns=xruns;
        if(target>actual){
            lastBufferAttempt=now;
            boolean trace=tracing();
            if(trace)Trace.beginSection("LD.buffer_resize");
            int result;
            try{result=NativeAudio.resizeBuffer(target);}
            finally{if(trace)Trace.endSection();}
            if(result>actual){bufferGrowths++;bufferNotice="";}
            else bufferNotice="Buffer growth not granted";
        }
    }
    private static int cc(int k){return k==4?7:15+k;}
    private static boolean bluetooth(AudioDeviceInfo d){
        int t=d.getType();return t==AudioDeviceInfo.TYPE_BLUETOOTH_A2DP||t==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||
            t==AudioDeviceInfo.TYPE_BLE_HEADSET||t==AudioDeviceInfo.TYPE_BLE_SPEAKER||t==AudioDeviceInfo.TYPE_BLE_BROADCAST||t==AudioDeviceInfo.TYPE_HEARING_AID;
    }
    private boolean bluetoothAvailable(int target){
        if(audio==null)return false;
        for(AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS))if((target==0||target==d.getId())&&bluetooth(d))return true;
        return false;
    }
    private static String deviceType(int t){
        switch(t){
        case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:return "Bluetooth media";
        case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:return "Bluetooth headset / SCO";
        case AudioDeviceInfo.TYPE_BLE_HEADSET:case AudioDeviceInfo.TYPE_BLE_SPEAKER:case AudioDeviceInfo.TYPE_BLE_BROADCAST:return "Bluetooth LE";
        case AudioDeviceInfo.TYPE_HEARING_AID:return "Hearing aid";
        case AudioDeviceInfo.TYPE_USB_DEVICE:case AudioDeviceInfo.TYPE_USB_HEADSET:case AudioDeviceInfo.TYPE_USB_ACCESSORY:return "USB";
        case AudioDeviceInfo.TYPE_HDMI:case AudioDeviceInfo.TYPE_HDMI_ARC:case AudioDeviceInfo.TYPE_HDMI_EARC:return "HDMI";
        case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:return "Speaker";
        case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:case AudioDeviceInfo.TYPE_WIRED_HEADSET:return "Wired";
        default:return "Type "+t;
        }
    }
    private String deviceName(int id){
        if(audio!=null)for(AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS))if(d.getId()==id)return d.getProductName()+" / "+deviceType(d.getType())+" #"+id;
        return id==0?"System default / unresolved":"Device #"+id;
    }
    private static String routeKey(AudioDeviceInfo d){return d.getType()+"|"+d.getProductName()+"|"+d.getAddress();}
    private int routeId(){
        if(preferredRoute.isEmpty())return 0;
        if(audio==null)return -1;
        int id=-1;
        for(AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
            if(preferredRoute.equals(routeKey(d))){if(id!=-1)return -1;id=d.getId();}
        }
        return id;
    }
    private final AudioDeviceCallback audioDevices=new AudioDeviceCallback(){
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d){routeChanged();}
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d){routeChanged();}
    };
    private void routeChanged(){
        int target=routeId();
        if(rate>0&&(target<0||(target>0&&NativeAudio.device()!=target)||
            (audioMode==0&&AudioPolicy.mode(audioMode,bluetoothAvailable(target))==2&&effectiveMode==1)))closeAudio();
        if(enabled&&focused&&rate==0){retryAt=0;openAudio();}
    }
    public void chooseAudio(Activity host){
        List<String> keys=new ArrayList<>(),names=new ArrayList<>();
        keys.add("");names.add("Android default");
        if(audio!=null)for(AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
            if(d.getType()==AudioDeviceInfo.TYPE_TELEPHONY)continue;
            keys.add(routeKey(d));names.add(d.getProductName()+" / "+deviceType(d.getType())+" #"+d.getId());
        }
        new AlertDialog.Builder(host).setTitle("Audio output").setItems(names.toArray(new String[0]),(dlg,i)->{
            preferredRoute=keys.get(i);prefs.edit().putString("route",preferredRoute).apply();
            closeAudio();retryAt=0;openAudio();
        }).show();
    }
    public boolean scopeVisible(){return scopeVisible;}
    public void setScopeClientVisible(boolean visible){
        scopeClientVisible=visible;NativeAudio.setScopeEnabled(scopeVisible&&scopeClientVisible);
    }
    public void chooseUsbDiagnostics(Activity host){
        if(rate<=0){new AlertDialog.Builder(host).setMessage("Start instrument and select the Mbox output first.").setPositiveButton("Close",null).show();return;}
        String[] items={"Play 440 Hz reference — both channels","Play 440 Hz reference — left only",
            "Play 440 Hz reference — right only","Stop reference","Mbox test baseline: PCM16 / 48 kHz / Compatible / 8 bursts",
            "Audio performance settings"};
        new AlertDialog.Builder(host).setTitle("USB diagnostics / "+deviceName(NativeAudio.device()))
            .setItems(items,(d,i)->{
                if(i<3){
                    final int requested=i+1;
                    new AlertDialog.Builder(host).setMessage("Three-second reference at −24 dBFS. Turn monitor/headphone volume down first. The synth is temporarily bypassed and held notes cleared.")
                        .setPositiveButton("Play",(dd,w)->{synchronized(state){cancelRecallLocked();NativeAudio.flush();NativeAudio.reference(requested);}})
                        .setNegativeButton("Cancel",null).show();
                }else if(i==3)NativeAudio.reference(0);
                else if(i==4){
                    new AlertDialog.Builder(host).setMessage("Use this candidate configuration on the currently selected output? It restarts audio and erases volatile capture. MIDI transport is retained.")
                        .setPositiveButton("Apply",(dd,w)->{
                            synchronized(state){
                                audioMode=2;pcmChoice=1;rateChoice=2;bufferChoice=2;
                                prefs.edit().putInt("audioMode",audioMode).putInt("pcmChoice",pcmChoice).putInt("rateChoice",rateChoice).putInt("bufferChoice",bufferChoice).apply();
                                closeAudio();retryAt=0;openAudio();
                            }
                        }).setNegativeButton("Cancel",null).show();
                }else chooseAudioSettings(host);
            }).setNegativeButton("Close",null).show();
    }
    private void applyStereo(){NativeAudio.setStereo(pan[0],pan[1],pan[2],pan[3],monoMonitor);}
    private static String panLabel(int value){return value==50?"Center":value<50?"L "+(100-2*value)+"%":"R "+(2*value-100)+"%";}
    private String stereoStatus(){
        if(monoMonitor)return "Mono monitor (centered)";
        return "Stereo: "+panLabel(pan[0])+" / "+panLabel(pan[1])+" / "+panLabel(pan[2])+" / "+panLabel(pan[3]);
    }
    public void chooseStereo(Activity host){
        LinearLayoutCompat box=new LinearLayoutCompat(host);
        android.widget.TextView explanation=new android.widget.TextView(host);
        explanation.setText("All four parts are centered by default. Pan is a persistent device mixer setting, not part of a saved performance. Mono monitor temporarily centers every part; the channel-specific reference tone always bypasses the mixer. Apply while notes are released to avoid abrupt level changes.");
        box.addView(explanation);
        android.widget.SeekBar[] sliders=new android.widget.SeekBar[4];
        android.widget.TextView[] labels=new android.widget.TextView[4];
        for(int p=0;p<4;p++){
            final int part=p;
            android.widget.TextView label=new android.widget.TextView(host);labels[p]=label;
            label.setText("Part "+(p+1)+": "+panLabel(pan[p]));box.addView(label);
            android.widget.SeekBar bar=new android.widget.SeekBar(host);sliders[p]=bar;
            bar.setMax(100);bar.setProgress(pan[p]);box.addView(bar);
            bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(android.widget.SeekBar b,int v,boolean user){labels[part].setText("Part "+(part+1)+": "+panLabel(v));}
                public void onStartTrackingTouch(android.widget.SeekBar b){}
                public void onStopTrackingTouch(android.widget.SeekBar b){}
            });
        }
        android.widget.CheckBox mono=new android.widget.CheckBox(host);mono.setText("Mono monitor (center all parts)");mono.setChecked(monoMonitor);box.addView(mono);
        android.widget.Button reset=new android.widget.Button(host);reset.setText("Center all / stereo");box.addView(reset);
        reset.setOnClickListener(v->{for(android.widget.SeekBar bar:sliders)bar.setProgress(50);mono.setChecked(false);});
        android.widget.ScrollView scroll=new android.widget.ScrollView(host);scroll.addView(box);
        new AlertDialog.Builder(host).setTitle("Stereo mixer").setView(scroll)
            .setPositiveButton("Apply",(dialog,w)->{
                synchronized(state){
                    SharedPreferences.Editor editor=prefs.edit();
                    for(int p=0;p<4;p++){pan[p]=sliders[p].getProgress();editor.putInt("stereoPan"+p,pan[p]);}
                    monoMonitor=mono.isChecked();editor.putBoolean("monoMonitor",monoMonitor).apply();applyStereo();
                }
            }).setNegativeButton("Cancel",null).show();
    }
    public void chooseAudioSettings(Activity host){
        LinearLayoutCompat box=new LinearLayoutCompat(host);
        android.widget.TextView explanation=new android.widget.TextView(host);
        explanation.setText("Compatible mode uses shared AAudio without requesting low latency. Auto selects it when a Bluetooth output is available on the chosen route. Actual routing is Android-dependent. Mode/buffer changes reopen audio, clearing notes and volatile captures but preserving MIDI transport.");
        box.addView(explanation);
        android.widget.Spinner mode=new android.widget.Spinner(host);
        mode.setAdapter(new android.widget.ArrayAdapter<>(host,android.R.layout.simple_spinner_dropdown_item,AudioPolicy.MODES));mode.setSelection(audioMode);box.addView(mode);
        android.widget.Spinner buf=new android.widget.Spinner(host);
        buf.setAdapter(new android.widget.ArrayAdapter<>(host,android.R.layout.simple_spinner_dropdown_item,new String[]{"Recommended buffer","2 bursts","4 bursts","8 bursts","12 bursts"}));
        buf.setSelection(bufferChoice+1);box.addView(buf);
        android.widget.Spinner pcm=new android.widget.Spinner(host);
        pcm.setAdapter(new android.widget.ArrayAdapter<>(host,android.R.layout.simple_spinner_dropdown_item,new String[]{"Float PCM (legacy)","Signed PCM16"}));pcm.setSelection(pcmChoice);box.addView(pcm);
        android.widget.Spinner sampleRate=new android.widget.Spinner(host);
        sampleRate.setAdapter(new android.widget.ArrayAdapter<>(host,android.R.layout.simple_spinner_dropdown_item,new String[]{"Device native rate","44.1 kHz requested","48 kHz requested"}));sampleRate.setSelection(rateChoice);box.addView(sampleRate);
        android.widget.CheckBox adapt=new android.widget.CheckBox(host);adapt.setText("Grow buffer on underruns (up to 16 bursts / device capacity)");adapt.setChecked(adaptiveBuffer);box.addView(adapt);
        android.widget.CheckBox scope=new android.widget.CheckBox(host);scope.setText("Show live waveforms");scope.setChecked(scopeVisible);box.addView(scope);
        new AlertDialog.Builder(host).setTitle("Audio performance").setView(box)
            .setPositiveButton("Apply",(d,w)->{
                int m=mode.getSelectedItemPosition(),b=buf.getSelectedItemPosition()-1;
                int p=pcm.getSelectedItemPosition(),r=sampleRate.getSelectedItemPosition();
                boolean reopen=m!=audioMode||b!=bufferChoice||p!=pcmChoice||r!=rateChoice;
                pcmChoice=p;rateChoice=r;
                audioMode=m;bufferChoice=b;adaptiveBuffer=adapt.isChecked();scopeVisible=scope.isChecked();
                prefs.edit().putInt("audioMode",audioMode).putInt("bufferChoice",bufferChoice).putInt("pcmChoice",pcmChoice).putInt("rateChoice",rateChoice).putBoolean("adaptiveBuffer",adaptiveBuffer).putBoolean("scopeVisible",scopeVisible).apply();
                NativeAudio.setScopeEnabled(scopeVisible&&scopeClientVisible);
                if(reopen){closeAudio();retryAt=0;openAudio();}
                else if(rate>0)previousXruns=NativeAudio.xruns();
            }).setNegativeButton("Cancel",null).show();
    }
    private static final class LinearLayoutCompat extends android.widget.LinearLayout{
        LinearLayoutCompat(Activity a){super(a);setOrientation(VERTICAL);int p=(int)(16*a.getResources().getDisplayMetrics().density);setPadding(p,p,p,p);}
    }
    public String profileSummary(){
        if(rate==0)return "Audio stopped";
        int[] active=NativeAudio.engineVoices();
        StringBuilder b=new StringBuilder("Active voices (includes releases):");
        if(active!=null)for(int i=0;i<active.length;i++)b.append("\n").append(Program.ENGINES[i]).append(": ").append(active[i]);
        long[] timing=NativeAudio.callbackTiming();
        if(timing!=null&&timing.length==6){
            b.append("\n\nCallback p95 / p99 (bin upper bounds): ")
                .append(timingText(timing[2],64000," us")).append(" / ").append(timingText(timing[3],64000," us"))
                .append("\nBudget p95 / p99: ").append(timingText(timing[4],4000," permille"))
                .append(" / ").append(timingText(timing[5],4000," permille"))
                .append("\nTiming samples: ").append(timing[0]);
        }
        return b.append("\n\nMean callback: ").append(NativeAudio.meanLoad()/10.0).append("%; peak: ").append(NativeAudio.peakLoad()/10.0)
            .append("%\nCallbacks: ").append(NativeAudio.callbackCount()).append("; over budget: ").append(NativeAudio.deadlineMisses())
            .append("\nVoice counts are not CPU attribution. See engine benchmark for isolated host timings.").toString();
    }
    private static String timingText(long value,long ceiling,String unit){
        return value==-1?"unavailable":value==-2?"> "+ceiling+unit:"<= "+value+unit;
    }
    private String midiKey(MidiDeviceInfo d){
        Bundle b=d.getProperties();
        return d.getType()+"|"+b.getString(MidiDeviceInfo.PROPERTY_MANUFACTURER,"")+"|"+
            b.getString(MidiDeviceInfo.PROPERTY_PRODUCT,"")+"|"+b.getString(MidiDeviceInfo.PROPERTY_NAME,"");
    }
    private final MidiManager.DeviceCallback midiDevices=new MidiManager.DeviceCallback(){
        @Override public void onDeviceAdded(MidiDeviceInfo d){if(selectedId==-1)autoConnect();}
        @Override public void onDeviceRemoved(MidiDeviceInfo d){if(d.getId()==selectedId){disconnect();midiState="MIDI disconnected";autoConnect();}}
    };
    private void autoConnect(){
        if(destroyed)return;
        if(MIDI_OFF.equals(preferredMidi)){midiState="MIDI off (manual)";return;}
        if(midi==null||selectedId!=-1)return;
        MidiDeviceInfo match=null;
        for(MidiDeviceInfo d:midi.getDevices()){
            if(preferredMidi.isEmpty()){
                if(d.getType()==MidiDeviceInfo.TYPE_USB&&d.getOutputPortCount()>0){connect(d,0);return;}
            }else if(preferredMidi.equals(midiKey(d))&&preferredPort<d.getOutputPortCount()){
                if(match!=null){midiState="Multiple matching MIDI devices; select manually";return;}
                match=d;
            }
        }
        if(match!=null)connect(match,preferredPort);
        else midiState=preferredMidi.isEmpty()?"No USB MIDI":"Waiting for selected MIDI source";
    }
    public void chooseMidi(Activity host){
        if(midi==null)return;
        ArrayList<MidiDeviceInfo> ds=new ArrayList<>();ArrayList<Integer> ps=new ArrayList<>();ArrayList<String> names=new ArrayList<>();
        names.add("Automatic USB");
        names.add("Off (manual disconnect)");
        for(MidiDeviceInfo d:midi.getDevices())for(MidiDeviceInfo.PortInfo p:d.getPorts())if(p.getType()==MidiDeviceInfo.PortInfo.TYPE_OUTPUT){
            ds.add(d);ps.add(p.getPortNumber());names.add(d.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME,"MIDI")+" / "+p.getPortNumber());
        }
        new AlertDialog.Builder(host).setTitle("MIDI source").setItems(names.toArray(new String[0]),(dlg,i)->{
            if(i==0){preferredMidi="";preferredPort=0;disconnect();autoConnect();}
            else if(i==1){preferredMidi=MIDI_OFF;preferredPort=0;disconnect();midiState="MIDI off (manual)";}
            else{preferredMidi=midiKey(ds.get(i-2));preferredPort=ps.get(i-2);connect(ds.get(i-2),preferredPort);}
            prefs.edit().putString("midi",preferredMidi).putInt("port",preferredPort).apply();
        }).show();
    }
    private void connect(MidiDeviceInfo info,int number){
        disconnect();final int token=epoch;selectedId=info.getId();midiState="Opening MIDI";
        midi.openDevice(info,d->{
            if(destroyed||token!=epoch){if(d!=null)try{d.close();}catch(IOException ignored){}return;}
            if(d==null){selectedId=-1;midiRetryAt=SystemClock.elapsedRealtime()+1500;midiState="MIDI open failed";return;}
            device=d;port=d.openOutputPort(number);
            if(port==null){disconnect();midiRetryAt=SystemClock.elapsedRealtime()+1500;midiState="MIDI port unavailable";return;}
            MidiParser parser=new MidiParser((s,a,b)->externalLocked(s,a,b,packetTime));
            port.connect(new MidiReceiver(){
                @Override public void onSend(byte[] data,int offset,int count,long stamp){
                    synchronized(state){
                        if(token!=epoch)return;
                        packetTime=stamp>0?stamp:System.nanoTime();
                        parser.accept(data,offset,count);
                    }
                }
            });
            midiState="MIDI: "+info.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME,"USB")+" / "+number;
        },main);
    }
    private void disconnect(){
        synchronized(state){epoch++;cancelRecallLocked();learnPart=-1;learnStatus="";NativeAudio.flush();}
        selectedId=-1;
        try{if(port!=null)port.close();}catch(IOException ignored){}
        try{if(device!=null)device.close();}catch(IOException ignored){}
        port=null;device=null;
    }
    private void cancelRecallLocked(){recallSerial++;recallPending=false;}
    private void externalLocked(int s,int a,int b,long time){
        if(s>=240){dispatchLocked(s,a,b,time);return;}
        int ext=(s&15)+1,op=s&240;
        if(remoteBank&&ext==16){
            if(op==176&&a==0&&b<PerformanceFile.BANKS)remoteBankIndex=b;
            if(op==192&&a<PerformanceFile.SLOTS){
                final int bank=remoteBankIndex,slot=a;
                // Preference metadata is already in memory. No file IO or native
                // close/open on MIDI receiver thread. Empty slot is a no-op.
                if(!prefs.contains(PerformanceFile.key(bank,slot)))return;
                final int token=++recallSerial;recallPending=true;
                main.post(()->{
                    synchronized(state){
                        if(token!=recallSerial||destroyed||!remoteBank)return;
                        try{loadSlot(bank,slot);}catch(IOException e){performanceStatus="Recall failed: "+e.getMessage();}
                        finally{recallPending=false;}
                    }
                });
            }
            return;
        }
        if(recallPending)return;
        int mask=routing.mask(ext,remoteBank);
        if(learnPart>=0&&SystemClock.elapsedRealtime()>learnUntil){learnPart=-1;learnStatus="Learn timed out";}
        if(op==176&&learnPart>=0&&(mask&(1<<learnPart))!=0&&MidiRouting.learnable(a)){
            if(routing.setCC(learnPart,learnTarget,a)){
                learnStatus="Part "+(learnPart+1)+" learned CC"+a;
                learnPart=-1;
                persistRoutingLocked();
                // This message is consumed and later ones move the learned control, so
                // lift the pedal now or notes it holds would never end.
                if(a==MidiRouting.SUSTAIN)for(int part=0;part<4;part++)
                    if((mask&(1<<part))!=0)dispatchLocked(176|part,a,0,time);
                // Learning itself must not jump any destination or affect layered parts.
                return;
            }
            learnStatus="CC"+a+" already assigned; try another";
            return;
        }
        for(int part=0;part<4;part++)if((mask&(1<<part))!=0){
            if(op==176){int dest=routing.translate(part,a);if(dest>=0)dispatchLocked(op|part,dest,b,time);}
            else if(op==128||op==144||op==192||op==224)dispatchLocked(op|part,a,b,time);
        }
    }
    private void persistRoutingLocked(){
        SharedPreferences.Editor ed=prefs.edit().putBoolean("remoteBank",remoteBank);
        for(int p=0;p<4;p++){
            ed.putInt("channel"+p,routing.channel(p));
            for(int k=0;k<4;k++)ed.putInt("map"+p+"_"+k,routing.cc(p,k));
        }
        ed.apply();
    }
    public int channel(int part){synchronized(state){return routing.channel(part);}}
    public int mappedCC(int part,int target){synchronized(state){return routing.cc(part,target);}}
    public boolean remoteBank(){synchronized(state){return remoteBank;}}
    public void setChannel(int part,int ch){
        synchronized(state){
            if(routing.channel(part)==ch)return;
            routing.setChannel(part,ch);cancelRecallLocked();learnPart=-1;learnStatus="";
            // Prevent held notes under an old input route becoming stuck.
            NativeAudio.flush();persistRoutingLocked();
        }
    }
    public void setRemoteBank(boolean enabled){
        synchronized(state){remoteBank=enabled;remoteBankIndex=0;cancelRecallLocked();learnPart=-1;learnStatus="";NativeAudio.flush();persistRoutingLocked();}
    }
    public void armLearn(int part,int target){
        synchronized(state){
            if(routing.channel(part)==0||(remoteBank&&routing.channel(part)==16)){learnStatus="Choose an active input channel first";learnPart=-1;return;}
            learnPart=part;learnTarget=target;learnUntil=SystemClock.elapsedRealtime()+15000;
            learnStatus="Learn: part "+(part+1)+" — send CC on channel "+routing.channel(part);
        }
    }
    public void cancelLearn(){synchronized(state){learnPart=-1;learnStatus="";}}
    public void resetMapping(int part){synchronized(state){routing.reset(part);learnPart=-1;learnStatus="Default mapping restored";persistRoutingLocked();}}
    public String routingStatus(){
        synchronized(state){
            if(learnPart>=0&&SystemClock.elapsedRealtime()>learnUntil){learnPart=-1;learnStatus="Learn timed out";}
            return performanceStatus+(remoteBank?" | Remote bank "+(remoteBankIndex+1):"")+(learnStatus.isEmpty()?"":"\n"+learnStatus);
        }
    }
    private void dispatchLocked(int s,int a,int b,long time){
        int ch=s&15,op=s&240;
        if(s<240&&ch<4){
            if(op==192)params[ch][0]=a%Program.ENGINES.length;
            if(op==176){
                for(int k=1;k<5;k++)if(a==cc(k))params[ch][k]=b;
                if(a==121){params[ch][1]=32;params[ch][2]=44;params[ch][3]=0;params[ch][4]=89;bends[ch]=8192;}
            }
            if(op==224)bends[ch]=a+128*b;
        }
        if(s==0xff){cancelRecallLocked();NativeAudio.flush();NativeAudio.send(s,a,b,time);return;}
        if(s<240||s==0xf2||s==0xf8||s==0xfa||s==0xfb||s==0xfc)NativeAudio.send(s,a,b,time);
    }
    public void send(int s,int a,int b){synchronized(state){dispatchLocked(s,a,b,0);}}
    public void clearMemory(int part){synchronized(state){if(part>=0&&part<4)NativeAudio.send(0x110|part,0,0,0);}}
    public float[] scope(){return NativeAudio.scope();}
    public String memoryStatus(){
        if(rate<=0)return "Memory: audio stopped";
        StringBuilder b=new StringBuilder("Memory (seconds):");
        for(int c=0;c<4;c++)b.append(String.format(java.util.Locale.US," %d=%.2f",c+1,NativeAudio.memoryFrames(c)/(double)rate));
        return b.toString();
    }
    public void panic(){synchronized(state){cancelRecallLocked();NativeAudio.flush();}if(venom!=null)venom.panic();}
    public int[] part(int ch){synchronized(state){return params[ch].clone();}}
    public void edit(int ch,int k,int value){
        synchronized(state){
            if(k<0||k>=Program.COUNT)return;
            value=Program.limit(k,value);
            if(k==0)dispatchLocked(192|ch,value,0,0);
            else if(k<5)dispatchLocked(176|ch,cc(k),value,0);
            else {params[ch][k]=value;NativeAudio.send(0x100|ch,k,value,0);}
        }
    }
    public boolean evolving(){synchronized(state){return evolution!=null;}}
    public String evolutionStatus(){
        synchronized(state){
            if(evolution==null)return "Evolution inactive";
            return "Evolution G"+evolution.generation()+" · seed "+evolution.seed+" · "+evolution.label();
        }
    }
    public void beginEvolution(long seed,int profile,int mask){
        synchronized(state){
            if(evolution!=null)return;
            // Persist the pre-session baseline before allowing any preview.
            save();evolution=new Evolution.Session(params,seed,profile,mask);
            evolutionBends=bends.clone();evolutionOriginalStatus=performanceStatus;
        }
    }
    public String[] evolutionChildren(){
        synchronized(state){
            if(evolution==null)return new String[0];
            String[] labels=new String[Evolution.CHILDREN];
            int[][] parent=evolution.parent();
            for(int i=0;i<labels.length;i++){
                int[][] child=evolution.candidate(i);
                labels[i]="Child "+(i+1)+" — "+Evolution.differences(parent,child)+" changed controls";
            }
            return labels;
        }
    }
    // All previews use the existing reliable stream-reopen boundary. This
    // preserves external transport via the native journal, but not audio memory.
    private void auditionEvolutionLocked(int[][] next,int[] bend){
        cancelRecallLocked();learnPart=-1;learnStatus="";
        closeAudio();
        for(int c=0;c<4;c++){System.arraycopy(next[c],0,params[c],0,Program.COUNT);bends[c]=bend[c];}
        retryAt=0;openAudio();
    }
    public void previewEvolution(int child,int morph){
        synchronized(state){
            if(evolution==null)return;
            if(child<0)evolution.parentPreview();
            else if(morph==100)evolution.preview(child);
            else evolution.morphPreview(child,morph);
            auditionEvolutionLocked(evolution.audition(),evolutionBends);
        }
    }
    public void breedEvolution(int a,int b){
        synchronized(state){
            if(evolution==null)return;
            evolution.breedPreview(a,b);auditionEvolutionLocked(evolution.audition(),evolutionBends);
        }
    }
    public void nextEvolution(boolean promote){
        synchronized(state){
            if(evolution==null)return;
            if(promote)evolution.promote();else evolution.reroll();
            auditionEvolutionLocked(evolution.parent(),evolutionBends);
        }
    }
    public void finishEvolution(boolean accept){
        synchronized(state){
            if(evolution==null)return;
            int[][] next=accept?evolution.audition():evolution.original();
            int[] bend=evolutionBends;
            String label=accept?"Accepted G"+evolution.generation()+" / "+evolution.label():evolutionOriginalStatus;
            evolution=null;evolutionBends=null;evolutionOriginalStatus=null;
            auditionEvolutionLocked(next,bend);performanceStatus=label;save();
        }
    }
    // A confirmed external/UI recall supersedes the temporary audition.
    private void abandonEvolutionLocked(){
        if(evolution==null)return;
        int[][] original=evolution.original();
        for(int c=0;c<4;c++){System.arraycopy(original[c],0,params[c],0,Program.COUNT);bends[c]=evolutionBends[c];}
        evolution=null;evolutionBends=null;performanceStatus=evolutionOriginalStatus;evolutionOriginalStatus=null;
    }
    public void loadCoupledPreset(int preset){
        if(preset<0||preset>=CoupledPresets.NAMES.length)return;
        // Deliberate stop/reopen: a complete performance must never mix with
        // queued old notes or partially applied feedback settings.
        synchronized(state){
            abandonEvolutionLocked();closeAudio();
            int[][] next=CoupledPresets.build(preset,params);
            for(int c=0;c<4;c++){
                System.arraycopy(next[c],0,params[c],0,Program.COUNT);
                if(preset!=3)bends[c]=8192;
            }
            save();
            retryAt=0;openAudio();
        }
    }
    public byte[] exportPerformance()throws IOException{
        synchronized(state){if(evolution!=null)throw new IOException("Accept or cancel the evolution audition first");return venom.encode(params);}
    }
    public boolean occupied(int bank,int slot){return prefs.contains(PerformanceFile.key(bank,slot));}
    public void storeSlot(int bank,int slot)throws IOException{
        synchronized(state){
            if(evolution!=null)throw new IOException("Accept or cancel the evolution audition first");
            String key=PerformanceFile.key(bank,slot);
            String data=android.util.Base64.encodeToString(venom.encode(params),android.util.Base64.NO_WRAP);
            if(!prefs.edit().putString(key,data).commit())throw new IOException("Could not persist slot");
            performanceStatus="Stored bank "+(bank+1)+" / "+(slot+1);
        }
    }
    public void loadSlot(int bank,int slot)throws IOException{
        synchronized(state){
            String data=prefs.getString(PerformanceFile.key(bank,slot),null);
            if(data==null)throw new IOException("Empty performance slot");
            byte[] raw;
            try{raw=android.util.Base64.decode(data,android.util.Base64.DEFAULT);}
            catch(IllegalArgumentException e){throw new IOException("Corrupt slot",e);}
            PerformanceFile.Hybrid next=PerformanceFile.decodeHybrid(raw);applyPerformance(next.parts);venom.recall(next);
            performanceStatus="Bank "+(bank+1)+" / "+(slot+1);
        }
    }
    public void importPerformance(byte[] raw)throws IOException{
        PerformanceFile.Hybrid next=PerformanceFile.decodeHybrid(raw);
        synchronized(state){applyPerformance(next.parts);venom.recall(next);performanceStatus="Imported performance";}
    }
    private void applyPerformance(int[][] next){
        // Called only on main. Stop/reopen avoids partial patch application and
        // leaves no outstanding note or timestamped event from the previous patch.
        abandonEvolutionLocked();cancelRecallLocked();learnPart=-1;learnStatus="";
        closeAudio();
        for(int c=0;c<4;c++){System.arraycopy(next[c],0,params[c],0,Program.COUNT);bends[c]=8192;}
        save();retryAt=0;openAudio();
    }
    public void save(){
        SharedPreferences.Editor ed=prefs.edit();
        synchronized(state){
            // Lifecycle saves must never commit a temporary audition.
            int[][] saved=evolution==null?params:evolution.original();
            for(int c=0;c<4;c++)for(int k=0;k<Program.COUNT;k++)ed.putInt("p"+c+"_"+k,saved[c][k]);
        }
        ed.putInt("schema",Program.SCHEMA).apply();
    }
    public void importFrames(short[] samples)throws IOException{
        if(samples.length!=FrameWav.COUNT)throw new IOException("Invalid frame count");
        android.util.AtomicFile file=new android.util.AtomicFile(new java.io.File(getFilesDir(),FRAME_FILE));
        java.io.FileOutputStream raw=file.startWrite();
        try{
            java.io.DataOutputStream out=new java.io.DataOutputStream(raw);
            for(short x:samples)out.writeShort(x);
            out.flush();file.finishWrite(raw);
        }catch(IOException e){file.failWrite(raw);throw e;}
        closeAudio();userFrames=samples.clone();retryAt=0;openAudio();
    }
    public void importModel(byte[] raw)throws IOException{
        float[] candidate=ModelFile.decode(raw);
        android.util.AtomicFile file=new android.util.AtomicFile(new java.io.File(getFilesDir(),MODEL_FILE));
        java.io.FileOutputStream stream=file.startWrite();
        try{stream.write(raw);file.finishWrite(stream);}
        catch(IOException e){file.failWrite(stream);throw e;}
        closeAudio();model=candidate;modelState="Custom decoder";retryAt=0;openAudio();
    }
    public void factoryModel(){
        new android.util.AtomicFile(new java.io.File(getFilesDir(),MODEL_FILE)).delete();
        closeAudio();model=null;modelState="Factory decoder";retryAt=0;openAudio();
    }
    public String modelStatus(){return modelState;}
    public boolean hasUserFrames(){return userFrames!=null;}
    public String status(){
        if(rate==0)return audioState+" | "+modelState;
        int b=NativeAudio.bpm(),buf=NativeAudio.bufferMicros();
        String t=android.os.Build.VERSION.SDK_INT>=29?(" | thermal "+power.getCurrentThermalStatus()):"";
        return rate+" Hz | "+(NativeAudio.format()==1?"PCM16":"Float")+" | "+deviceName(NativeAudio.device())+" | xruns "+NativeAudio.xruns()+" | queue drops "+NativeAudio.dropped()+
            "\n"+(effectiveMode==2?"Compatible":"Low latency")+" requested / "+(NativeAudio.performanceMode()==12?"low latency":NativeAudio.performanceMode()==11?"power saving":"none")+" actual | "+NativeAudio.bufferFrames()+"/"+NativeAudio.capacityFrames()+" frames · burst "+NativeAudio.burstFrames()+" · growths "+bufferGrowths+(bufferNotice.isEmpty()?"":" · "+bufferNotice)+
            "\n"+stereoStatus()+"\nCallback mean "+(NativeAudio.meanLoad()/10.0)+"% / peak "+(NativeAudio.peakLoad()/10.0)+"% | misses "+NativeAudio.deadlineMisses()+" | "+modelState+(NativeAudio.referencePlaying()?" | REFERENCE":"")+
            "\n"+(b>0?String.format(java.util.Locale.US,"Clock %.1f BPM",b/1000.0):"Clock unlocked")+
            (NativeAudio.running()?" / running":" / stopped")+" | "+(buf>=0?String.format(java.util.Locale.US,"output queue %.1f ms",buf/1000.0):"output queue unavailable")+t;
    }
    public String midiStatus(){
        String result=midiState+(lan!=null&&lan.running()?"\nByteBus LAN: "+lan.status():"");
        VenomBridge.Snapshot v=venom==null?null:venom.snapshot();
        if(v!=null&&v.armed&&selectedId!=-1){
            int ch=v.channel+1;
            synchronized(state){
                if(routing.mask(ch,remoteBank)!=0)result+="\nVenom Ch "+ch+" also routed to Droid; isolate if MIDI is looped.";
                else if(remoteBank&&ch==16)result+="\nVenom Ch 16 overlaps remote bank control if MIDI is looped.";
            }
        }
        return result;
    }
    @Override public void onDestroy(){
        destroyed=true;main.removeCallbacksAndMessages(null);end();save();
        if(midi!=null)midi.unregisterDeviceCallback(midiDevices);
        if(audio!=null)audio.unregisterAudioDeviceCallback(audioDevices);
        disconnect();if(venom!=null)venom.shutdown();NativeAudio.resetTransport();super.onDestroy();
    }
}
