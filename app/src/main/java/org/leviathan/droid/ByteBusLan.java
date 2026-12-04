package org.leviathan.droid;

import java.io.IOException;
import java.net.*;
import java.nio.*;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** ByteBus LAN v1: opt-in private IPv4 state transport. Socket worker only.
 * Input values: -1 local/no alias, -2 remote selected but disconnected, 0..255 valid. */
final class ByteBusLan {
    static final int SIZE=40;
    static byte[] healthWire(int flags,int stream,long session,long seq,long micros,long received,long[] metrics){
        long callbacks=-1,misses=-1;int xruns=-1,load=-1;
        if(metrics!=null&&metrics.length==4){
            callbacks=metrics[0]>=0?metrics[0]:-1;
            misses=metrics[1]>=0?metrics[1]:-1;
            xruns=metrics[2]>=0&&metrics[2]<0xffffffffL?(int)metrics[2]:-1;
            load=metrics[3]>=0&&metrics[3]<=4000?(int)metrics[3]:-1;
        }
        return ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
            .put(new byte[]{'B','B','C','1'}).put((byte)3).put((byte)flags).putShort((short)stream)
            .putLong(session).putLong(seq).putLong(micros).putLong(received)
            .putLong(callbacks).putLong(misses).putInt(xruns).putInt(load).array();
    }
    static final long LEASE=750_000_000L, PERIOD=40_000_000L;
    static final class Frame {
        final int word,stream;
        final long session,seq,publications,micros;
        Frame(int w,int st,long s,long q,long p,long t){word=w;stream=st;session=s;seq=q;publications=p;micros=t;}
        byte[] encode(){
            if(word< -1||word>255||stream<1||stream>65535||session<=0||seq<=0||publications<0||micros<0)
                throw new IllegalArgumentException("Invalid ByteBus frame");
            return ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN)
                .put(new byte[]{'B','B','L','1'}).put((byte)(word>=0?1:0)).put((byte)Math.max(word,0))
                .putShort((short)stream).putLong(session).putLong(seq).putLong(publications).putLong(micros).array();
        }
        static Frame decode(byte[] raw,int len){
            if(len!=SIZE||raw.length<len||raw[0]!='B'||raw[1]!='B'||raw[2]!='L'||raw[3]!='1')return null;
            int flag=raw[4]&255,w=raw[5]&255;
            if(flag>1||(flag==0&&w!=0))return null;
            ByteBuffer b=ByteBuffer.wrap(raw,6,SIZE-6).order(ByteOrder.LITTLE_ENDIAN);
            int stream=b.getShort()&65535;long session=b.getLong(),seq=b.getLong(),p=b.getLong(),t=b.getLong();
            if(stream==0||session<=0||seq<=0||p<0||t<0)return null;
            return new Frame(flag==1?w:-1,stream,session,seq,p,t);
        }
    }
    static final class Receiver {
        private Frame last;
        private long at;
        private final long[] retired=new long[64];
        private int cursor;
        boolean accept(Frame f,long now){
            if(last!=null){
                if(last.session==f.session){
                    if(f.seq<=last.seq||f.publications<last.publications||f.micros<last.micros)return false;
                }else{
                    if(now-at<LEASE)return false;
                    for(long old:retired)if(old==f.session)return false;
                    retired[cursor++&63]=last.session;
                }
            }
            last=f;at=now;return true;
        }
        int word(long now){return last!=null&&now-at<LEASE?last.word:-1;}
    }
    static InetSocketAddress endpoint(String s)throws IOException{
        int colon=s.lastIndexOf(':');if(colon<1)throw new IOException("Expected private IPv4:port");
        String[] fields=s.substring(0,colon).split("\\.",-1);if(fields.length!=4)throw new IOException("IPv4 required");
        byte[] ip=new byte[4];
        for(int i=0;i<4;i++){
            if(!fields[i].matches("[0-9]{1,3}"))throw new IOException("Invalid IPv4");
            int n=Integer.parseInt(fields[i]);if(n>255)throw new IOException("Invalid IPv4");ip[i]=(byte)n;
        }
        int a=ip[0]&255,b=ip[1]&255;
        if(!(a==10||a==127||(a==172&&b>=16&&b<=31)||(a==192&&b==168)||(a==169&&b==254)))
            throw new IOException("Private IPv4/loopback/link-local only");
        String p=s.substring(colon+1);if(!p.matches("[0-9]{1,5}"))throw new IOException("Invalid port");
        int port=Integer.parseInt(p);if(port<1||port>65535)throw new IOException("Invalid port");
        return new InetSocketAddress(InetAddress.getByAddress(ip),port);
    }
    static final class Fields {
        static final Fields DEFAULT=new Fields("127.0.0.1:9489","127.0.0.1:9488",3,2);
        final String local,peer;
        final int tx,rx;
        Fields(String l,String p,int t,int r){local=l;peer=p;tx=t;rx=r;}
        static Fields validate(String local,String peer,int tx,int rx)throws IOException{
            String l=local==null?"":local.trim(),p=peer==null?"":peer.trim();
            InetSocketAddress a=endpoint(l),b=endpoint(p);
            if(a.equals(b)||tx<1||tx>65535||rx<1||rx>65535)
                throw new IOException("Distinct endpoints, streams 1–65535, register 1–4 required");
            return new Fields(l,p,tx,rx);
        }
        static Fields restore(String local,String peer,int tx,int rx){
            try{return validate(local,peer,tx,rx);}
            catch(IOException|RuntimeException e){return DEFAULT;}
        }
    }
    private final IntUnaryOperator source;
    private final IntConsumer input;
    private final Consumer<Boolean> enable;
    private final Consumer<Fields> persist;
    private volatile Supplier<long[]> healthMetrics=()->null;
    void setHealthMetrics(Supplier<long[]> supplier){healthMetrics=supplier==null?()->null:supplier;}
    private volatile Fields fields;
    private volatile Session active;
    private volatile String status="Off";
    private static final class Reading {
        final int word;final long at;
        Reading(int w,long t){word=w;at=t;}
    }
    private static final class Session {
        final DatagramSocket socket;final InetSocketAddress peer;final int tx,rx,reg;final boolean internal,venom;
        final long id,start=System.nanoTime();
        volatile Reading reading=new Reading(-1,0);
        Session(DatagramSocket socket,InetSocketAddress peer,int tx,int rx,int reg,boolean internal,boolean venom,long id){
            this.socket=socket;this.peer=peer;this.tx=tx;this.rx=rx;this.reg=reg;this.internal=internal;this.venom=venom;this.id=id;
        }
        int word(){Reading r=reading;return System.nanoTime()-r.at<LEASE?r.word:-1;}
    }
    ByteBusLan(IntUnaryOperator source,IntConsumer input,Consumer<Boolean> enable){
        this(source,input,enable,Fields.DEFAULT,f->{});
    }
    ByteBusLan(IntUnaryOperator source,IntConsumer input,Consumer<Boolean> enable,Fields initial,Consumer<Fields> persist){
        this.source=source;this.input=input;this.enable=enable;
        this.fields=initial==null?Fields.DEFAULT:initial;
        this.persist=persist==null?f->{}:persist;
    }
    Fields fields(){return fields;}
    int activeRegister(){Session s=active;return s==null?0:s.reg;}
    boolean activeInternal(){Session s=active;return s!=null&&s.internal;}
    boolean activeVenom(){Session s=active;return s!=null&&s.venom;}
    String status(){return status;}
    boolean running(){return active!=null;}
    int venomInput(){Session s=active;return s==null||!s.venom?-1:(s.word()<0?-2:s.word());}
    synchronized void start(String local,String peer,int tx,int rx,int reg,boolean internal,boolean venom)throws IOException{
        Fields f=Fields.validate(local,peer,tx,rx);
        if(reg<0||reg>3)throw new IOException("Distinct endpoints, streams 1–65535, register 1–4 required");
        fields=f;persist.accept(f);
        InetSocketAddress a=endpoint(f.local),b=endpoint(f.peer);
        stop();
        DatagramSocket socket=new DatagramSocket(null);
        try{socket.bind(a);socket.connect(b);socket.setSoTimeout(10);}
        catch(IOException|RuntimeException e){socket.close();throw e;}
        long id=new SecureRandom().nextLong()&Long.MAX_VALUE;if(id==0)id=1;
        Session s=new Session(socket,b,tx,rx,reg,internal,venom,id);
        active=s;enable.accept(true);input.accept(internal?-2:-1);status="Listening";
        Thread worker=new Thread(()->loop(s),"ByteBusLAN");worker.setDaemon(true);worker.start();
    }
    synchronized void stop(){
        Session old=active;active=null;
        input.accept(-1);enable.accept(false);
        if(old!=null)old.socket.close();status="Off";
    }
    private void received(Session s,int word,long now){
        synchronized(this){
            if(active!=s)return;
            s.reading=new Reading(word,now);
            if(s.internal)input.accept(word<0?-2:word);
        }
    }
    private void loop(Session s){
        Receiver receiver=new Receiver();long seq=0,next=0,healthSeq=0,nextHealth=0,accepted=0;int lastRx=-1;boolean healthRequested=false;
        byte[] bytes=new byte[65];DatagramPacket incoming=new DatagramPacket(bytes,bytes.length);
        try{
            while(active==s){
                long now=System.nanoTime();
                if(now>=next){
                    int local=source.applyAsInt(s.reg);
                    byte[] out=new Frame(local,s.tx,s.id,++seq,0,Math.max(0,(now-s.start)/1000)).encode();
                    try{s.socket.send(new DatagramPacket(out,out.length,s.peer));}catch(PortUnreachableException ignored){}
                    next=now+PERIOD;
                    if(active==s)status="TX "+format(local)+" / RX "+format(s.word());
                }
                try{
                    incoming.setLength(bytes.length);s.socket.receive(incoming);
                    if(incoming.getSocketAddress().equals(s.peer)&&incoming.getLength()==40
                        &&bytes[0]=='B'&&bytes[1]=='B'&&bytes[2]=='Q'&&bytes[3]=='1'&&bytes[4]==0&&bytes[5]==0){
                        ByteBuffer probe=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
                        boolean reserved=true;
                        for(int i=16;i<40;i++)if(bytes[i]!=0)reserved=false;
                        if(reserved&&(probe.getShort(6)&65535)==s.tx&&probe.getLong(8)==s.id)healthRequested=true;
                    }
                    Frame f=Frame.decode(bytes,incoming.getLength());
                    long received=System.nanoTime();
                    if(f!=null&&incoming.getSocketAddress().equals(s.peer)&&f.stream==s.rx&&receiver.accept(f,received)){
                        if(accepted<Long.MAX_VALUE)accepted++;
                        lastRx=f.word;received(s,f.word,received);
                    }
                }catch(SocketTimeoutException|PortUnreachableException ignored){}
                if(lastRx>=0&&receiver.word(System.nanoTime())<0){lastRx=-1;received(s,-1,System.nanoTime());}
                now=System.nanoTime();
                if(healthRequested&&now>=nextHealth&&active==s){
                    healthRequested=false;
                    nextHealth=now+1_000_000_000L;
                    if(healthSeq<Long.MAX_VALUE)healthSeq++;
                    long[] metrics=null;
                    try{metrics=healthMetrics.get();}catch(RuntimeException ignored){}
                    int flags=(s.internal||s.venom?1:0)|(receiver.word(now)>=0?2:0);
                    byte[] health=healthWire(flags,s.tx,s.id,healthSeq,Math.max(0,(now-s.start)/1000),accepted,metrics);
                    try{s.socket.send(new DatagramPacket(health,health.length,s.peer));}catch(IOException ignored){}
                }
            }
        }catch(IOException|RuntimeException e){
            synchronized(this){if(active==s){stop();status="LAN stopped: "+e.getClass().getSimpleName();}}
        }finally{s.socket.close();}
    }
    private static String format(int word){return word<0?"—":String.format(java.util.Locale.ROOT,"%02X",word);}
}
