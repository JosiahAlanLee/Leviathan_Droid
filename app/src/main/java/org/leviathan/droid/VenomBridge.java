package org.leviathan.droid;

import android.app.*;
import android.media.midi.*;
import android.os.*;
import java.io.*;
import java.util.*;
import org.leviathan.venom.Protocol;
import org.leviathan.venom.Parameters;

/** Optional independent Venom MIDI connection. All wire traffic and state changes
 * serialized on one worker; UI reads immutable published snapshots. */
final class VenomBridge {
    static final String[] SOURCES={"Off","Part 1 envelope","Part 2 envelope","Part 3 envelope","Part 4 envelope",
        "Part 1 tap","Part 2 tap","Part 3 tap","Part 4 tap","Part 1 logistic","Part 1 random","Beat LFO","Register 1","Register 2","Register 3","Register 4"};
    static final String[] TARGETS={"Cutoff (14-bit)","Resonance","External input","FM","Ring mod","Waveshape",
        "Osc 2 coarse/fine","Osc 3 coarse/fine","LFO 1 rate","LFO 2 rate","Env 1 decay","Env 2 decay","Aux 1 send","Aux 2 send","Matrix 1 depth","Matrix 2 depth"};
    private final MidiManager midi;
    private final ByteBusLan lan;
    private final HandlerThread thread=new HandlerThread("VenomTX");
    private final Handler worker;
    private final Handler main=new Handler(Looper.getMainLooper());
    private MidiDevice txDevice,rxDevice;
    private MidiInputPort tx;
    private MidiOutputPort rx;
    private int txEpoch,rxEpoch,readEpoch,id=127,channel=0,drone=-1,droneChannel=0;
    private boolean verified=false,armed=false,pending=false,active=false;
    private volatile boolean closed=false;
    private byte[] patch;
    private final int[][] routes={{0,0,64,24},{0,0,64,24},{0,0,64,24},{0,0,64,24}};
    private final Modulation mod=new Modulation();
    private final float[] bus=new float[15];
    private final byte[] packet=new byte[96];
    private String status="Venom disconnected",txName="",rxName="";
    static final class Snapshot {
        final byte[] patch;final int[][] routes;final int channel;final boolean verified,armed,connected,drone;final String status;
        Snapshot(byte[] p,int[][] r,int c,boolean v,boolean a,boolean conn,boolean d,String s){
            patch=p==null?null:p.clone();routes=new int[4][];for(int i=0;i<4;i++)routes[i]=r[i].clone();
            channel=c;verified=v;armed=a;connected=conn;drone=d;status=s;
        }
    }
    private volatile Snapshot published;
    VenomBridge(MidiManager m,ByteBusLan link){midi=m;lan=link;thread.start();worker=new Handler(thread.getLooper());publish();if(midi!=null)midi.registerDeviceCallback(devices,worker);}
    Snapshot snapshot(){return published;}
    private void publish(){published=new Snapshot(patch,routes,channel,verified,armed,tx!=null&&rx!=null,drone>=0,status+" | TX "+(txName.isEmpty()?"—":txName)+" | RX "+(rxName.isEmpty()?"—":rxName));}
    private void say(String s){status=s;publish();}
    private void post(Runnable r){if(!closed)worker.post(()->{if(!closed)r.run();});}
    private static void close(Closeable c){if(c!=null)try{c.close();}catch(IOException ignored){}}
    private final MidiManager.DeviceCallback devices=new MidiManager.DeviceCallback(){
        @Override public void onDeviceRemoved(MidiDeviceInfo d){if((txDevice!=null&&txDevice.getInfo().getId()==d.getId())||(rxDevice!=null&&rxDevice.getInfo().getId()==d.getId()))disconnectInternal();}
    };
    private static String name(MidiDeviceInfo d){return d.getProperties().getString(MidiDeviceInfo.PROPERTY_NAME,"MIDI");}
    void choose(Activity host,boolean sending){
        if(midi==null)return;
        List<MidiDeviceInfo> ds=new ArrayList<>();List<Integer> ps=new ArrayList<>();List<String> names=new ArrayList<>();
        for(MidiDeviceInfo d:midi.getDevices())for(MidiDeviceInfo.PortInfo p:d.getPorts())
            if(p.getType()==(sending?MidiDeviceInfo.PortInfo.TYPE_INPUT:MidiDeviceInfo.PortInfo.TYPE_OUTPUT)){
                ds.add(d);ps.add(p.getPortNumber());names.add(name(d)+" / "+p.getPortNumber()+" "+p.getName());
            }
        if(names.isEmpty()){new AlertDialog.Builder(host).setMessage("No available MIDI endpoints").setPositiveButton("Close",null).show();return;}
        new AlertDialog.Builder(host).setTitle(sending?"To Venom DIN IN":"From Venom DIN OUT")
            .setItems(names.toArray(new String[0]),(d,i)->post(()->open(ds.get(i),ps.get(i),sending))).show();
    }
    private void open(MidiDeviceInfo info,int port,boolean sending){
        lockAndRestore();verified=false;pending=false;readEpoch++;id=127;
        int token;
        if(sending){token=++txEpoch;close(tx);close(txDevice);tx=null;txDevice=null;txName="";}
        else{token=++rxEpoch;close(rx);close(rxDevice);rx=null;rxDevice=null;rxName="";}
        say("Opening MIDI port");
        midi.openDevice(info,d->{
            if(closed||(sending?txEpoch:rxEpoch)!=token){close(d);return;}
            if(d==null){say("MIDI open failed");return;}
            if(sending){MidiInputPort p=d.openInputPort(port);if(p==null){close(d);say("TX unavailable (possibly owned by another app)");return;}tx=p;txDevice=d;txName=name(info)+"/"+port;}
            else{
                MidiOutputPort p=d.openOutputPort(port);if(p==null){close(d);say("RX unavailable");return;}rx=p;rxDevice=d;rxName=name(info)+"/"+port;
                Protocol.Framer framer=new Protocol.Framer();
                p.connect(new MidiReceiver(){@Override public void onSend(byte[] data,int offset,int count,long stamp){
                    // MIDI callbacks may be concurrent. Frame here; enqueue only complete SysEx.
                    synchronized(framer){framer.accept(data,offset,count,msg->post(()->{if(rxEpoch==token)receive(msg);}));}
                }});
            }
            say("Select both ports, then Read Single");
        },worker);
    }
    private boolean send(byte[] bytes,int count){
        if(tx==null)return false;
        try{tx.send(bytes,0,count);return true;}catch(IOException e){
            armed=false;verified=false;pending=false;drone=-1;mod.reset();
            NativeAudio.setModBusEnabled(false);close(tx);close(txDevice);tx=null;txDevice=null;txName="";
            say("TX failed; reconnect and read");return false;
        }
    }
    private boolean send(byte[] bytes){return send(bytes,bytes.length);}
    void read(){post(()->{
        if(tx==null||rx==null){say("Select both MIDI directions");return;}
        lockAndRestore();verified=false;pending=true;int token=++readEpoch;
        if(!send(Protocol.request(127))){pending=false;return;}
        say("Waiting for current Single dump");
        worker.postDelayed(()->{if(pending&&readEpoch==token){pending=false;say("No valid Single dump; check ports and Single mode");}},3000);
    });}
    private void receive(byte[] data){
        if(!pending||!Protocol.header(data))return;
        try{
            byte[] next=Protocol.readSingle(data);
            pending=false;readEpoch++;id=data[5]&127;
            if(!send(Protocol.cancel(id)))return;
            patch=next;verified=true;armed=false;say("Single received; arm to enable live writes");
        }catch(IOException e){say("Ignored dump: "+e.getMessage());}
    }
    void arm(boolean on){post(()->{
        if(!on){lockAndRestore();say("Writes locked");return;}
        if(!verified||patch==null||tx==null||rx==null||pending){say("Read a live patch before arming");return;}
        armed=true;mod.reset();NativeAudio.setModBusEnabled(true);worker.removeCallbacks(tick);worker.post(tick);say("Writes armed");
    });}
    private void noteOff(){
        if(drone>=0){int note=drone,ch=droneChannel;drone=-1;send(new byte[]{(byte)(0x80|ch),(byte)note,0});}
    }
    private void lockAndRestore(){
        worker.removeCallbacks(tick);
        NativeAudio.setModBusEnabled(false);
        if(armed&&tx!=null&&patch!=null){int n=mod.restore(patch,channel,packet);if(n>0)send(packet,n);}
        noteOff();armed=false;mod.reset();
    }
    void panic(){post(()->{lockAndRestore();say("Venom stopped; writes locked");});}
    void disconnect(){post(this::disconnectInternal);}
    private void disconnectInternal(){
        lockAndRestore();verified=false;pending=false;readEpoch++;txEpoch++;rxEpoch++;id=127;
        close(tx);close(rx);close(txDevice);close(rxDevice);tx=null;rx=null;txDevice=null;rxDevice=null;txName="";rxName="";
        say("Venom disconnected");
    }
    void shutdown(){
        closed=true;worker.post(()->{disconnectInternal();if(midi!=null)midi.unregisterDeviceCallback(devices);thread.quitSafely();});
    }
    void channel(int ch){post(()->{if(ch<0||ch>15)return;lockAndRestore();channel=ch;verified=false;say("Channel changed; read current and re-arm");});}
    void drone(boolean on){post(()->{
        if(!on){noteOff();publish();return;}
        if(!armed||!verified||tx==null){say("Arm writes before opening gate");return;}
        noteOff();if(send(new byte[]{(byte)(0x90|channel),60,100})){drone=60;droneChannel=channel;publish();}
    });}
    void edit(Parameters.Param param,int value){post(()->{
        if(patch==null||!Parameters.allowed(param,value)){say("No patch or invalid parameter");return;}
        if(verified&&!armed){say("Read patch locked; arm before editing");return;}
        int a=param.address;
        if(armed){
            int n=mod.restore(patch,channel,packet);if(n>0&&!send(packet,n))return;
            boolean ok=a==106?send(Protocol.parameter(id,106,value>>>7))&&send(Protocol.parameter(id,107,value&127)):send(Protocol.parameter(id,a,value));
            if(!ok){verified=false;armed=false;publish();return;}
        }
        if(a==106){patch[106]=(byte)(value>>>7);patch[107]=(byte)(value&127);}else patch[a]=(byte)value;
        say(armed?"Parameter sent; read back to verify":"Offline edit");
    });}
    void external(boolean usb,boolean mute){post(()->{
        if(!armed||!verified||patch==null){say("Read and arm before routing");return;}
        int n=mod.restore(patch,channel,packet);if(n>0&&!send(packet,n))return;
        int[] addrs=mute?new int[]{104,103,100,101,102}:new int[]{104,103};
        int[] values=mute?new int[]{usb?6:3,64,0,0,0}:new int[]{usb?6:3,64};
        for(int i=0;i<addrs.length;i++){
            if(!send(Protocol.parameter(id,addrs[i],values[i])))return;
            patch[addrs[i]]=(byte)values[i];
        }
        say("External source selected; dry USB monitor remains unchanged");
    });}
    void route(int index,int src,int target,int depth,int slew){post(()->{
        if(index<0||index>=4||src<0||src>15||target<0||target>15||depth<0||depth>127||slew<0||slew>127)return;
        routes[index]=new int[]{src,target,depth,slew};publish();
    });}
    private final Runnable tick=new Runnable(){public void run(){
        if(!armed||!verified||patch==null||tx==null)return;
        boolean local=NativeAudio.modBus(bus);
        if(!local)Arrays.fill(bus,Float.NaN);
        int network=lan.venomInput();
        if(network!=-1)bus[14]=network>=0?network/127.5f-1f:Float.NaN;
        if(local||network>=0){
            int n=mod.compute(bus,routes,patch,channel,packet);if(n>0&&!send(packet,n))return;
        }else {int n=mod.restore(patch,channel,packet);if(n>0&&!send(packet,n))return;}
        if(armed)worker.postDelayed(this,40); // max 25 Hz; no SysEx/CC interleaving
    }};
    void importPatch(byte[] data)throws IOException{
        byte[] raw=Protocol.readSingle(data);
        post(()->{lockAndRestore();pending=false;readEpoch++;patch=raw;verified=false;say("Imported offline; explicit push only");});
    }
    byte[] exportPatch()throws IOException{Snapshot s=snapshot();if(s.patch==null)throw new IOException("No Venom patch");return Protocol.single(127,s.patch);}
    // Full dump needs explicit user confirmation and both connected ports.
    // No auto upload on connect, import or performance recall.
    void push(){post(()->{
        if(patch==null||tx==null||rx==null){say("Patch and both ports required");return;}
        lockAndRestore();verified=false;pending=false;readEpoch++;
        if(send(Protocol.single(id,patch)))say("Single edit buffer sent; read back and re-arm");
    });}
    byte[] encode(int[][] parts)throws IOException{Snapshot s=snapshot();return PerformanceFile.encodeHybrid(parts,s.patch,s.routes,s.channel);}
    void recall(PerformanceFile.Hybrid s){post(()->{
        lockAndRestore();verified=false;pending=false;readEpoch++;patch=s.patch==null?null:s.patch.clone();channel=s.channel;
        for(int i=0;i<4;i++)routes[i]=s.patch==null?new int[]{0,0,64,24}:s.routes[i].clone();
        say("Performance recalled locally; no hardware patch sent");
    });}
}
