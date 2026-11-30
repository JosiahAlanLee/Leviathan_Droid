package org.leviathan.droid;
import java.io.*;
import java.nio.*;
import java.util.zip.CRC32;

/** Fixed data-only LDN1 spectral decoder, no arbitrary graph or code execution. */
final class ModelFile {
    static final int WEIGHTS=352, SIZE=4+WEIGHTS*4+4;
    static byte[] read(InputStream input)throws IOException{
        byte[] b=new byte[SIZE];int pos=0;
        while(pos<b.length){int n=input.read(b,pos,b.length-pos);if(n<0)throw new IOException("Truncated model");if(n==0)throw new IOException("Empty read");pos+=n;}
        if(input.read()!=-1)throw new IOException("Unexpected trailing model data");
        decode(b);return b;
    }
    static float[] decode(byte[] b)throws IOException{
        if(b.length!=SIZE||b[0]!='L'||b[1]!='D'||b[2]!='N'||b[3]!='1')throw new IOException("Expected LDN1 model");
        ByteBuffer buf=ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        CRC32 crc=new CRC32();crc.update(b,0,SIZE-4);
        if(crc.getValue()!=Integer.toUnsignedLong(buf.getInt(SIZE-4)))throw new IOException("Model checksum mismatch");
        float[] w=new float[WEIGHTS];buf.position(4);
        for(int i=0;i<w.length;i++){w[i]=buf.getFloat();if(!Float.isFinite(w[i])||Math.abs(w[i])>8)throw new IOException("Invalid model weight");}
        return w;
    }
}
