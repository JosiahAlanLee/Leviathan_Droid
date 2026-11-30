package org.leviathan.droid;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class MainActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private SynthService synth;
    private boolean bound=false;
    private TextView status,midiStatus,performanceStatus,memoryStatus;
    private final TextView[] partLabels=new TextView[4];
    private final TextView[][] ccLabels=new TextView[4][4];
    private static final String[] CC_NAMES={"Alpha","Beta","Beat tremolo","Level"};
    private int displayedBank=0;
    private final Button[] engines=new Button[4];
    private final SeekBar[][] sliders=new SeekBar[4][4];
    private final boolean[][] touching=new boolean[4][4];
    private final boolean[] audition=new boolean[4];
    private final String[] names=Program.ENGINES;
    private static final int OPEN_FRAMES=77,OPEN_MODEL=78,OPEN_PATCH=79,SAVE_PATCH=80;
    private final ServiceConnection conn=new ServiceConnection(){
        public void onServiceConnected(ComponentName name,IBinder b){synth=((SynthService.LocalBinder)b).get();applyFrames();applyModel();applyPatch();refresh();}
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
        performanceStatus=new TextView(this);root.addView(performanceStatus);
        memoryStatus=new TextView(this);root.addView(memoryStatus);
        if(saved!=null){pendingPatch=saved.getByteArray("pendingPatch");exportPatch=saved.getByteArray("exportPatch");displayedBank=saved.getInt("bank",0);}
        button(root,"Start instrument",()->startForegroundService(new Intent(this,SynthService.class).setAction(SynthService.START)));
        button(root,"Stop instrument",()->startService(new Intent(this,SynthService.class).setAction(SynthService.STOP)));
        button(root,"Panic",()->{if(synth!=null)synth.panic();});
        button(root,"Select MIDI source",()->{if(synth!=null)synth.chooseMidi(this);});
        button(root,"Select audio output",()->{if(synth!=null)synth.chooseAudio(this);});
        button(root,"Import 16-frame WAV",()->{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent,OPEN_FRAMES);
        });
        button(root,"Import neural decoder (.ldn)",()->{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent,OPEN_MODEL);
        });
        button(root,"Restore factory decoder",()->{
            if(synth!=null)new android.app.AlertDialog.Builder(this).setMessage("Restore factory decoder? Running audio restarts.")
                .setPositiveButton("Restore",(d,w)->{if(synth!=null)synth.factoryModel();})
                .setNegativeButton("Cancel",null).show();
        });
        button(root,"Coupled performances",()->{
            if(synth==null)return;
            new android.app.AlertDialog.Builder(this).setTitle("Load performance (clears notes)")
                .setItems(CoupledPresets.NAMES,(d,i)->new android.app.AlertDialog.Builder(this)
                    .setMessage("Replace "+(i==3?"coupling routes":"the current performance")+"? Running audio will restart.")
                    .setPositiveButton("Load",(dd,w)->{if(synth!=null){synth.loadCoupledPreset(i);refresh();}})
                    .setNegativeButton("Cancel",null).show()).show();
        });
        button(root,"Evolution lab",()->{if(synth!=null)evolutionDialog();});
        button(root,"Performance banks (64 slots)",()->{if(synth!=null)bankDialog();});
        button(root,"MIDI bank control",()->{
            if(synth==null)return;
            boolean next=!synth.remoteBank();
            new android.app.AlertDialog.Builder(this).setMessage(next?"Reserve MIDI channel 16 for bank/slot recall? This clears notes.":"Disable channel 16 bank control? This clears notes.")
                .setPositiveButton(next?"Enable":"Disable",(d,w)->{if(synth!=null)synth.setRemoteBank(next);}).setNegativeButton("Cancel",null).show();
        });
        button(root,"Import performance (.ldp)",()->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i,OPEN_PATCH);
        });
        button(root,"Export current performance (.ldp)",()->{
            if(synth==null)return;
            try{
                exportPatch=synth.exportPerformance();
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE,"leviathan-performance.ldp");
                startActivityForResult(i,SAVE_PATCH);
            }catch(java.io.IOException e){toast(e.getMessage());}
        });
        button(root,"Save performance",()->{if(synth!=null){if(synth.evolving())toast("Accept or cancel the evolution audition first");else{synth.save();Toast.makeText(this,"Saved",Toast.LENGTH_SHORT).show();}}});
        for(int ch=0;ch<4;ch++){
            final int c=ch;
            TextView label=new TextView(this);partLabels[ch]=label;label.setText("PART "+(ch+1)+" / MIDI CH "+(ch+1));label.setTextSize(18);root.addView(label);
            Button select=new Button(this);engines[ch]=select;
            select.setText(names[ch]);
            select.setOnClickListener(v->{
                if(synth==null)return;
                new android.app.AlertDialog.Builder(this).setTitle("Part "+(c+1)+" engine")
                    .setItems(names,(dialog,pos)->{if(synth!=null){synth.edit(c,0,pos);synth.save();refresh();}}).show();
            });root.addView(select);
            button(root,"Program / macro matrix",()->{if(synth!=null)programDialog(c);});
            button(root,"Coupling / registers",()->{if(synth!=null)couplingDialog(c);});
            button(root,"Audio memory / resynthesis",()->{if(synth!=null)memoryDialog(c);});
            button(root,"MIDI channel / learn",()->{if(synth!=null)midiDialog(c);});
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
        TextView t=new TextView(this);t.setText(label+" "+initial);box.addView(t);
        SeekBar b=new SeekBar(this);b.setMax(127);b.setProgress(initial);
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user){
                t.setText(label+" "+value);if(user&&synth!=null)synth.edit(c,k,value);
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });box.addView(b);
    }
    private short[] pendingFrames;
    private byte[] pendingModel,pendingPatch,exportPatch;
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putByteArray("pendingPatch",pendingPatch);b.putByteArray("exportPatch",exportPatch);b.putInt("bank",displayedBank);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null){if(request==SAVE_PATCH)exportPatch=null;return;}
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
    private void refresh(){
        if(synth==null){status.setText("Service connecting");return;}
        status.setText(synth.status());midiStatus.setText(synth.midiStatus());performanceStatus.setText(synth.routingStatus()+(synth.evolving()?"\n"+synth.evolutionStatus():""));memoryStatus.setText(synth.memoryStatus());
        for(int c=0;c<4;c++){
            int[] p=synth.part(c);
            engines[c].setText(names[p[0]]);
            int ch=synth.channel(c);partLabels[c].setText("PART "+(c+1)+" / "+(ch==0?"MIDI off":ch==16&&synth.remoteBank()?"MIDI reserved":"MIDI CH "+ch));
            for(int k=0;k<4;k++)ccLabels[c][k].setText(CC_NAMES[k]+" / CC"+synth.mappedCC(c,k));
            for(int k=0;k<4;k++)if(!touching[c][k])sliders[c][k].setProgress(p[k+1]);
        }
    }
    private void button(LinearLayout root,String label,Runnable r){Button b=new Button(this);b.setText(label);b.setOnClickListener(v->r.run());root.addView(b);}
    private void slider(LinearLayout root,int c,int k,String name){
        TextView l=new TextView(this);ccLabels[c][k]=l;l.setText(name);root.addView(l);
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
