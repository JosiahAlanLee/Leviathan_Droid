package org.leviathan.droid;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
public final class ByteBusLanTest{
    static void check(boolean b){if(!b)throw new AssertionError();}
    static int port()throws Exception{try(DatagramSocket s=new DatagramSocket(0,InetAddress.getLoopbackAddress())){return s.getLocalPort();}}
    static void await(java.util.function.BooleanSupplier p)throws Exception{
        long until=System.nanoTime()+2_000_000_000L;
        while(!p.getAsBoolean()&&System.nanoTime()<until)Thread.sleep(10);
        check(p.getAsBoolean());
    }
    public static void main(String[] args)throws Exception{
        byte[] health=ByteBusLan.healthWire(3,0x1234,1,2,3,4,new long[]{5,6,7,900});
        java.nio.ByteBuffer hb=java.nio.ByteBuffer.wrap(health).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        check(health.length==64&&health[0]=='B'&&health[1]=='B'&&health[2]=='C'&&health[3]=='1');
        check(health[4]==3&&health[5]==3&&(hb.getShort(6)&65535)==0x1234);
        check(hb.getLong(8)==1&&hb.getLong(16)==2&&hb.getLong(24)==3&&hb.getLong(32)==4);
        check(hb.getLong(40)==5&&hb.getLong(48)==6&&hb.getInt(56)==7&&hb.getInt(60)==900);
        byte[] absent=ByteBusLan.healthWire(0,1,1,1,0,0,null);
        for(int i=40;i<64;i++)check(absent[i]==(byte)255);
        check(ByteBusLan.Frame.decode(health,64)==null);
        byte[] vector={0x42,0x42,0x4c,0x31,1,0,0x34,0x12,1,0,0,0,0,0,0,0,2,0,0,0,0,0,0,0,3,0,0,0,0,0,0,0,4,0,0,0,0,0,0,0};
        ByteBusLan.Frame f=new ByteBusLan.Frame(0,0x1234,1,2,3,4);
        check(Arrays.equals(f.encode(),vector));check(ByteBusLan.Frame.decode(vector,40).word==0);check(ByteBusLan.Frame.decode(vector,39)==null);
        ByteBusLan.Receiver r=new ByteBusLan.Receiver();check(r.accept(f,0));check(!r.accept(f,1));check(r.word(ByteBusLan.LEASE)==-1);
        ByteBusLan.Frame other=new ByteBusLan.Frame(7,0x1234,2,1,0,0);
        check(!r.accept(other,1));check(r.accept(other,ByteBusLan.LEASE));check(!r.accept(f,ByteBusLan.LEASE*2));
        ByteBusLan.Fields restored=ByteBusLan.Fields.restore(" 192.168.1.30:9489 "," 192.168.1.31:9489 ",1,2);
        check(restored.local.equals("192.168.1.30:9489")&&restored.peer.equals("192.168.1.31:9489")&&restored.tx==1&&restored.rx==2);
        check(ByteBusLan.Fields.restore("8.8.8.8:9489","192.168.1.31:9489",1,2)==ByteBusLan.Fields.DEFAULT);
        check(ByteBusLan.Fields.restore("192.168.1.30:9489","192.168.1.30:9489",1,2)==ByteBusLan.Fields.DEFAULT);
        check(ByteBusLan.Fields.restore("192.168.1.30:9489","192.168.1.31:9489",0,2)==ByteBusLan.Fields.DEFAULT);
        AtomicInteger ai=new AtomicInteger(-1),bi=new AtomicInteger(-1),aEnable=new AtomicInteger(0),bEnable=new AtomicInteger(0),saves=new AtomicInteger(0);
        java.util.concurrent.atomic.AtomicReference<ByteBusLan.Fields> saved=new java.util.concurrent.atomic.AtomicReference<>();
        ByteBusLan a=new ByteBusLan(reg->0,ai::set,on->aEnable.set(on?1:0),restored,val->{saved.set(val);saves.incrementAndGet();});
        ByteBusLan b=new ByteBusLan(reg->165,bi::set,on->bEnable.set(on?1:0));
        // Restoring saved fields never auto-starts or enables WifiLock/lanMailbox.
        check(!a.running()&&aEnable.get()==0&&saves.get()==0&&a.fields()==restored&&!a.activeInternal()&&!a.activeVenom()&&a.activeRegister()==0);
        boolean rejected=false;try{a.start("8.8.8.8:9489","192.168.1.31:9489",1,2,0,true,false);}catch(java.io.IOException e){rejected=true;}
        check(rejected&&!a.running()&&aEnable.get()==0&&saves.get()==0&&a.fields()==restored);
        int x=port(),y=port();while(x==y)y=port();
        try{
            a.start("127.0.0.1:"+x,"127.0.0.1:"+y,1,2,2,true,true);
            b.start("127.0.0.1:"+y,"127.0.0.1:"+x,2,1,0,true,true);
            check(aEnable.get()==1&&bEnable.get()==1&&saves.get()==1&&saved.get().local.equals("127.0.0.1:"+x));
            check(a.activeRegister()==2&&a.activeInternal()&&a.activeVenom());
            await(()->ai.get()==165&&bi.get()==0);check(a.venomInput()==165&&b.venomInput()==0);
            b.stop();check(bEnable.get()==0&&!b.activeInternal()&&!b.activeVenom());
            await(()->ai.get()==-2);check(a.venomInput()==-2);
        }finally{a.stop();b.stop();}
        check(ai.get()==-1&&bi.get()==-1&&aEnable.get()==0&&bEnable.get()==0);
        check(a.fields().local.equals("127.0.0.1:"+x)&&a.fields().tx==1&&a.fields().rx==2&&a.activeRegister()==0&&!a.activeInternal());
        System.out.println("ByteBus LAN wire, receiver lease, remembered fields and lifecycle passed");
    }
}
