package org.leviathan.droid;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.view.*;
import android.hardware.input.InputManager;
import android.widget.*;

public final class MainActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private SynthService synth;
    private boolean bound=false;
    private boolean typingEnabled=false,typingResumed=false;
    private Button typingButton;
    private InputManager keyboardManager;
    private final TypingKeyboard typing=new TypingKeyboard((s,n,v)->{
        if(synth!=null)synth.send(s,n,v);
    });
    private final InputManager.InputDeviceListener typingDevices=new InputManager.InputDeviceListener(){
        @Override public void onInputDeviceAdded(int id){}
        @Override public void onInputDeviceChanged(int id){typing.releaseDevice(id);}
        @Override public void onInputDeviceRemoved(int id){typing.releaseDevice(id);}
    };
    private TextView status,midiStatus,performanceStatus,memoryStatus;
    private final TextView[] partLabels=new TextView[4];
    private final LinearLayout[] cards=new LinearLayout[4];
    private final ScopeView[] scopes=new ScopeView[4];
    private final Button[] matrixRows=new Button[4];
    private final java.util.ArrayList<String> toolNames=new java.util.ArrayList<>();
    private final java.util.ArrayList<Runnable> toolActions=new java.util.ArrayList<>();
    private final java.util.ArrayList<View> toolbarButtons=new java.util.ArrayList<>();
    private LinearLayout panelRows,toolbar,diagnostics;
    private LinearLayout statusLeft,statusRight;
    private int panelColumns=0;
    private float panelScale=1f;
    private static final int[] PART_COLOR={0xff7bc2b6,0xff90a9e3,0xffd4ab78,0xffb49ad6};
    private static final int INK=0xffdce9e7, MUTED=0xffa9c0be, BG=0xff121b1e, PANEL=0xff202d31;
    private final TextView[][] ccLabels=new TextView[4][4];
    private static final String[] CC_NAMES={"Alpha","Beta","Beat tremolo","Level"};
    private int displayedBank=0;
    private final Button[] engines=new Button[4];
    private final SeekBar[][] sliders=new SeekBar[4][4];
    private final boolean[][] touching=new boolean[4][4];
    private final boolean[] audition=new boolean[4];
    private final String[] names=Program.ENGINES;
    private static final int OPEN_FRAMES=77,OPEN_MODEL=78,OPEN_PATCH=79,SAVE_PATCH=80,OPEN_VENOM=81,SAVE_VENOM=82;
    private byte[] exportVenom,pendingVenom;
    private android.app.AlertDialog venomAlert;
    private boolean restoreVenomDialog=false;
    private final ServiceConnection conn=new ServiceConnection(){
        public void onServiceConnected(ComponentName name,IBinder b){
            synth=((SynthService.LocalBinder)b).get();synth.setScopeClientVisible(true);applyFrames();applyModel();applyPatch();applyVenom();refresh();
            if(restoreVenomDialog){restoreVenomDialog=false;venomDialog();}
        }
        public void onServiceDisconnected(ComponentName name){suspendVenomDialog();synth=null;typing.releaseAll();}
    };
    private final Runnable poll=new Runnable(){public void run(){refresh();ui.postDelayed(this,200);}};
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        panelScale=PanelLayout.scale(getPreferences(MODE_PRIVATE).getInt("scaleIndex",1));
        LinearLayout frame=new LinearLayout(this);frame.setOrientation(1);frame.setBackgroundColor(BG);
        frame.setPadding(dp(10),dp(8),dp(10),dp(8));
        if(android.os.Build.VERSION.SDK_INT>=30){
            frame.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets sys=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(dp(10)+sys.left,dp(8)+sys.top,dp(10)+sys.right,dp(8)+sys.bottom);
                return insets;
            });
        }
        setContentView(frame);
        TextView title=label("LEVIATHAN / DROID",22,INK);title.setTypeface(android.graphics.Typeface.MONOSPACE,1);frame.addView(title);
        diagnostics=new LinearLayout(this);diagnostics.setOrientation(1);
        statusLeft=new LinearLayout(this);statusLeft.setOrientation(1);
        statusRight=new LinearLayout(this);statusRight.setOrientation(1);
        status=label("",12,MUTED);statusLeft.addView(status);
        midiStatus=label("",12,MUTED);statusRight.addView(midiStatus);
        performanceStatus=label("",12,MUTED);statusRight.addView(performanceStatus);
        memoryStatus=label("",12,MUTED);statusRight.addView(memoryStatus);
        frame.addView(diagnostics);
        toolbar=new LinearLayout(this);toolbar.setOrientation(1);frame.addView(toolbar);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);
        scroll.addView(root);frame.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        panelRows=new LinearLayout(this);panelRows.setOrientation(1);root.addView(panelRows);
        if(saved!=null){pendingPatch=saved.getByteArray("pendingPatch");exportPatch=saved.getByteArray("exportPatch");exportVenom=saved.getByteArray("exportVenom");pendingVenom=saved.getByteArray("pendingVenom");restoreVenomDialog=saved.getBoolean("venomOpen",false);displayedBank=saved.getInt("bank",0);}
        primary("Start",()->startForegroundService(new Intent(this,SynthService.class).setAction(SynthService.START)));
        primary("Stop",()->{typing.releaseAll();startService(new Intent(this,SynthService.class).setAction(SynthService.STOP));});
        primary("Panic",()->{typing.releaseAll();if(synth!=null)synth.panic();});
        typingButton=styledButton("Keys OFF");
        typingButton.setOnClickListener(v->setTypingEnabled(!typingEnabled));
        toolbarButtons.add(typingButton);
        tool("QWERTY MIDI keyboard settings",this::typingSettings);
        tool("ByteBus LAN",()->{if(synth!=null)ByteBusLanDialog.show(this,synth.lan());});
        tool("Venom hybrid editor",()->{if(synth!=null)venomDialog();});
        tool("Select MIDI source",()->{if(synth!=null)synth.chooseMidi(this);});
        tool("Select audio output",()->{if(synth!=null)synth.chooseAudio(this);});
        tool("Stereo mixer / mono monitor",()->{if(synth!=null)synth.chooseStereo(this);});
        tool("Audio performance / USB / Bluetooth",()->{if(synth!=null)synth.chooseAudioSettings(this);});
        tool("USB reference / Mbox diagnostics",()->{if(synth!=null)synth.chooseUsbDiagnostics(this);});
        tool("DSP diagnostics",()->{if(synth!=null)new android.app.AlertDialog.Builder(this).setTitle("DSP diagnostics").setMessage(synth.profileSummary()).setPositiveButton("Close",null).show();});
        tool("Interface scale",()->chooseScale());
        tool("Import 16-frame WAV",()->{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent,OPEN_FRAMES);
        });
        tool("Import neural decoder (.ldn)",()->{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent,OPEN_MODEL);
        });
        tool("Restore factory decoder",()->{
            if(synth!=null)new android.app.AlertDialog.Builder(this).setMessage("Restore factory decoder? Running audio restarts.")
                .setPositiveButton("Restore",(d,w)->{if(synth!=null)synth.factoryModel();})
                .setNegativeButton("Cancel",null).show();
        });
        tool("Coupled performances",()->{
            if(synth==null)return;
            new android.app.AlertDialog.Builder(this).setTitle("Load performance (clears notes)")
                .setItems(CoupledPresets.NAMES,(d,i)->new android.app.AlertDialog.Builder(this)
                    .setMessage("Replace "+(i==3?"coupling routes":"the current performance")+"? Running audio will restart.")
                    .setPositiveButton("Load",(dd,w)->{if(synth!=null){synth.loadCoupledPreset(i);refresh();}})
                    .setNegativeButton("Cancel",null).show()).show();
        });
        primary("Evolution",()->{if(synth!=null)evolutionDialog();});
        primary("Banks",()->{if(synth!=null)bankDialog();});
        tool("MIDI bank control",()->{
            if(synth==null)return;
            boolean next=!synth.remoteBank();
            new android.app.AlertDialog.Builder(this).setMessage(next?"Reserve MIDI channel 16 for bank/slot recall? This clears notes.":"Disable channel 16 bank control? This clears notes.")
                .setPositiveButton(next?"Enable":"Disable",(d,w)->{if(synth!=null)synth.setRemoteBank(next);}).setNegativeButton("Cancel",null).show();
        });
        tool("Import performance (.ldp)",()->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i,OPEN_PATCH);
        });
        tool("Export current performance (.ldp)",()->{
            if(synth==null)return;
            try{
                exportPatch=synth.exportPerformance();
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE,"leviathan-performance.ldp");
                startActivityForResult(i,SAVE_PATCH);
            }catch(java.io.IOException e){toast(e.getMessage());}
        });
        primary("Save",()->{if(synth!=null){if(synth.evolving())toast("Accept or cancel the evolution audition first");else{synth.save();Toast.makeText(this,"Saved",Toast.LENGTH_SHORT).show();}}});
        primary("Tools",()->showTools());
        for(int ch=0;ch<4;ch++){
            final int c=ch;
            LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(8),dp(8),dp(8),dp(8));
            card.setBackgroundColor(PANEL);cards[c]=card;
            TextView name=label("PART "+(c+1),15,PART_COLOR[c]);partLabels[c]=name;card.addView(name);
            Button select=styledButton(names[c]);engines[c]=select;
            select.setOnClickListener(v->{
                if(synth==null)return;
                new android.app.AlertDialog.Builder(this).setTitle("Part "+(c+1)+" engine")
                    .setItems(names,(dialog,pos)->{if(synth!=null){synth.edit(c,0,pos);synth.save();refresh();}}).show();
            });card.addView(select);
            ScopeView scope=new ScopeView(this,PART_COLOR[c]);scopes[c]=scope;
            card.addView(scope,new LinearLayout.LayoutParams(-1,dp(66)));
            slider(card,c,0,"Alpha / CC16");slider(card,c,1,"Beta / CC17");
            slider(card,c,2,"Beat tremolo / CC18");slider(card,c,3,"Level / CC7");
            LinearLayout row1=new LinearLayout(this);card.addView(row1);
            compact(row1,"Program",()->{if(synth!=null)programDialog(c);});
            compact(row1,"Coupling",()->{if(synth!=null)couplingDialog(c);});
            LinearLayout row2=new LinearLayout(this);card.addView(row2);
            compact(row2,"Memory",()->{if(synth!=null)memoryDialog(c);});
            compact(row2,"MIDI",()->{if(synth!=null)midiDialog(c);});
            LinearLayout row3=new LinearLayout(this);card.addView(row3);
            compact(row3,"Envelope",()->{if(synth!=null)envelopeDialog(c);});
            Button test=styledButton("Hold to audition");
            final boolean[] touchClick={false};
            test.setOnClickListener(v->{
                if(touchClick[0]||synth==null)return;
                press(c);ui.postDelayed(()->release(c),220);
            });
            test.setOnTouchListener((v,event)->{
                int act=event.getActionMasked();
                if(act==MotionEvent.ACTION_DOWN){press(c);return true;}
                if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
                    release(c);
                    if(act==MotionEvent.ACTION_UP){touchClick[0]=true;v.performClick();touchClick[0]=false;}
                    return true;
                }
                return true;
            });
            card.addView(test);
        }
        TextView matrixTitle=label("MODULATION MATRIX / select a part to edit",15,INK);
        matrixTitle.setPadding(0,dp(10),0,dp(4));root.addView(matrixTitle);
        for(int c=0;c<4;c++){
            final int part=c;Button row=styledButton("Part "+(c+1));
            row.setAllCaps(false);row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            row.setTextColor(PART_COLOR[c]);matrixRows[c]=row;root.addView(row);
            row.setOnClickListener(v->{
                if(synth==null)return;
                new android.app.AlertDialog.Builder(this).setTitle("Part "+(part+1)+" modulation")
                    .setItems(new String[]{"Macro matrix / program","Coupling / registers"},(d,i)->{if(i==0)programDialog(part);else couplingDialog(part);}).show();
            });
        }
        LinearLayout bankStrip=new LinearLayout(this);root.addView(label("QUICK BANK ACCESS",14,INK));root.addView(bankStrip);
        for(int i=0;i<4;i++){final int bank=i;compact(bankStrip,"Bank "+(i+1),()->{if(synth!=null){displayedBank=bank;slotDialog(bank);}});}
        frame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=r-l-frame.getPaddingLeft()-frame.getPaddingRight();
            if(width>0){int cols=PanelLayout.columns(width/getResources().getDisplayMetrics().density/panelScale);
                if(cols!=panelColumns)frame.post(()->reflow(cols));}
        });
        reflow(PanelLayout.columns((getResources().getConfiguration().screenWidthDp-20)/panelScale));
    }
    private void setTypingEnabled(boolean enabled){
        typing.releaseAll();typingEnabled=enabled;updateTypingButton();
    }
    private void updateTypingButton(){
        if(typingButton!=null)typingButton.setText(typingEnabled?
            "Keys P"+(typing.part()+1)+" C"+typing.octave():"Keys OFF");
    }
    private void typingSettings(){
        typing.releaseAll();
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(16);box.setPadding(pad,0,pad,0);
        CheckBox enabled=new CheckBox(this);enabled.setText("Enable hardware keyboard");enabled.setChecked(typingEnabled);box.addView(enabled);
        TextView guide=new TextView(this);
        guide.setText("Lower: Z S X D C V G B H N J M , L . ; /\nUpper: Q 2 W 3 E R 5 T 6 Y 7 U I 9 O 0 P\nEach sequence ascends by semitones. Q is one octave above Z.\n− / = octave down/up · F1–F4 part · Esc disable.\nStart audio before playing; reserve this part for typing.");
        box.addView(guide);
        box.addView(label("Synth part",12,INK));
        Spinner part=new Spinner(this);part.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Part 1","Part 2","Part 3","Part 4"}));part.setSelection(typing.part());box.addView(part);
        box.addView(label("Lower row octave",12,INK));
        Spinner octave=new Spinner(this);octave.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"C0","C1","C2","C3","C4","C5","C6","C7"}));octave.setSelection(typing.octave());box.addView(octave);
        TextView vel=new TextView(this);vel.setText("Velocity: "+typing.velocity());box.addView(vel);
        SeekBar velocity=new SeekBar(this);velocity.setMax(126);velocity.setProgress(typing.velocity()-1);
        velocity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int p,boolean user){vel.setText("Velocity: "+(p+1));}
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });box.addView(velocity);
        ScrollView scroll=new ScrollView(this);scroll.addView(box);
        new android.app.AlertDialog.Builder(this).setTitle("QWERTY MIDI keyboard").setView(scroll)
            .setPositiveButton("Apply",(d,w)->{
                typing.configure(part.getSelectedItemPosition(),octave.getSelectedItemPosition(),velocity.getProgress()+1);
                setTypingEnabled(enabled.isChecked());
            }).setNegativeButton("Cancel",null).show();
    }
    private static char typingChar(int code){
        if(code>=KeyEvent.KEYCODE_A&&code<=KeyEvent.KEYCODE_Z)return (char)('a'+code-KeyEvent.KEYCODE_A);
        if(code>=KeyEvent.KEYCODE_0&&code<=KeyEvent.KEYCODE_9)return (char)('0'+code-KeyEvent.KEYCODE_0);
        switch(code){
            case KeyEvent.KEYCODE_COMMA:return ',';
            case KeyEvent.KEYCODE_PERIOD:return '.';
            case KeyEvent.KEYCODE_SEMICOLON:return ';';
            case KeyEvent.KEYCODE_SLASH:return '/';
            default:return 0;
        }
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        int code=event.getKeyCode(),device=event.getDeviceId();
        // Release a tracked key regardless of modifiers or cancellation.
        if(event.getAction()==KeyEvent.ACTION_UP&&typing.up(device,code))return true;
        InputDevice input=event.getDevice();
        if(!typingEnabled||!typingResumed||!hasWindowFocus()||synth==null||
            getCurrentFocus() instanceof EditText||input==null||input.isVirtual()||
            !event.isFromSource(InputDevice.SOURCE_KEYBOARD)||
            (event.getFlags()&KeyEvent.FLAG_SOFT_KEYBOARD)!=0||
            event.isCtrlPressed()||event.isAltPressed()||event.isMetaPressed())
            return super.dispatchKeyEvent(event);
        char key=typingChar(code);
        boolean shortcut=code==KeyEvent.KEYCODE_ESCAPE||code==KeyEvent.KEYCODE_MINUS||
            code==KeyEvent.KEYCODE_EQUALS||(code>=KeyEvent.KEYCODE_F1&&code<=KeyEvent.KEYCODE_F4);
        if(TypingKeyboard.offset(key)<0&&!shortcut)return super.dispatchKeyEvent(event);
        if(event.getAction()==KeyEvent.ACTION_UP)return true;
        if(event.getAction()!=KeyEvent.ACTION_DOWN)return super.dispatchKeyEvent(event);
        if(event.isCanceled()||event.getRepeatCount()>0)return true;
        if(code==KeyEvent.KEYCODE_ESCAPE)setTypingEnabled(false);
        else if(code==KeyEvent.KEYCODE_MINUS||code==KeyEvent.KEYCODE_EQUALS){
            int oct=Math.max(0,Math.min(7,typing.octave()+(code==KeyEvent.KEYCODE_MINUS?-1:1)));
            typing.configure(typing.part(),oct,typing.velocity());updateTypingButton();
        }else if(code>=KeyEvent.KEYCODE_F1&&code<=KeyEvent.KEYCODE_F4){
            typing.configure(code-KeyEvent.KEYCODE_F1,typing.octave(),typing.velocity());updateTypingButton();
        }else typing.down(device,code,key,false);
        return true;
    }
    private void chooseScale(){
        String[] sizes={"85% compact","100% normal","125% large","150% extra large"};
        new android.app.AlertDialog.Builder(this).setTitle("Interface scale")
            .setSingleChoiceItems(sizes,getPreferences(MODE_PRIVATE).getInt("scaleIndex",1),(d,i)->{
                getPreferences(MODE_PRIVATE).edit().putInt("scaleIndex",i).apply();d.dismiss();recreate();
            }).setNegativeButton("Cancel",null).show();
    }
    private int dp(float x){return Math.round(x*panelScale*getResources().getDisplayMetrics().density);}
    private TextView label(String value,int size,int color){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size*panelScale);t.setTextColor(color);return t;
    }
    private Button styledButton(String value){
        Button b=new Button(this);b.setText(value);b.setAllCaps(false);b.setTextSize(12*panelScale);
        b.setTextColor(INK);b.setMinHeight(dp(40));b.setMinimumHeight(dp(40));b.setMinWidth(0);b.setMinimumWidth(0);
        b.setPadding(dp(5),0,dp(5),0);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff35484c));return b;
    }
    private void primary(String title,Runnable action){
        Button b=styledButton(title);b.setOnClickListener(v->action.run());toolbarButtons.add(b);
    }
    private void tool(String title,Runnable action){toolNames.add(title);toolActions.add(action);}
    private void showTools(){
        new android.app.AlertDialog.Builder(this).setTitle("Instrument tools")
            .setItems(toolNames.toArray(new String[0]),(d,i)->toolActions.get(i).run()).show();
    }
    private void compact(LinearLayout row,String title,Runnable action){
        Button b=styledButton(title);b.setOnClickListener(v->action.run());row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    }
    private void detach(View v){if(v.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)v.getParent()).removeView(v);}
    private void reflow(int columns){
        if(panelColumns==columns)return;
        // Reparent existing controls, not a second activity or service.
        for(int c=0;c<4;c++){release(c);detach(cards[c]);}
        for(View b:toolbarButtons)detach(b);
        detach(statusLeft);detach(statusRight);
        panelRows.removeAllViews();toolbar.removeAllViews();diagnostics.removeAllViews();
        panelColumns=columns;
        diagnostics.setOrientation(columns==1?1:0);
        if(columns==1){diagnostics.addView(statusLeft);diagnostics.addView(statusRight);}
        else{diagnostics.addView(statusLeft,new LinearLayout.LayoutParams(0,-2,1));diagnostics.addView(statusRight,new LinearLayout.LayoutParams(0,-2,1));}
        int buttonCount=columns==1?4:columns==2?4:7;
        for(int start=0;start<toolbarButtons.size();start+=buttonCount){
            LinearLayout row=new LinearLayout(this);toolbar.addView(row);
            for(int i=start;i<Math.min(start+buttonCount,toolbarButtons.size());i++)row.addView(toolbarButtons.get(i),new LinearLayout.LayoutParams(0,-2,1));
        }
        for(int start=0;start<4;start+=columns){
            LinearLayout row=new LinearLayout(this);panelRows.addView(row);
            for(int c=start;c<Math.min(start+columns,4);c++){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
                lp.setMargins(dp(3),dp(3),dp(3),dp(3));row.addView(cards[c],lp);
            }
        }
    }
    private void press(int c){
        if(synth!=null&&!audition[c]){audition[c]=true;synth.send(0x90|c,48+c*5,100);}
    }
    private String matrixText(int c,int[] p){
        StringBuilder b=new StringBuilder("P"+(c+1)+"   ");
        for(int r=0;r<4;r++){
            int k=13+3*r;if(p[k]==0)continue;
            b.append(r<2?"A":"B").append("→").append(Program.DEST[p[k]]).append(" ").append(p[k+1]).append("…").append(p[k+2]).append("   ");
        }
        b.append("\n");
        boolean active=false;
        for(int r=0;r<2;r++){
            int k=25+3*r;if(p[k]==0||p[k+1]==0)continue;active=true;
            b.append(Program.MOD_SOURCE[p[k]]).append("→").append(Program.MOD_DEST[p[k+1]]).append(" ").append(p[k+2]-64).append("   ");
        }
        if(!active)b.append("Coupling off");return b.toString();
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void evolutionDialog(){
        if(synth==null)return;
        if(!synth.evolving()){startEvolution();return;}
        String[] actions={"Audition parent","Audition a child","Morph parent ↔ child","Breed two children",
            "Promote audition → next generation","Reroll children (same parent)","Accept audition as performance","Cancel / restore original"};
        new android.app.AlertDialog.Builder(this).setTitle(synth.evolutionStatus()).setItems(actions,(d,i)->{
            if(synth==null||!synth.evolving())return;
            switch(i){
            case 0:synth.previewEvolution(-1,0);refresh();break;
            case 1:chooseEvolutionChild(false);break;
            case 2:chooseEvolutionChild(true);break;
            case 3:chooseBreedFirst();break;
            case 4:synth.nextEvolution(true);refresh();toast("Next generation: audition a child");break;
            case 5:synth.nextEvolution(false);refresh();toast("New children generated");break;
            case 6:confirmFinish(true);break;
            case 7:confirmFinish(false);break;
            default:break;
            }
        }).setNegativeButton("Close / play",null).show();
    }
    private void startEvolution(){
        LinearLayout content=new LinearLayout(this);content.setOrientation(1);content.setPadding(24,16,24,8);
        TextView info=new TextView(this);
        info.setText("Six deterministic children per generation. Previews restart audio and erase volatile capture buffers. Original patch is protected until Accept. MIDI clock continues.");
        content.addView(info);
        TextView seedLabel=new TextView(this);seedLabel.setText("Seed (signed integer)");content.addView(seedLabel);
        EditText seed=new EditText(this);seed.setSingleLine(true);seed.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);seed.setText("42");content.addView(seed);
        Spinner profile=new Spinner(this);
        ArrayAdapter<String> profiles=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,Evolution.PROFILES);
        profiles.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);profile.setAdapter(profiles);profile.setSelection(1);content.addView(profile);
        String[] scopes={"All four parts","Part 1","Part 2","Part 3","Part 4"};
        Spinner scope=new Spinner(this);ArrayAdapter<String> scoped=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,scopes);
        scoped.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);scope.setAdapter(scoped);content.addView(scope);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("New evolution session").setView(content)
            .setPositiveButton("Begin",null).setNegativeButton("Cancel",null).create();
        dialog.setOnShowListener(d->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            long value;
            try{value=Long.parseLong(seed.getText().toString().trim());}
            catch(NumberFormatException e){seed.setError("Enter a signed 64-bit integer");return;}
            if(synth==null){dialog.dismiss();return;}
            int selected=scope.getSelectedItemPosition();
            synth.beginEvolution(value,profile.getSelectedItemPosition(),selected==0?15:1<<(selected-1));
            dialog.dismiss();refresh();evolutionDialog();
        }));dialog.show();
    }
    private void chooseEvolutionChild(boolean morph){
        if(synth==null||!synth.evolving())return;
        new android.app.AlertDialog.Builder(this).setTitle(morph?"Morph toward child":"Audition child").setItems(synth.evolutionChildren(),(d,i)->{
            if(synth==null||!synth.evolving())return;
            if(!morph){synth.previewEvolution(i,100);refresh();return;}
            String[] amounts={"25%","50%","75%","100%"};
            new android.app.AlertDialog.Builder(this).setTitle("Morph amount (discrete controls switch at 50%)")
                .setItems(amounts,(a,p)->{if(synth!=null&&synth.evolving()){synth.previewEvolution(i,25*(p+1));refresh();}}).show();
        }).show();
    }
    private void chooseBreedFirst(){
        if(synth==null||!synth.evolving())return;
        new android.app.AlertDialog.Builder(this).setTitle("First child").setItems(synth.evolutionChildren(),(d,a)->{
            if(synth==null||!synth.evolving())return;
            String[] labels=synth.evolutionChildren();
            new android.app.AlertDialog.Builder(this).setTitle("Second child").setItems(labels,(dd,b)->{
                if(synth==null||!synth.evolving())return;
                if(a==b){toast("Choose two different children");return;}
                synth.breedEvolution(a,b);refresh();
            }).show();
        }).show();
    }
    private void confirmFinish(boolean accept){
        new android.app.AlertDialog.Builder(this).setMessage(accept?
            "Commit the exact generated audition (not subsequent live edits)?":"Restore the original pre-session performance?")
            .setPositiveButton(accept?"Accept":"Restore",(d,w)->{if(synth!=null){synth.finishEvolution(accept);refresh();}})
            .setNegativeButton("Back",null).show();
    }
    private void bankDialog(){
        if(synth==null)return;
        String[] banks={"Bank 1","Bank 2","Bank 3","Bank 4"};
        new android.app.AlertDialog.Builder(this).setTitle("Performance bank")
            .setSingleChoiceItems(banks,displayedBank,(d,i)->{displayedBank=i;d.dismiss();slotDialog(i);})
            .setNegativeButton("Close",null).show();
    }
    private void slotDialog(int bank){
        if(synth==null)return;
        String[] labels=new String[PerformanceFile.SLOTS];
        for(int i=0;i<labels.length;i++)labels[i]=String.format(java.util.Locale.US,"%02d — %s",i+1,synth.occupied(bank,i)?"Stored":"Empty");
        new android.app.AlertDialog.Builder(this).setTitle("Bank "+(bank+1)).setItems(labels,(d,slot)->{
            if(synth==null)return;
            boolean exists=synth.occupied(bank,slot);
            new android.app.AlertDialog.Builder(this).setTitle("Slot "+(slot+1))
                .setItems(exists?new String[]{"Recall","Overwrite with current"}:new String[]{"Store current"},(a,action)->{
                    if(exists&&action==0){
                        new android.app.AlertDialog.Builder(this).setMessage("Recall performance? Current unsaved changes and held notes will be lost.")
                            .setPositiveButton("Recall",(z,w)->{if(synth!=null)try{synth.loadSlot(bank,slot);refresh();}catch(java.io.IOException e){toast(e.getMessage());}})
                            .setNegativeButton("Cancel",null).show();
                    }else{
                        new android.app.AlertDialog.Builder(this).setMessage(exists?"Overwrite stored slot?":"Store the current performance?")
                            .setPositiveButton("Store",(z,w)->{if(synth!=null)try{synth.storeSlot(bank,slot);refresh();}catch(java.io.IOException e){toast(e.getMessage());}})
                            .setNegativeButton("Cancel",null).show();
                    }
                }).show();
        }).setNegativeButton("Back",(d,w)->bankDialog()).show();
    }
    private void midiDialog(int c){
        if(synth==null)return;
        String[] options=new String[7];
        options[0]="Input channel: "+synth.channel(c)+" (0 = off)";
        for(int k=0;k<4;k++)options[k+1]="Learn "+CC_NAMES[k]+" (CC"+synth.mappedCC(c,k)+")";
        options[5]="Reset default CC assignments";options[6]="Cancel MIDI learn";
        new android.app.AlertDialog.Builder(this).setTitle("Part "+(c+1)+" MIDI").setItems(options,(d,i)->{
            if(synth==null)return;
            if(i==0){
                String[] channels=new String[17];channels[0]="Off";
                for(int k=1;k<=16;k++)channels[k]="Channel "+k+(k==16&&synth.remoteBank()?" (reserved)":"");
                new android.app.AlertDialog.Builder(this).setTitle("Input channel").setItems(channels,(z,ch)->{if(synth!=null){synth.setChannel(c,ch);refresh();}}).show();
            }else if(i<=4){synth.armLearn(c,i-1);refresh();}
            else if(i==5){synth.resetMapping(c);refresh();}
            else{synth.cancelLearn();refresh();}
        }).show();
    }
    private void programDialog(int c){
        if(synth==null)return;
        int[] p=synth.part(c);
        ScrollView scroll=new ScrollView(this);LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(24,16,24,16);scroll.addView(box);
        for(int k=5;k<=8;k++)programSlider(box,c,k,"Base "+Program.DEST[k-4],p[k]);
        selectProgram(box,c,9,"Source",Program.SOURCES,p[9]);
        programSlider(box,c,36,"Neural mix (0 = sine fallback)",p[36]);
        programSlider(box,c,43,"Recurrent depth (source Recurrent spectrum)",p[43]);
        selectProgram(box,c,37,"Tremolo period",Program.TREMOLO,p[37]);
        selectProgram(box,c,10,"Shaper",Program.SHAPES,p[10]);
        selectProgram(box,c,11,"Filter",Program.FILTERS,p[11]);
        selectProgram(box,c,12,"Table"+(synth.hasUserFrames()?" (user loaded)":" (user empty)"),Program.TABLES,p[12]);
        for(int r=0;r<4;r++){
            int k=13+r*3;String name=(r<2?"Alpha":"Beta")+" route "+(r%2+1);
            selectProgram(box,c,k,name,Program.DEST,p[k]);
            programSlider(box,c,k+1,"Start value",p[k+1]);programSlider(box,c,k+2,"End value",p[k+2]);
        }
        new android.app.AlertDialog.Builder(this).setTitle("Part "+(c+1)+" program")
            .setView(scroll).setPositiveButton("Save",(d,w)->{if(synth!=null)synth.save();})
            .setNegativeButton("Close",null).show();
    }
    private void envelopeDialog(int c){
        if(synth==null)return;
        int[] p=synth.part(c);
        ScrollView scroll=new ScrollView(this);LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(24,16,24,16);scroll.addView(box);
        TextView info=new TextView(this);
        info.setText("Times are how long the sound takes to cover 90% of the move. Sustain at 0 lets a held note die away, for plucks and percussion. Decay is only heard when Sustain is below 127.");
        box.addView(info);
        String[] names={"Attack","Decay","Sustain","Release"};
        for(int i=0;i<4;i++){
            final int k=44+i;
            programSlider(box,c,k,names[i],p[k],v->v+" ("+Program.envelope(k,v)+")");
        }
        new android.app.AlertDialog.Builder(this).setTitle("Part "+(c+1)+" envelope")
            .setView(scroll).setPositiveButton("Save",(d,w)->{if(synth!=null)synth.save();})
            .setNegativeButton("Close",null).show();
    }
    private void memoryDialog(int c){
        if(synth==null)return;
        int[] p=synth.part(c);
        ScrollView scroll=new ScrollView(this);LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(24,16,24,16);scroll.addView(box);
        TextView info=new TextView(this);
        info.setText("Record captures internal part audio into this bank (2 seconds); Hold freezes it. Select Programmable graph + Granular memory or Spectral imprint to play a captured bank. Empty memory is silent. Audio restart erases captured samples.");
        box.addView(info);
        selectProgram(box,c,38,"Capture mode",Program.MEMORY_MODE,p[38]);
        selectProgram(box,c,42,"Capture input",Program.MEMORY_BANK,p[42]);
        selectProgram(box,c,39,"Playback bank",Program.MEMORY_BANK,p[39]);
        programSlider(box,c,40,"Overdub retention (max 85%)",p[40]);
        selectProgram(box,c,41,"Grain direction",Program.DIRECTION,p[41]);
        button(box,"Clear this memory",()->{
            if(synth!=null)new android.app.AlertDialog.Builder(this).setMessage("Erase captured audio in bank "+(c+1)+"?")
                .setPositiveButton("Clear",(d,w)->{if(synth!=null)synth.clearMemory(c);})
                .setNegativeButton("Cancel",null).show();
        });
        new android.app.AlertDialog.Builder(this).setTitle("Part "+(c+1)+" memory")
            .setView(scroll).setPositiveButton("Save",(d,w)->{if(synth!=null)synth.save();}).setNegativeButton("Close",null).show();
    }
    private void couplingDialog(int c){
        if(synth==null)return;
        int[] p=synth.part(c);
        ScrollView scroll=new ScrollView(this);LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(24,16,24,16);scroll.addView(box);
        TextView info=new TextView(this);info.setText("Two bipolar routes. Depth 64 = zero; 0 = negative; 127 = positive. Audio taps have 64-sample delay.");box.addView(info);
        for(int r=0;r<2;r++){
            int k=25+3*r;
            selectProgram(box,c,k,"Route "+(r+1)+" source",Program.MOD_SOURCE,p[k]);
            selectProgram(box,c,k+1,"Destination",Program.MOD_DEST,p[k+1]);
            programSlider(box,c,k+2,"Bipolar depth",p[k+2]);
        }
        selectProgram(box,c,32,"Dynamics clock",Program.CLOCK,p[32]);
        programSlider(box,c,31,"Internal rate / chaos",p[31]);
        selectProgram(box,c,33,"Register mode",Program.REGISTER,p[33]);
        selectProgram(box,c,35,"Register input",Program.REGISTER_INPUT,p[35]);
        programSlider(box,c,34,"Deterministic seed",p[34]);
        new android.app.AlertDialog.Builder(this).setTitle("Part "+(c+1)+" coupling")
            .setView(scroll).setPositiveButton("Save",(d,w)->{if(synth!=null)synth.save();})
            .setNegativeButton("Close",null).show();
    }
    private void selectProgram(LinearLayout box,int c,int k,String label,String[] values,int initial){
        Button b=new Button(this);b.setText(label+": "+values[initial]);
        b.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setTitle(label).setItems(values,(d,i)->{
            if(synth!=null){synth.edit(c,k,i);b.setText(label+": "+values[i]);}
        }).show());box.addView(b);
    }
    private void programSlider(LinearLayout box,int c,int k,String label,int initial){
        programSlider(box,c,k,label,initial,String::valueOf);
    }
    private void programSlider(LinearLayout box,int c,int k,String label,int initial,java.util.function.IntFunction<String> show){
        TextView t=new TextView(this);t.setText(label+" "+show.apply(initial));box.addView(t);
        SeekBar b=new SeekBar(this);b.setMax(127);b.setProgress(initial);
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user){
                t.setText(label+" "+show.apply(value));if(user&&synth!=null)synth.edit(c,k,value);
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });box.addView(b);
    }
    private short[] pendingFrames;
    // A stopped Activity must not keep a panel referencing a possibly
    // destroyed service. Recreate it only after the next successful binding.
    private void suspendVenomDialog(){
        android.app.AlertDialog old=venomAlert;
        if(old!=null){
            restoreVenomDialog|=old.isShowing();
            venomAlert=null;old.setOnDismissListener(null);old.dismiss();
        }
    }
    private void venomDialog(){
        if(synth==null)return;
        if(venomAlert!=null&&venomAlert.isShowing())return;
        restoreVenomDialog=false;
        ScrollView scroll=new ScrollView(this);
        VenomPanelView panel=new VenomPanelView(this,synth.venom(),new VenomPanelView.Files(){
            public void importSyx(){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),OPEN_VENOM);}
            public void exportSyx(){try{
                if(synth==null)return;exportVenom=synth.venom().exportPatch();
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"venom-single.syx"),SAVE_VENOM);
            }catch(java.io.IOException e){toast(e.getMessage());}}
        },panelScale);
        scroll.addView(panel);
        android.app.AlertDialog alert=new android.app.AlertDialog.Builder(this).setTitle("Hybrid Venom").setView(scroll).setPositiveButton("Close",null).create();
        venomAlert=alert;
        alert.setOnDismissListener(d->{if(venomAlert==alert){venomAlert=null;restoreVenomDialog=false;}});
        alert.show();
    }
    private byte[] pendingModel,pendingPatch,exportPatch;
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putByteArray("pendingPatch",pendingPatch);b.putByteArray("exportPatch",exportPatch);b.putByteArray("exportVenom",exportVenom);b.putByteArray("pendingVenom",pendingVenom);b.putBoolean("venomOpen",restoreVenomDialog||(venomAlert!=null&&venomAlert.isShowing()));b.putInt("bank",displayedBank);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null){if(request==SAVE_PATCH)exportPatch=null;if(request==SAVE_VENOM)exportVenom=null;return;}
        if(request==OPEN_VENOM){
            try(java.io.InputStream in=getContentResolver().openInputStream(data.getData())){
                if(in==null)throw new java.io.IOException("Cannot open SysEx");
                byte[] b=new byte[239];int n=0;
                while(n<b.length){int k=in.read(b,n,b.length-n);if(k<=0)throw new java.io.IOException("Truncated SysEx");n+=k;}
                if(in.read()!=-1)throw new java.io.IOException("Expected one 239-byte Single buffer");
                // A document-picker result can arrive before onServiceConnected.
                org.leviathan.venom.Protocol.readSingle(b);
                pendingVenom=b;applyVenom();
            }catch(java.io.IOException e){toast(e.getMessage());}return;
        }
        if(request==SAVE_VENOM){
            byte[] raw=exportVenom;exportVenom=null;if(raw==null){toast("Export snapshot lost; retry");return;}
            try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null)throw new java.io.IOException("Cannot write SysEx");out.write(raw);toast("Venom Single exported");
            }catch(java.io.IOException e){toast(e.getMessage());}return;
        }
        if(request==SAVE_PATCH){
            byte[] raw=exportPatch;exportPatch=null;
            if(raw==null){toast("Export snapshot lost; retry");return;}
            try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){
                if(out==null)throw new java.io.IOException("Cannot open destination");
                out.write(raw);toast("Performance exported");
            }catch(java.io.IOException e){toast(e.getMessage());}
            return;
        }
        if(request==OPEN_PATCH){
            try(java.io.InputStream in=getContentResolver().openInputStream(data.getData())){
                if(in==null)throw new java.io.IOException("Cannot open performance");
                pendingPatch=PerformanceFile.read(in);applyPatch();
            }catch(java.io.IOException e){toast(e.getMessage());}
            return;
        }
        if(request==OPEN_MODEL){
            try(java.io.InputStream in=getContentResolver().openInputStream(data.getData())){
                if(in==null)throw new java.io.IOException("Cannot open model");
                pendingModel=ModelFile.read(in);applyModel();
            }catch(java.io.IOException e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}
            return;
        }
        if(request!=OPEN_FRAMES)return;
        try(java.io.InputStream in=getContentResolver().openInputStream(data.getData())){
            if(in==null)throw new java.io.IOException("Cannot open file");
            pendingFrames=FrameWav.read(in);applyFrames();
        }catch(java.io.IOException e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void applyVenom(){
        if(synth==null||pendingVenom==null)return;
        byte[] raw=pendingVenom;pendingVenom=null;
        try{synth.venom().importPatch(raw);toast("Imported locally; no hardware write");}
        catch(java.io.IOException e){toast(e.getMessage());}
    }
    private void applyPatch(){
        if(synth==null||pendingPatch==null)return;
        byte[] raw=pendingPatch;pendingPatch=null;
        new android.app.AlertDialog.Builder(this).setMessage("Import performance? Replaces current patch and clears notes. User ROM/model files and MIDI mappings remain unchanged.")
            .setPositiveButton("Import",(d,w)->{if(synth!=null)try{synth.importPerformance(raw);refresh();}catch(java.io.IOException e){toast(e.getMessage());}})
            .setNegativeButton("Cancel",null).show();
    }
    private void applyModel(){
        if(synth==null||pendingModel==null)return;
        byte[] raw=pendingModel;pendingModel=null;
        try{synth.importModel(raw);Toast.makeText(this,"Decoder loaded; running audio restarted",Toast.LENGTH_LONG).show();}
        catch(java.io.IOException e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void applyFrames(){
        if(synth==null||pendingFrames==null)return;
        short[] frames=pendingFrames;pendingFrames=null;
        try{synth.importFrames(frames);Toast.makeText(this,"User frames loaded; running audio restarted",Toast.LENGTH_LONG).show();}
        catch(java.io.IOException e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void release(int c){if(audition[c]){audition[c]=false;if(synth!=null)synth.send(0x80|c,48+c*5,0);}}
    private static void updateText(TextView v,String value){if(!android.text.TextUtils.equals(v.getText(),value))v.setText(value);}
    private void refresh(){
        if(synth==null){status.setText("Service connecting");return;}
        updateText(status,synth.status());updateText(midiStatus,synth.midiStatus());updateText(performanceStatus,synth.routingStatus()+(synth.evolving()?"\n"+synth.evolutionStatus():""));updateText(memoryStatus,synth.memoryStatus());
        boolean showScope=synth.scopeVisible();float[] trace=showScope?synth.scope():null;
        for(int c=0;c<4;c++){
            int[] p=synth.part(c);
            int visibility=showScope?View.VISIBLE:View.GONE;
            if(scopes[c].getVisibility()!=visibility)scopes[c].setVisibility(visibility);
            if(showScope)scopes[c].update(trace,c);updateText(matrixRows[c],matrixText(c,p));
            updateText(engines[c],names[p[0]]+(p[0]==6?" / "+Program.SOURCES[p[9]]:""));
            int ch=synth.channel(c);updateText(partLabels[c],"PART "+(c+1)+" / "+(ch==0?"MIDI off":ch==16&&synth.remoteBank()?"MIDI reserved":"MIDI CH "+ch));
            for(int k=0;k<4;k++)updateText(ccLabels[c][k],CC_NAMES[k]+" · CC"+synth.mappedCC(c,k)+" · "+p[k+1]);
            for(int k=0;k<4;k++)if(!touching[c][k]&&sliders[c][k].getProgress()!=p[k+1])sliders[c][k].setProgress(p[k+1]);
        }
    }
    private void button(LinearLayout root,String label,Runnable r){Button b=new Button(this);b.setText(label);b.setOnClickListener(v->r.run());root.addView(b);}
    private void slider(LinearLayout root,int c,int k,String name){
        TextView l=label(name,12,MUTED);ccLabels[c][k]=l;root.addView(l);
        SeekBar bar=new SeekBar(this);bar.setMax(127);sliders[c][k]=bar;
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(PART_COLOR[c]));bar.setThumbTintList(android.content.res.ColorStateList.valueOf(PART_COLOR[c]));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int val,boolean user){if(user&&synth!=null)synth.edit(c,k+1,val);}
            public void onStartTrackingTouch(SeekBar b){touching[c][k]=true;}
            public void onStopTrackingTouch(SeekBar b){touching[c][k]=false;if(synth!=null)synth.save();}
        });root.addView(bar,new LinearLayout.LayoutParams(-1,dp(38)));
    }
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(!focus){typing.releaseAll();for(int c=0;c<4;c++)release(c);}}
    @Override protected void onStart(){
        super.onStart();
        keyboardManager=getSystemService(InputManager.class);
        if(keyboardManager!=null)keyboardManager.registerInputDeviceListener(typingDevices,ui);
        bound=bindService(new Intent(this,SynthService.class),conn,BIND_AUTO_CREATE);ui.post(poll);
    }
    @Override protected void onResume(){super.onResume();typingResumed=true;}
    @Override protected void onPause(){typingResumed=false;typing.releaseAll();super.onPause();}
    @Override protected void onStop(){
        typing.releaseAll();
        if(keyboardManager!=null){keyboardManager.unregisterInputDeviceListener(typingDevices);keyboardManager=null;}
        suspendVenomDialog();
        for(int c=0;c<4;c++)release(c);
        if(synth!=null){synth.setScopeClientVisible(false);synth.save();}ui.removeCallbacks(poll);
        if(bound){unbindService(conn);bound=false;}synth=null;super.onStop();
    }
    @Override protected void onDestroy(){
        suspendVenomDialog();
        super.onDestroy();
    }
}
