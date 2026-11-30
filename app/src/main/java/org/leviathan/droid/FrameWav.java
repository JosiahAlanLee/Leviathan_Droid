package org.leviathan.droid;
import java.io.*;
import java.nio.*;
final class FrameWav {
    static final int COUNT=2048, LIMIT=65536;
    static short[] read(InputStream input)throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] chunk=new byte[4096];int n;
        while((n=input.read(chunk))!=-1){if(bytes.size()+n>LIMIT)throw new IOException("WAV exceeds 64 KiB");bytes.write(chunk,0,n);}
        byte[] raw=bytes.toByteArray();
        if(raw.length<12||!tag(raw,0,"RIFF")||!tag(raw,8,"WAVE"))throw new IOException("Expected RIFF WAVE");
        ByteBuffer b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        long end=8+Integer.toUnsignedLong(b.getInt(4));
        if(end!=raw.length)throw new IOException("Invalid RIFF length");
        boolean format=false;int data=-1;
        for(int at=12;at<end;){
            if(at+8>end)throw new IOException("Truncated chunk");
            long len=Integer.toUnsignedLong(b.getInt(at+4)),next=at+8L+len+(len&1);
            if(next>end)throw new IOException("Truncated chunk");
            if(tag(raw,at,"fmt ")){
                if(format||len<16||b.getShort(at+8)!=1||b.getShort(at+10)!=1||b.getShort(at+20)!=2||b.getShort(at+22)!=16)throw new IOException("Use mono PCM16 WAV");
                format=true;
            }
            if(tag(raw,at,"data")){
                if(data!=-1||len!=COUNT*2)throw new IOException("Use exactly 2048 PCM samples (16 x 128)");
                data=at+8;
            }
            at=(int)next;
        }
        if(!format||data<0)throw new IOException("Missing fmt/data");
        short[] out=new short[COUNT];for(int i=0;i<COUNT;i++)out[i]=b.getShort(data+2*i);
        return out;
    }
    private static boolean tag(byte[] b,int offset,String s){
        if(offset<0||offset+4>b.length)return false;
        for(int i=0;i<4;i++)if(b[offset+i]!=(byte)s.charAt(i))return false;return true;
    }
}
