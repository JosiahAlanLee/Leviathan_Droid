package org.leviathan.venom;
import java.util.*;
import java.io.*;
public class ProtocolTest {
    static void check(boolean x){if(!x)throw new AssertionError();}
    static void rejects(byte[] b)throws Exception{try{Protocol.readSingle(b);throw new AssertionError("invalid accepted");}catch(IOException expected){}}
    public static void main(String[] args)throws Exception{
        check(Arrays.equals(Protocol.request(127),new byte[]{(byte)240,0,1,5,33,127,1,0,1,0,(byte)247}));
        byte[] raw=new byte[198];new Random(12).nextBytes(raw);
        byte[] wire=Protocol.single(127,raw);check(wire.length==239);check(Arrays.equals(raw,Protocol.readSingle(wire)));
        byte[] bad=wire.clone();bad[40]^=1;rejects(bad);
        bad=wire.clone();bad[7]=1;bad[237]=Protocol.checksum(bad,237);rejects(bad);
        rejects(Arrays.copyOf(wire,238));rejects(Arrays.copyOf(wire,240));
        byte[] p=Protocol.parameter(127,188,65);check(p.length==13&&p[7]==9&&p[8]==1&&p[9]==60&&p[10]==0&&p[11]==65);
        Protocol.Framer parser=new Protocol.Framer();List<byte[]> messages=new ArrayList<>();
        for(int i=0;i<wire.length;i++){
            byte[] in={wire[i],(byte)248};parser.accept(in,0,2,messages::add);
        }
        check(messages.size()==1&&Arrays.equals(messages.get(0),wire));
        for(int i=0;i<6;i++)for(Parameters.Param q:Parameters.section(i)){
            check(q.address>=0&&q.address<188);check(Parameters.allowed(q,Parameters.safeValue(q,-1)));
            check(Parameters.allowed(q,Parameters.safeValue(q,99999)));
        }
        check(Parameters.section(4).size()==48);
        check(!Parameters.allowed(Parameters.section(4).get(1),30));
        System.out.println("Venom protocol, checksum, fragmented MIDI and parameter bounds tests passed");
    }
}
