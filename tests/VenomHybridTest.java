package org.leviathan.droid;
import java.util.*;
import java.io.*;
import java.util.zip.CRC32;
import java.nio.*;
import org.leviathan.venom.Protocol;
public final class VenomHybridTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void reject(byte[] b)throws Exception{try{PerformanceFile.decodeHybrid(b);throw new AssertionError("accepted invalid file");}catch(IOException expected){}}
    static void crc(byte[] b){CRC32 c=new CRC32();c.update(b,0,b.length-4);ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).putInt(b.length-4,(int)c.getValue());}
    public static void main(String[] args)throws Exception{
        byte[] p=new byte[198];p[0]=(byte)128;p[6]=(byte)128;p[197]=(byte)255;
        byte[] packed=Protocol.pack(p);check(packed[0]==65);check(packed[224]==2);
        check(Arrays.equals(p,Protocol.readSingle(Protocol.single(127,p))));
        check((Protocol.request(127)[5]&255)==127);
        int[][] parts=new int[4][];for(int i=0;i<4;i++)parts[i]=Program.DEFAULT.clone();
        int[][] routes={{1,0,127,0},{2,6,0,24},{3,7,127,0},{0,0,64,0}};
        byte[] h=PerformanceFile.encodeHybrid(parts,p,routes,15);
        check(h.length==417&&(h[4]&255)==9);PerformanceFile.Hybrid snap=PerformanceFile.decodeHybrid(h);
        check(Arrays.equals(snap.patch,p)&&Arrays.deepEquals(snap.routes,routes)&&snap.channel==15);
        check(Arrays.deepEquals(snap.parts,parts));
        check(PerformanceFile.decodeHybrid(PerformanceFile.encode(parts)).patch==null);
        // A schema 7 file, saved before the envelope existed, opens with the default envelope.
        byte[] old=new byte[401];System.arraycopy(h,0,old,0,6);old[4]=7;old[5]=44;
        for(int i=0;i<4;i++)System.arraycopy(h,6+48*i,old,6+44*i,44);
        System.arraycopy(h,198,old,182,215);crc(old);
        snap=PerformanceFile.decodeHybrid(old);
        check(Arrays.equals(snap.patch,p)&&Arrays.deepEquals(snap.routes,routes)&&Arrays.deepEquals(snap.parts,parts));
        byte[] bad=h.clone();bad[200]^=1;reject(bad);
        bad=h.clone();bad[199]=16;crc(bad);reject(bad);
        bad=h.clone();bad[198]|=8;crc(bad);reject(bad);
        check(Arrays.equals(h,PerformanceFile.read(new ByteArrayInputStream(h))));
        p[34]=64;p[35]=23;p[33]=1;p[38]=12;p[43]=13;
        check(Modulation.base(p,7)==23);check(Modulation.base(p,8)==12&&Modulation.base(p,9)==13);
        Modulation m=new Modulation();float[] values=new float[15];Arrays.fill(values,1);byte[] packet=new byte[96];
        int n=m.compute(values,routes,p,3,packet);check(n==12&&packet[0]==(byte)179&&packet[1]==3&&packet[2]==127);
        int restore=m.restore(p,3,packet);check(restore==12);
        check(m.restore(p,3,packet)==0);
        int[][] a={{1,0,127,0},{2,6,127,0},{3,7,127,0},{4,1,127,0}};
        check(m.compute(values,a,p,0,packet)<=24);
        int[][] b={{1,2,127,0},{2,3,127,0},{3,4,127,0},{4,5,127,0}};
        check(m.compute(values,b,p,0,packet)<=48);
        // Fine-tune only: no coarse CC30/31, even at full depth or wrap.
        m.reset();p[34]=64;p[35]=23;Arrays.fill(values,1);
        int[][] osc={{1,7,127,0},{0,0,64,0},{0,0,64,0},{0,0,64,0}};
        check(m.compute(values,osc,p,0,packet)==3&&(packet[1]&127)==63&&(packet[2]&127)==87);
        check(m.restore(p,0,packet)==3&&(packet[1]&127)==63&&(packet[2]&127)==23);
        Arrays.fill(values,-1);
        check(m.compute(values,osc,p,0,packet)==3&&(packet[2]&127)==0);
        check((p[34]&255)==64&&(p[35]&255)==23);
        m.reset();p[38]=109;p[43]=117;Arrays.fill(values,1);
        int[][] lfo={{1,8,127,0},{2,9,127,0},{0,0,64,0},{0,0,64,0}};
        check(m.compute(values,lfo,p,0,packet)==6&&(packet[2]&127)==110&&(packet[5]&127)==123);
        Arrays.fill(values,-1);
        check(m.compute(values,lfo,p,0,packet)==6&&(packet[2]&127)==0&&(packet[5]&127)==111);
        check(m.restore(p,0,packet)==6&&(packet[2]&127)==109&&(packet[5]&127)==117);
        m.reset();p[38]=(byte)124;p[43]=(byte)255;
        check(m.compute(values,lfo,p,0,packet)==0);
        check(m.restore(p,0,packet)==0);
        System.out.println("Venom protocol vector, lossless hybrid schema, modulation mapping and packet budget passed");
    }
}
