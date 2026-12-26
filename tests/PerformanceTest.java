package org.leviathan.droid;
import java.util.Arrays;
import java.io.*;
import java.nio.*;
import java.util.zip.CRC32;
public class PerformanceTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    static void reject(byte[] b)throws Exception{
        try{PerformanceFile.decode(b);throw new AssertionError("bad file accepted");}catch(IOException expected){}
    }
    static void crc(byte[] b){
        CRC32 c=new CRC32();c.update(b,0,b.length-4);
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).putInt(b.length-4,(int)c.getValue());
    }
    public static void main(String[] args)throws Exception{
        check(Program.DEFAULT.length==Program.COUNT);
        int[][] p=new int[4][];
        for(int i=0;i<4;i++){p[i]=Program.DEFAULT.clone();p[i][0]=i+3;p[i][9]=6;p[i][37]=i;}
        byte[] b=PerformanceFile.encode(p);
        check(b.length==202);
        check(Arrays.deepEquals(p,PerformanceFile.decode(PerformanceFile.read(new ByteArrayInputStream(b)))));
        for(int schema=1;schema<=6;schema++){
            int n=schema==1?25:schema==2?36:schema==3?37:schema==4?38:schema==5?43:44;
            byte[] old=new byte[6+4*n+4];System.arraycopy(b,0,old,0,4);old[4]=(byte)schema;old[5]=(byte)n;
            for(int i=0;i<4;i++)System.arraycopy(b,6+i*Program.COUNT,old,6+i*n,n);
            crc(old);int[][] decoded=PerformanceFile.decode(old);
            for(int i=0;i<4;i++){for(int k=0;k<n;k++)check(decoded[i][k]==p[i][k]);for(int k=n;k<Program.COUNT;k++)check(decoded[i][k]==Program.DEFAULT[k]);}
        }
        byte[] bad=b.clone();bad[8]^=1;reject(bad);
        bad=b.clone();bad[6]=(byte)255;crc(bad);reject(bad);
        reject(Arrays.copyOf(b,b.length-1));reject(Arrays.copyOf(b,b.length+1));
        bad=b.clone();bad[4]=99;crc(bad);reject(bad);
        java.util.Set<String> slots=new java.util.HashSet<>();for(int bank=0;bank<4;bank++)for(int slot=0;slot<16;slot++)check(slots.add(PerformanceFile.key(bank,slot)));
        MidiRouting r=new MidiRouting();
        for(int i=0;i<4;i++){check(r.mask(i+1,false)==1<<i);for(int k=0;k<4;k++)check(r.translate(i,MidiRouting.DEFAULT_CC[k])==MidiRouting.DEFAULT_CC[k]);}
        r.setChannel(1,1);check(r.mask(1,false)==3);r.setChannel(0,0);check(r.mask(1,false)==2);
        r.setChannel(1,16);check(r.mask(16,false)==2);check(r.mask(16,true)==0);
        check(r.setCC(1,0,74));check(r.translate(1,74)==16);check(r.translate(1,16)==-1);
        check(!r.setCC(1,1,74));check(!r.setCC(1,1,120));check(!r.setCC(1,1,32));
        check(r.translate(1,123)==123);r.restore(1,new int[]{71,72,73,74});check(r.translate(1,74)==7);
        r.restore(1,new int[]{71,71,73,74});check(r.translate(1,16)==16);
        for(int i=0;i<4;i++)check(r.translate(i,64)==64);
        check(r.translate(0,65)==-1);
        check(r.setCC(0,2,64));check(r.translate(0,64)==18);check(r.translate(1,64)==64);
        r.reset(0);check(r.translate(0,64)==64);
        System.out.println("Performance schema, bank keys and MIDI routing tests passed");
    }
}
