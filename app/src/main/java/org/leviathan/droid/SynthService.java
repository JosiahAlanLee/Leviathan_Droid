package org.leviathan.droid;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.midi.*;
import android.os.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class SynthService extends Service {
    static final String START="org.leviathan.droid.START", STOP="org.leviathan.droid.STOP";
    private static final String CHANNEL="synth";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Object state=new Object();
    private final int[][] params=new int[4][Program.COUNT]; // engine, alpha, beta, sync depth, gain
    private final int[] bends={8192,8192,8192,8192};
    private final IBinder binder=new LocalBinder();
    private MidiManager midi;
    private MidiDevice device;
    private MidiOutputPort port;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private PowerManager power;
    private PowerManager.WakeLock wake;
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
    private final Runnable poll=new Runnable(){
        public void run(){
            if(destroyed)return;
            if(enabled){
                int target=routeId();
                if(rate>0&&(NativeAudio.fault()!=0||target<0||(target>0&&NativeAudio.device()!=target))){
                    closeAudio();retryAt=SystemClock.elapsedRealtime()+750;
                }
                if(rate==0&&focused&&SystemClock.elapsedRealtime()>=retryAt)openAudio();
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
        // Wave 1 Activity.getPreferences() used the local Activity class name.
        // Migrate existing engine/macro settings once; never overwrite Wave 2.
        SharedPreferences legacy=getSharedPreferences("MainActivity",MODE_PRIVATE);
        for(int c=0;c<4;c++){
            int[] defaults=Program.DEFAULT.clone();defaults[0]=legacy.getInt("engine"+c,c);
            defaults[1]=legacy.getInt("macro"+c+"_0",32);defaults[2]=legacy.getInt("macro"+c+"_1",45);
            for(int k=0;k<Program.COUNT;k++)params[c][k]=Program.limit(k,prefs.getInt("p"+c+"_"+k,defaults[k]));
        }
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
        power=getSystemService(PowerManager.class);
        audio=getSystemService(AudioManager.class);
        midi=getSystemService(MidiManager.class);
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
    private void end(){
        enabled=false;focused=false;
        closeAudio();if(focusRequested&&audio!=null)audio.abandonAudioFocusRequest(focus);
        focusRequested=false;
        if(wake!=null&&wake.isHeld())wake.release();wake=null;
        if(foreground){stopForeground(STOP_FOREGROUND_REMOVE);foreground=false;}
        audioState="Stopped";
    }
    private void closeAudio(){synchronized(state){NativeAudio.stop();rate=0;}}
    private void openAudio(){
        if(!enabled||!focused||rate>0)return;
        int target=routeId();
        if(target<0){audioState="Waiting for selected audio output";retryAt=SystemClock.elapsedRealtime()+1000;return;}
        synchronized(state){
            NativeAudio.setUserFrames(userFrames);
            if(!NativeAudio.setModel(model)){NativeAudio.setModel(null);modelState="Native validation failed; factory fallback";}
            int r=NativeAudio.start(target);
            if(r<=0){rate=0;audioState="Audio open failed ("+r+"); retrying";retryAt=SystemClock.elapsedRealtime()+1500;return;}
            rate=r;
            for(int c=0;c<4;c++){
                NativeAudio.send(0xc0|c,params[c][0],0,0);
                for(int k=1;k<5;k++)NativeAudio.send(0xb0|c,cc(k),params[c][k],0);
                for(int k=5;k<Program.COUNT;k++)NativeAudio.send(0x100|c,k,params[c][k],0);
                NativeAudio.send(0xe0|c,bends[c]&127,bends[c]>>7,0);
            }
        }
        audioState="Running";
    }
    private static int cc(int k){return k==4?7:15+k;}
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
        if(rate>0&&(target<0||(target>0&&NativeAudio.device()!=target)))closeAudio();
        if(enabled&&focused&&rate==0){retryAt=0;openAudio();}
    }
    public void chooseAudio(Activity host){
        List<String> keys=new ArrayList<>(),names=new ArrayList<>();
        keys.add("");names.add("Android default");
        if(audio!=null)for(AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)){
            if(d.getType()==AudioDeviceInfo.TYPE_TELEPHONY)continue;
            keys.add(routeKey(d));names.add(d.getProductName()+" / type "+d.getType()+" / "+d.getId());
        }
        new AlertDialog.Builder(host).setTitle("Audio output").setItems(names.toArray(new String[0]),(dlg,i)->{
            preferredRoute=keys.get(i);prefs.edit().putString("route",preferredRoute).apply();
            closeAudio();retryAt=0;openAudio();
        }).show();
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
        if(midi==null||selectedId!=-1||destroyed)return;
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
        for(MidiDeviceInfo d:midi.getDevices())for(MidiDeviceInfo.PortInfo p:d.getPorts())if(p.getType()==MidiDeviceInfo.PortInfo.TYPE_OUTPUT){
            ds.add(d);ps.add(p.getPortNumber());names.add(d.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME,"MIDI")+" / "+p.getPortNumber());
        }
        new AlertDialog.Builder(host).setTitle("MIDI source").setItems(names.toArray(new String[0]),(dlg,i)->{
            if(i==0){preferredMidi="";preferredPort=0;disconnect();autoConnect();}
            else{preferredMidi=midiKey(ds.get(i-1));preferredPort=ps.get(i-1);connect(ds.get(i-1),preferredPort);}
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
            MidiParser parser=new MidiParser((s,a,b)->dispatchLocked(s,a,b,packetTime));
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
        synchronized(state){epoch++;NativeAudio.flush();}
        selectedId=-1;
        try{if(port!=null)port.close();}catch(IOException ignored){}
        try{if(device!=null)device.close();}catch(IOException ignored){}
        port=null;device=null;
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
        if(s==0xff){NativeAudio.flush();return;}
        if(s<240||s==0xf2||s==0xf8||s==0xfa||s==0xfb||s==0xfc)NativeAudio.send(s,a,b,time);
    }
    public void send(int s,int a,int b){synchronized(state){dispatchLocked(s,a,b,0);}}
    public void panic(){synchronized(state){NativeAudio.flush();}}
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
    public void loadCoupledPreset(int preset){
        if(preset<0||preset>=CoupledPresets.NAMES.length)return;
        // Deliberate stop/reopen: a complete performance must never mix with
        // queued old notes or partially applied feedback settings.
        synchronized(state){
            closeAudio();
            int[][] next=CoupledPresets.build(preset,params);
            for(int c=0;c<4;c++){
                System.arraycopy(next[c],0,params[c],0,Program.COUNT);
                if(preset!=3)bends[c]=8192;
            }
            save();
            retryAt=0;openAudio();
        }
    }
    public void save(){
        SharedPreferences.Editor ed=prefs.edit();
        synchronized(state){for(int c=0;c<4;c++)for(int k=0;k<Program.COUNT;k++)ed.putInt("p"+c+"_"+k,params[c][k]);}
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
        return rate+" Hz | device "+NativeAudio.device()+" | xruns "+NativeAudio.xruns()+" | queue drops "+NativeAudio.dropped()+"\nCallback peak "+(NativeAudio.peakLoad()/10.0)+"% | deadline misses "+NativeAudio.deadlineMisses()+" | "+modelState+
            "\n"+(b>0?String.format(java.util.Locale.US,"Clock %.1f BPM",b/1000.0):"Clock unlocked")+
            (NativeAudio.running()?" / running":" / stopped")+" | "+(buf>=0?String.format(java.util.Locale.US,"output queue %.1f ms",buf/1000.0):"output queue unavailable")+t;
    }
    public String midiStatus(){return midiState;}
    @Override public void onDestroy(){
        destroyed=true;main.removeCallbacksAndMessages(null);end();save();
        if(midi!=null)midi.unregisterDeviceCallback(midiDevices);
        if(audio!=null)audio.unregisterAudioDeviceCallback(audioDevices);
        disconnect();super.onDestroy();
    }
}
