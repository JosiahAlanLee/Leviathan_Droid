package org.leviathan.droid;
import java.nio.*;
import java.io.*;
import java.util.zip.CRC32;
public class ModelFileTest {
    static byte[] make(float v){
        ByteBuffer b=ByteBuffer.allocate(ModelFile.SIZE).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'L','D','N','1'});
        for(int i=0;i<ModelFile.WEIGHTS;i++)b.putFloat(i==0?v:0);
        CRC32 crc=new CRC32();crc.update(b.array(),0,ModelFile.SIZE-4);b.putInt((int)crc.getValue());
        return b.array();
    }
    static void rejects(byte[] raw)throws Exception{
        try{ModelFile.read(new ByteArrayInputStream(raw));throw new AssertionError("Invalid model accepted");}catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        byte[] good=make(.25f);
        if(ModelFile.decode(ModelFile.read(new ByteArrayInputStream(good)))[0]!=.25f)throw new AssertionError();
        rejects(make(Float.NaN));rejects(make(9));rejects(new byte[3]);rejects(java.util.Arrays.copyOf(good,good.length+1));
        good[20]^=1;rejects(good);
        System.out.println("LDN1 parser tests passed");
    }
}
