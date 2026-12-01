package org.leviathan.venom;

import android.app.*;
import android.os.*;
import android.content.*;
import android.media.midi.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public final class MainActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private MidiManager midi;
    private MidiDevice txDevice,rxDevice;
    private MidiInputPort tx;
    private MidiOutputPort rx;
    private int txEpoch=0,rxEpoch=0,deviceId=127,section=0;
    private final Protocol.Framer framer=new Protocol.Framer();
    private byte[] patch,backup;
    private boolean synchronizedPatch=false,armed=false,pending=false;
    private int requestEpoch=0;
    private TextView status,name,ports,log;
    private LinearLayout controls;
    private Button arm;
    private final StringBuilder traffic=new StringBuilder();
    private static final int IMPORT=91,EXPORT=92;
    private static final int BG=0xff111a1e,PANEL=0xff202d32,INK=0xffdce7e6,ACCENT=0xff8ed1b9;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(INK);return t;
    }
    private Button button(LinearLayout row,String title,Runnable action,boolean weight){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextColor(INK);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff34494b));
        b.setOnClickListener(v->action.run());
        row.addView(b,weight?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2));return b;
    }
    private LinearLayout row(LinearLayout parent){
        LinearLayout r=new LinearLayout(this);parent.addView(r);return r;
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);midi=getSystemService(MidiManager.class);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(BG);root.setPadding(dp(12),dp(8),dp(12),dp(8));
        root.setOnApplyWindowInsetsListener((v,i)->{
            if(Build.VERSION.SDK_INT>=30){android.graphics.Insets s=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(dp(12)+s.left,dp(8)+s.top,dp(12)+s.right,dp(8)+s.bottom);}
            return i;
        });
        setContentView(root);TextView title=label("VENOM / EDITOR",24);title.setTextColor(ACCENT);root.addView(title);
        ports=label("MIDI disconnected",12);root.addView(ports);
        status=label("Connect both MIDI directions, put Venom in Single mode, then read its patch.",13);root.addView(status);
        LinearLayout connect=row(root);
        button(connect,"To Venom",()->choose(true),true);button(connect,"From Venom",()->choose(false),true);
        button(connect,"Disconnect",()->{closeTx();closeRx();updatePorts();},true);
        LinearLayout actions=row(root);
        button(actions,"Read current",()->request(),true);
        arm=button(actions,"Writes locked",()->{
            if(!synchronizedPatch||tx==null||rx==null){setStatus("Read a live Single patch first.");return;}
            if(armed){armed=false;refreshArm();return;}
            new AlertDialog.Builder(this).setMessage("Enable live edits of the current Single edit buffer? This may change the current sound. No bank writes.")
                .setPositiveButton("Arm",(d,w)->{armed=true;refreshArm();}).setNegativeButton("Cancel",null).show();
        },true);
        button(actions,"Files / restore",()->files(),true);
        name=label("No patch",17);root.addView(name);
        LinearLayout tabs=row(root);
        Spinner spin=new Spinner(this);spin.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,Parameters.SECTIONS));
        tabs.addView(spin,new LinearLayout.LayoutParams(0,-2,1));button(tabs,"MIDI log",()->showLog(),true);
        spin.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int i,long l){section=i;render();}
            public void onNothingSelected(android.widget.AdapterView<?> p){}
        });
        ScrollView scroll=new ScrollView(this);controls=new LinearLayout(this);controls.setOrientation(1);scroll.addView(controls);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        if(midi!=null)midi.registerDeviceCallback(devices,main);
        if(b!=null){byte[] old=b.getByteArray("patch");if(old!=null&&old.length==Protocol.SIZE)patch=old;}
        updatePorts();render();
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putByteArray("patch",patch);}
    private void setStatus(String text){status.setText(text);}
    private void refreshArm(){arm.setText(armed?"Writes armed":"Writes locked");arm.setTextColor(armed?ACCENT:INK);}
    private void invalidateSync(){synchronizedPatch=false;armed=false;pending=false;requestEpoch++;if(arm!=null)refreshArm();}
    private void append(String direction,byte[] b){
        traffic.append(direction).append(" [").append(b.length).append("] ");
        for(int i=0;i<Math.min(b.length,24);i++)traffic.append(String.format(Locale.US,"%02X ",b[i]&255));
        if(b.length>24)traffic.append("…");traffic.append('\n');
        if(traffic.length()>12000)traffic.delete(0,traffic.length()-9000);
    }
    private void showLog(){new AlertDialog.Builder(this).setTitle("SysEx traffic").setMessage(traffic.length()==0?"No messages yet":traffic.toString()).setPositiveButton("Close",null).show();}
    private static String deviceName(MidiDeviceInfo info){
        return info.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME,"MIDI device");
    }
    private static final class Choice{
        final MidiDeviceInfo info;final int port;final String name;
        Choice(MidiDeviceInfo i,MidiDeviceInfo.PortInfo p){info=i;port=p.getPortNumber();name=deviceName(i)+" / "+port+" "+(p.getName()==null?"":p.getName());}
    }
    private void choose(boolean send){
        if(midi==null){setStatus("Android MIDI unavailable");return;}
        ArrayList<Choice> list=new ArrayList<>();
        for(MidiDeviceInfo d:midi.getDevices())for(MidiDeviceInfo.PortInfo p:d.getPorts())
            if(p.getType()==(send?MidiDeviceInfo.PortInfo.TYPE_INPUT:MidiDeviceInfo.PortInfo.TYPE_OUTPUT))list.add(new Choice(d,p));
        if(list.isEmpty()){setStatus("No matching MIDI ports. Connect a bidirectional USB/DIN adapter.");return;}
        String[] labels=new String[list.size()];for(int i=0;i<labels.length;i++)labels[i]=list.get(i).name;
        new AlertDialog.Builder(this).setTitle(send?"Android output → Venom IN":"Venom OUT → Android input")
            .setItems(labels,(d,i)->open(send,list.get(i))).show();
    }
    private String txName="",rxName="";
    private void open(boolean send,Choice choice){
        if(send)closeTx();else closeRx();
        final int token=send?txEpoch:rxEpoch;
        setStatus("Opening "+choice.name);
        midi.openDevice(choice.info,d->{
            if((send?txEpoch:rxEpoch)!=token||isFinishing()||isDestroyed()){close(d);return;}
            if(d==null){setStatus("Device open failed");return;}
            if(send){
                MidiInputPort p=d.openInputPort(choice.port);if(p==null){close(d);setStatus("Output port unavailable (possibly in use)");return;}
                txDevice=d;tx=p;txName=choice.name;
            }else{
                MidiOutputPort p=d.openOutputPort(choice.port);if(p==null){close(d);setStatus("Input port unavailable");return;}
                rxDevice=d;rx=p;rxName=choice.name;
                // Independent framer per connection; no partial SysEx crosses reconnects.
                Protocol.Framer parser=new Protocol.Framer();
                p.connect(new MidiReceiver(){@Override public void onSend(byte[] data,int offset,int count,long timestamp){
                    synchronized(parser){parser.accept(data,offset,count,msg->main.post(()->{if(token==rxEpoch)receive(msg);}));}
                }});
            }
            updatePorts();setStatus("Port connected. Read current Single patch.");
        },main);
    }
    private final MidiManager.DeviceCallback devices=new MidiManager.DeviceCallback(){
        @Override public void onDeviceRemoved(MidiDeviceInfo i){
            if(txDevice!=null&&txDevice.getInfo().getId()==i.getId())closeTx();
            if(rxDevice!=null&&rxDevice.getInfo().getId()==i.getId())closeRx();
            updatePorts();
        }
    };
    private static void close(java.io.Closeable x){if(x!=null)try{x.close();}catch(IOException ignored){}}
    private void closeTx(){txEpoch++;close(tx);close(txDevice);tx=null;txDevice=null;txName="";invalidateSync();}
    private void closeRx(){rxEpoch++;close(rx);close(rxDevice);rx=null;rxDevice=null;rxName="";invalidateSync();}
    private void updatePorts(){ports.setText("TO: "+(tx==null?"—":txName)+"   FROM: "+(rx==null?"—":rxName));}
    private boolean send(byte[] data){
        if(tx==null){setStatus("No MIDI output");return false;}
        try{tx.send(data,0,data.length);append("TX",data);return true;}
        catch(IOException e){closeTx();updatePorts();setStatus("MIDI send failed");return false;}
    }
    private void request(){
        if(tx==null||rx==null){setStatus("Select both MIDI directions first");return;}
        invalidateSync();pending=true;int token=++requestEpoch;
        if(!send(Protocol.request(127))){pending=false;return;}
        setStatus("Waiting for Single edit-buffer dump…");
        main.postDelayed(()->{if(pending&&token==requestEpoch){pending=false;setStatus("No valid dump. Check DIN direction, Single mode and SysEx support.");}},3000);
    }
    private void receive(byte[] b){
        if(!Protocol.header(b))return;append("RX",b);
        if(!pending)return;
        try{
            byte[] next=Protocol.readSingle(b);pending=false;requestEpoch++;
            deviceId=b[5]&127;
            // Edisyn's firmware workaround: cancel the dump handshake rather than
            // ACK and risk repeated sends. Only after a validated requested dump.
            if(!send(Protocol.cancel(deviceId)))return;
            patch=next;backup=next.clone();synchronizedPatch=true;armed=false;refreshArm();render();
            setStatus("Single patch read and checksum verified. Arm writes to edit.");
        }catch(IOException e){setStatus("Ignored response: "+e.getMessage());}
    }
    private void render(){
        if(controls==null)return;
        controls.removeAllViews();name.setText(patch==null?"No patch":Protocol.name(patch)+" · Single edit buffer"+(synchronizedPatch?"":" / offline"));
        if(patch==null){controls.addView(label("Read a patch or import a saved .syx file.",15));return;}
        List<Parameters.Param> params=Parameters.section(section);
        int cols=getResources().getConfiguration().screenWidthDp>=900?3:getResources().getConfiguration().screenWidthDp>=580?2:1;
        LinearLayout r=null;
        for(int i=0;i<params.size();i++){
            if(i%cols==0)r=row(controls);
            Parameters.Param p=params.get(i);LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(8),dp(3),dp(8),dp(3));
            card.setBackgroundColor(PANEL);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),dp(3),dp(3),dp(3));r.addView(card,lp);
            int current=p.get(patch);
            TextView t=label(p.label+" · "+current,13);card.addView(t);
            if(p.options!=null){
                Button pick=button(card,current<p.options.length?p.options[current]:"Raw "+current,()->{
                    new AlertDialog.Builder(this).setTitle(p.label).setItems(p.options,(d,k)->{if(edit(p,k))render();}).show();
                },false);
            }else{
                SeekBar bar=new SeekBar(this);bar.setMax(p.max-p.min);bar.setProgress(Math.max(0,Math.min(p.max-p.min,current-p.min)));
                card.addView(bar);bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                    public void onProgressChanged(SeekBar b,int x,boolean user){if(user)t.setText(p.label+" · "+Parameters.safeValue(p,x+p.min));}
                    public void onStartTrackingTouch(SeekBar b){}
                    public void onStopTrackingTouch(SeekBar b){
                        int v=Parameters.safeValue(p,b.getProgress()+p.min);edit(p,v);int actual=p.get(patch);
                        t.setText(p.label+" · "+actual);b.setProgress(Math.max(0,Math.min(p.max-p.min,actual-p.min)));
                    }
                });
            }
        }
    }
    private boolean edit(Parameters.Param p,int value){
        if(patch==null||!Parameters.allowed(p,value))return false;
        if(synchronizedPatch&&!armed){setStatus("Live patch locked. Arm writes first.");return false;}
        if(armed){
            boolean ok=p.address==106?send(Protocol.parameter(deviceId,106,value/128))&&send(Protocol.parameter(deviceId,107,value%128)):
                send(Protocol.parameter(deviceId,p.address,value));
            if(!ok){invalidateSync();setStatus("Write interrupted; read current patch again");return false;}
        }
        if(p.address==106){patch[106]=(byte)(value/128);patch[107]=(byte)(value%128);}
        else patch[p.address]=(byte)value;
        setStatus(armed?"Sent "+p.label+" (unacknowledged parameter edit)":"Offline edit; not sent");return true;
    }
    private void files(){
        String[] items={"Export current .syx","Import .syx for offline inspection","Restore last read to Single edit buffer","Send offline patch to Single edit buffer"};
        new AlertDialog.Builder(this).setTitle("Patch files / restore").setItems(items,(d,i)->{
            if(i==0){
                if(patch==null){setStatus("No patch");return;}
                Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"venom-single.syx");startActivityForResult(intent,EXPORT);
            }else if(i==1){
                Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(intent,IMPORT);
            }else{
                byte[] selected=i==2?backup:patch;
                if(selected==null||tx==null||rx==null){setStatus("Patch and both ports required");return;}
                byte[] copy=selected.clone();
                new AlertDialog.Builder(this).setMessage("Replace current Single edit buffer with this patch? This does not store a bank program. Turn volume down; read back afterward to verify.")
                    .setPositiveButton("Send",(dd,w)->{
                        invalidateSync();
                        if(send(Protocol.single(deviceId,copy))){patch=copy;render();setStatus("Edit-buffer dump sent; read current patch to verify.");}
                    }).setNegativeButton("Cancel",null).show();
            }
        }).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent intent){
        super.onActivityResult(request,result,intent);
        if(result!=RESULT_OK||intent==null||intent.getData()==null)return;
        try{
            if(request==IMPORT){
                byte[] b=new byte[239];int n=0;
                try(InputStream in=getContentResolver().openInputStream(intent.getData())){
                    if(in==null)throw new IOException("Cannot open file");
                    while(n<b.length){int k=in.read(b,n,b.length-n);if(k<=0)throw new IOException("Truncated file");n+=k;}
                    if(in.read()!=-1)throw new IOException("Only a single current-buffer .syx accepted");
                }
                byte[] p=Protocol.readSingle(b);invalidateSync();patch=p;render();setStatus("Imported offline. No MIDI sent.");
            }else if(request==EXPORT){
                if(patch==null)throw new IOException("No patch");
                try(OutputStream out=getContentResolver().openOutputStream(intent.getData(),"wt")){
                    if(out==null)throw new IOException("Cannot write");out.write(Protocol.single(127,patch));
                }
                setStatus("Exported .syx");
            }
        }catch(IOException e){setStatus(e.getMessage());}
    }
    @Override protected void onDestroy(){
        closeTx();closeRx();if(midi!=null)midi.unregisterDeviceCallback(devices);main.removeCallbacksAndMessages(null);super.onDestroy();
    }
}
