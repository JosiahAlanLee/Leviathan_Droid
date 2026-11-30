package org.leviathan.droid;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.media.midi.*;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.ArrayList;

public final class MainActivity extends Activity {
    static { System.loadLibrary("leviathan"); }
    static synchronized native int startAudio();
    static synchronized native void stopAudio();
    static synchronized native void send(int s,int a,int b);
    static synchronized native int audioFault();
    static synchronized native int xruns();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private MidiManager manager;
    private MidiDevice device;
    private MidiOutputPort port;
    private TextView status,midiStatus;
    private int epoch=0,selectedId=-1,rate=0;
    private volatile boolean destroyed=false;
    private boolean audioOn=false;
    private final int[][] macros=new int[4][2];
    private final int[] engines={0,1,2,3};
    private final String[] names={"Folded phase","FM","Inharmonic","Phase feedback"};
    private final Runnable monitor=new Runnable(){
        public void run(){
            if(destroyed)return;
            if(audioOn && audioFault()!=0){
                int e=audioFault();stopAudio();audioOn=false;
                status.setText("Audio disconnected ("+e+"). Tap Start audio to reopen.");
            }else if(audioOn)status.setText("Audio "+rate+" Hz | xruns "+xruns());
            ui.postDelayed(this,1000);
        }
    };
    private final MidiManager.DeviceCallback devices=new MidiManager.DeviceCallback(){
        @Override public void onDeviceAdded(MidiDeviceInfo d){
            if(selectedId==-1&&d.getType()==MidiDeviceInfo.TYPE_USB&&d.getOutputPortCount()>0)connect(d,0);
        }
        @Override public void onDeviceRemoved(MidiDeviceInfo d){
            if(d.getId()==selectedId){disconnect();midiStatus.setText("MIDI disconnected");autoConnect();}
        }
    };
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll=new ScrollView(this);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,48,24,32);
        scroll.addView(root);setContentView(scroll);
        TextView title=new TextView(this);title.setText("LEVIATHAN / DROID");title.setTextSize(26);root.addView(title);
        status=new TextView(this);root.addView(status);
        midiStatus=new TextView(this);midiStatus.setText("No MIDI connected");root.addView(midiStatus);
        button(root,"Start audio",()->beginAudio());
        button(root,"Stop audio",()->{stopAudio();audioOn=false;status.setText("Audio stopped");});
        button(root,"Panic",()->send(0xff,0,0));
        button(root,"Select MIDI source",()->chooseMidi());
        for(int ch=0;ch<4;ch++){
            final int c=ch;
            TextView label=new TextView(this);label.setText("PART "+(ch+1)+" / MIDI CH "+(ch+1));label.setTextSize(18);root.addView(label);
            Spinner select=new Spinner(this);
            select.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,names));
            engines[ch]=getPreferences(0).getInt("engine"+ch,ch)%4;
            select.setSelection(engines[ch]);
            select.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
                public void onItemSelected(android.widget.AdapterView<?> p,View v,int position,long id){
                    engines[c]=position;send(0xc0|c,position,0);getPreferences(0).edit().putInt("engine"+c,position).apply();
                }
                public void onNothingSelected(android.widget.AdapterView<?> p){}
            });root.addView(select);
            slider(root,c,0,16,"Alpha",32);
            slider(root,c,1,17,"Beta",45);
            Button test=new Button(this);test.setText("Hold to audition");
            test.setOnTouchListener((v,event)->{
                int action=event.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN){send(0x90|c,48+c*5,100);return true;}
                if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){send(0x80|c,48+c*5,0);v.performClick();return true;}
                return true;
            });root.addView(test);
        }
        manager=getSystemService(MidiManager.class);
        if(manager!=null){manager.registerDeviceCallback(devices,ui);autoConnect();}
        beginAudio();ui.post(monitor);
    }
    private void button(LinearLayout root,String label,Runnable r){
        Button b=new Button(this);b.setText(label);b.setOnClickListener(v->r.run());root.addView(b);
    }
    private void slider(LinearLayout root,int ch,int ix,int cc,String name,int initial){
        TextView label=new TextView(this);label.setText(name+" / CC "+cc);root.addView(label);
        SeekBar bar=new SeekBar(this);bar.setMax(127);
        macros[ch][ix]=getPreferences(0).getInt("macro"+ch+"_"+ix,initial);
        bar.setProgress(macros[ch][ix]);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int val,boolean user){
                if(user){macros[ch][ix]=val;send(0xb0|ch,cc,val);}
            }
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){getPreferences(0).edit().putInt("macro"+ch+"_"+ix,macros[ch][ix]).apply();}
        });root.addView(bar);
    }
    private void beginAudio(){
        rate=startAudio();audioOn=rate>0;
        if(!audioOn){status.setText("Audio error "+rate);return;}
        for(int c=0;c<4;c++){
            send(0xc0|c,engines[c],0);send(0xb0|c,16,macros[c][0]);send(0xb0|c,17,macros[c][1]);
        }
        status.setText("Audio "+rate+" Hz");
    }
    private void autoConnect(){
        if(manager==null)return;
        for(MidiDeviceInfo d:manager.getDevices())if(d.getType()==MidiDeviceInfo.TYPE_USB&&d.getOutputPortCount()>0){connect(d,0);return;}
    }
    private void chooseMidi(){
        if(manager==null)return;
        ArrayList<MidiDeviceInfo> list=new ArrayList<>();
        ArrayList<Integer> ports=new ArrayList<>();
        ArrayList<String> labels=new ArrayList<>();
        for(MidiDeviceInfo d:manager.getDevices()){
            for(MidiDeviceInfo.PortInfo p:d.getPorts())if(p.getType()==MidiDeviceInfo.PortInfo.TYPE_OUTPUT){
                list.add(d);ports.add(p.getPortNumber());
                labels.add(d.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME,"MIDI")+" / "+p.getPortNumber());
            }
        }
        if(list.isEmpty()){midiStatus.setText("No MIDI source found");return;}
        new android.app.AlertDialog.Builder(this).setTitle("MIDI source").setItems(labels.toArray(new String[0]),(dialog,i)->connect(list.get(i),ports.get(i))).show();
    }
    private void connect(MidiDeviceInfo info,int number){
        disconnect();final int token=epoch;selectedId=info.getId();
        midiStatus.setText("Opening MIDI...");
        manager.openDevice(info,d->{
            if(destroyed||token!=epoch){if(d!=null)try{d.close();}catch(IOException ignored){}return;}
            if(d==null){selectedId=-1;midiStatus.setText("MIDI open failed");return;}
            device=d;port=d.openOutputPort(number);
            if(port==null){disconnect();midiStatus.setText("MIDI port unavailable");return;}
            final MidiParser parser=new MidiParser((s,a,b)->send(s,a,b));
            port.connect(new MidiReceiver(){
                @Override public void onSend(byte[] data,int offset,int count,long timestamp){
                    synchronized(MainActivity.class){if(!destroyed&&token==epoch)parser.accept(data,offset,count);}
                }
            });
            midiStatus.setText("MIDI: "+info.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME,"USB"));
        },ui);
    }
    private void disconnect(){
        synchronized(MainActivity.class){epoch++;send(0xff,0,0);}
        selectedId=-1;
        try{if(port!=null)port.close();}catch(IOException ignored){}
        try{if(device!=null)device.close();}catch(IOException ignored){}
        port=null;device=null;
    }
    @Override protected void onStop(){super.onStop();stopAudio();audioOn=false;status.setText("Audio stopped in background; tap Start audio");}
    @Override protected void onDestroy(){
        destroyed=true;ui.removeCallbacksAndMessages(null);
        if(manager!=null)manager.unregisterDeviceCallback(devices);
        disconnect();stopAudio();super.onDestroy();
    }
}
