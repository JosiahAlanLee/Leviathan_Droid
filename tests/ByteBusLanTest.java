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
        byte[] vector={0x42,0x42,0x4c,0x31,1,0,0x34,0x12,1,0,0,0,0,0,0,0,2,0,0,0,0,0,0,0,3,0,0,0,0,0,0,0,4,0,0,0,0,0,0,0};
        ByteBusLan.Frame f=new ByteBusLan.Frame(0,0x1234,1,2,3,4);
        check(Arrays.equals(f.encode(),vector));check(ByteBusLan.Frame.decode(vector,40).word==0);check(ByteBusLan.Frame.decode(vector,39)==null);
        ByteBusLan.Receiver r=new ByteBusLan.Receiver();check(r.accept(f,0));check(!r.accept(f,1));check(r.word(ByteBusLan.LEASE)==-1);
        ByteBusLan.Frame other=new ByteBusLan.Frame(7,0x1234,2,1,0,0);
        check(!r.accept(other,1));check(r.accept(other,ByteBusLan.LEASE));check(!r.accept(f,ByteBusLan.LEASE*2));
        AtomicInteger ai=new AtomicInteger(-1),bi=new AtomicInteger(-1);
        ByteBusLan a=new ByteBusLan(reg->0,ai::set,b->{}),b=new ByteBusLan(reg->165,bi::set,v->{});int x=port(),y=port();while(x==y)y=port();
        try{
            a.start("127.0.0.1:"+x,"127.0.0.1:"+y,1,2,0,true,true);
            b.start("127.0.0.1:"+y,"127.0.0.1:"+x,2,1,0,true,true);
            await(()->ai.get()==165&&bi.get()==0);check(a.venomInput()==165&&b.venomInput()==0);
            b.stop();await(()->ai.get()==-2);check(a.venomInput()==-2);
        }finally{a.stop();b.stop();}
        check(ai.get()==-1&&bi.get()==-1);
        System.out.println("ByteBus LAN wire, receiver lease and bidirectional UDP passed");
    }
}
