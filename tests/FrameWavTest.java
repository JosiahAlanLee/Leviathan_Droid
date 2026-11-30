package org.leviathan.droid;
import java.io.*;
import java.nio.*;
public class FrameWavTest {
    static byte[] wav(int count,int channels){
        ByteBuffer b=ByteBuffer.allocate(44+2*count).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36+2*count).put("WAVEfmt ".getBytes()).putInt(16)
         .putShort((short)1).putShort((short)channels).putInt(48000).putInt(96000)
         .putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(2*count);
        for(int i=0;i<count;i++)b.putShort((short)(i-1024));return b.array();
    }
    static void rejects(byte[] b)throws Exception{
        try{FrameWav.read(new ByteArrayInputStream(b));throw new AssertionError("Invalid WAV accepted");}catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        short[] s=FrameWav.read(new ByteArrayInputStream(wav(2048,1)));
        if(s.length!=2048||s[0]!=-1024||s[2047]!=1023)throw new AssertionError();
        rejects(wav(2047,1));rejects(wav(2048,2));rejects(new byte[65537]);rejects(new byte[12]);
        System.out.println("Frame WAV tests passed");
    }
}
