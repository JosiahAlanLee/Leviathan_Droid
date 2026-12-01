package org.leviathan.venom;

import java.util.Arrays;
import java.io.IOException;

/** Wire protocol independently implemented from Venom manual Appendix B.
 * Edisyn MAudioVenom.java corroborates 239-byte current single dumps and
 * cancel-after-receive workaround; no Edisyn source code is embedded. */
public final class Protocol {
    public static final int SIZE=198, ID=127;
    public static byte[] message(int id,int cmd,int type,int high,int low){
        return new byte[]{(byte)240,0,1,5,33,(byte)id,(byte)cmd,(byte)type,(byte)high,(byte)low,(byte)247};
    }
    public static byte[] request(int id){return message(id,1,0,1,0);}
    public static byte[] cancel(int id){return new byte[]{(byte)240,0,1,5,33,(byte)id,125,(byte)247};}
    public static byte[] parameter(int id,int offset,int value){
        if(id<0||id>127||offset<0||offset>=SIZE||value<0||value>127)throw new IllegalArgumentException();
        byte[] b=Arrays.copyOf(message(id,2,9,offset/128,offset%128),13);
        b[10]=0;b[11]=(byte)value;b[12]=(byte)247;return b;
    }
    public static boolean header(byte[] b){
        if(b.length<8||b[0]!=(byte)240||b[1]!=0||b[2]!=1||b[3]!=5||b[4]!=33||b[b.length-1]!=(byte)247)return false;
        for(int i=1;i<b.length-1;i++)if((b[i]&128)!=0)return false;
        return true;
    }
    public static byte checksum(byte[] b,int end){
        int sum=0;for(int i=6;i<end;i++)sum+=b[i]&127;return (byte)((-sum)&127);
    }
    public static byte[] pack(byte[] raw){
        byte[] out=new byte[raw.length+(raw.length+6)/7];int q=0;
        for(int i=0;i<raw.length;){
            int n=Math.min(7,raw.length-i),mask=0;
            for(int k=0;k<n;k++)mask|=((raw[i+k]&128)>>>7)<<k;
            out[q++]=(byte)mask;
            for(int k=0;k<n;k++)out[q++]=(byte)(raw[i++]&127);
        }
        return out;
    }
    public static byte[] unpack(byte[] b,int start,int end,int size)throws IOException{
        byte[] out=new byte[size];int pos=0;
        while(start<end){
            int mask=b[start++]&127,n=Math.min(7,size-pos);
            if(n==0||start+n>end||(mask>>>n)!=0)throw new IOException("Invalid packed block");
            for(int k=0;k<n;k++)out[pos++]=(byte)((b[start++]&127)|(((mask>>>k)&1)<<7));
        }
        if(pos!=size)throw new IOException("Incomplete patch");return out;
    }
    public static byte[] readSingle(byte[] b)throws IOException{
        if(!header(b)||b.length!=239||b[6]!=2||b[7]!=0||b[8]!=1)
            throw new IOException("Expected Single edit-buffer dump (239 bytes)");
        if(checksum(b,b.length-2)!=b[b.length-2])throw new IOException("Checksum mismatch");
        return unpack(b,10,b.length-2,SIZE);
    }
    public static byte[] single(int id,byte[] raw){
        if(raw.length!=SIZE)throw new IllegalArgumentException();
        byte[] payload=pack(raw);
        byte[] b=Arrays.copyOf(message(id,2,0,1,0),12+payload.length);
        System.arraycopy(payload,0,b,10,payload.length);
        b[b.length-2]=checksum(b,b.length-2);b[b.length-1]=(byte)247;return b;
    }
    public static String name(byte[] raw){
        StringBuilder s=new StringBuilder();
        for(int i=188;i<198;i++){int v=raw[i]&255;s.append(v>=32&&v<=126?(char)v:' ');}
        return s.toString().trim();
    }
    /** Fragmented MIDI streams, including interleaved realtime, with hard bound. */
    public static final class Framer {
        public interface Sink {void message(byte[] data);}
        private final byte[] buffer=new byte[4096];
        private int pos=0;
        public void accept(byte[] data,int start,int count,Sink sink){
            for(int i=start;i<start+count;i++){
                int v=data[i]&255;
                if(v>=248)continue;
                if(v==240){pos=1;buffer[0]=(byte)v;continue;}
                if(pos==0)continue;
                if(v==247){buffer[pos++]=(byte)v;sink.message(Arrays.copyOf(buffer,pos));pos=0;continue;}
                if(v>=128||pos>=buffer.length-1){pos=0;continue;}
                buffer[pos++]=(byte)v;
            }
        }
    }
}
