package org.leviathan.droid;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class MainActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private SynthService synth;
    private boolean bound=false,updating=false;
    private TextView status,midiStatus;
    private final Spinner[] engines=new Spinner[4];
    private final SeekBar[][] sliders=new SeekBar[4][4];
    private final boolean[][] touching=new boolean[4][4];
    private final boolean[] audition=new boolean[4];
    private final String[] names={"Folded phase","FM","Inharmonic","Phase feedback"};
    private final ServiceConnection conn=new ServiceConnection(){
        public void onServiceConnected(ComponentName name,IBinder b){synth=((SynthService.LocalBinder)b).get();refresh();}
        public void onServiceDisconnected(ComponentName name){synth=null;}
    };
    private final Runnable poll=new Runnable(){public void run(){refresh();ui.postDelayed(this,200);}};
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);
        root.setPadding(24,24,24,24);
        if(android.os.Build.VERSION.SDK_INT>=30){
            root.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets sys=insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(24+sys.left,24+sys.top,24+sys.right,24+sys.bottom);return insets;
            });
        }
        scroll.addView(root);setContentView(scroll);
        TextView title=new TextView(this);title.setText("LEVIATHAN / DROID");title.setTextSize(26);root.addView(title);
        status=new TextView(this);root.addView(status);
        midiStatus=new TextView(this);root.addView(midiStatus);
        button(root,"Start instrument",()->startForegroundService(new Intent(this,SynthService.class).setAction(SynthService.START)));
        button(root,"Stop instrument",()->startService(new Intent(this,SynthService.class).setAction(SynthService.STOP)));
        button(root,"Panic",()->{if(synth!=null)synth.panic();});
        button(root,"Select MIDI source",()->{if(synth!=null)synth.chooseMidi(this);});
        button(root,"Select audio output",()->{if(synth!=null)synth.chooseAudio(this);});
        button(root,"Save performance",()->{if(synth!=null){synth.save();Toast.makeText(this,"Saved",Toast.LENGTH_SHORT).show();}});
        for(int ch=0;ch<4;ch++){
            final int c=ch;
            TextView label=new TextView(this);label.setText("PART "+(ch+1)+" / MIDI CH "+(ch+1));label.setTextSize(18);root.addView(label);
            Spinner select=new Spinner(this);engines[ch]=select;
            select.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,names));
            select.setSelection(ch);
            select.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> p,View v,int pos,long id){
                    if(!updating&&synth!=null&&synth.part(c)[0]!=pos)synth.edit(c,0,pos);
                }
                public void onNothingSelected(AdapterView<?> p){}
            });root.addView(select);
            slider(root,ch,0,"Alpha / CC16");slider(root,ch,1,"Beta / CC17");
            slider(root,ch,2,"Beat tremolo / CC18");slider(root,ch,3,"Level / CC7");
            Button test=new Button(this);test.setText("Hold to audition");
            test.setOnTouchListener((v,event)->{
                int a=event.getActionMasked();
                if(a==MotionEvent.ACTION_DOWN&&synth!=null){audition[c]=true;synth.send(0x90|c,48+c*5,100);}
                if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){release(c);if(a==MotionEvent.ACTION_UP)v.performClick();}
                return true;
            });root.addView(test);
        }
    }
    private void release(int c){if(audition[c]){audition[c]=false;if(synth!=null)synth.send(0x80|c,48+c*5,0);}}
    private void refresh(){
        if(synth==null){status.setText("Service connecting");return;}
        status.setText(synth.status());midiStatus.setText(synth.midiStatus());updating=true;
        for(int c=0;c<4;c++){
            int[] p=synth.part(c);
            if(engines[c].getSelectedItemPosition()!=p[0])engines[c].setSelection(p[0],false);
            for(int k=0;k<4;k++)if(!touching[c][k])sliders[c][k].setProgress(p[k+1]);
        }
        updating=false;
    }
    private void button(LinearLayout root,String label,Runnable r){Button b=new Button(this);b.setText(label);b.setOnClickListener(v->r.run());root.addView(b);}
    private void slider(LinearLayout root,int c,int k,String name){
        TextView l=new TextView(this);l.setText(name);root.addView(l);
        SeekBar bar=new SeekBar(this);bar.setMax(127);sliders[c][k]=bar;
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int val,boolean user){if(user&&synth!=null)synth.edit(c,k+1,val);}
            public void onStartTrackingTouch(SeekBar b){touching[c][k]=true;}
            public void onStopTrackingTouch(SeekBar b){touching[c][k]=false;if(synth!=null)synth.save();}
        });root.addView(bar);
    }
    @Override protected void onStart(){super.onStart();bound=bindService(new Intent(this,SynthService.class),conn,BIND_AUTO_CREATE);ui.post(poll);}
    @Override protected void onStop(){
        for(int c=0;c<4;c++)release(c);
        if(synth!=null)synth.save();ui.removeCallbacks(poll);
        if(bound){unbindService(conn);bound=false;}synth=null;super.onStop();
    }
}
