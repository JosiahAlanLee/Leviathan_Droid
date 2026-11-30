package org.leviathan.droid;

import java.io.*;
import java.nio.*;
import java.util.zip.CRC32;

/** Data-only, bounded, versioned four-part patch. No executable data or device mappings. */
final class PerformanceFile {
    static final int PARTS=4, BANKS=4, SLOTS=16;
    static final int HEADER=6, SIZE=HEADER+PARTS*Program.COUNT+4;
    static byte[] encode(int[][] p)throws IOException{
        if(p.length!=PARTS)throw new IOException("Expected four parts");
        ByteBuffer out=ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN);
        out.put(new byte[]{'L','D','P','1'}).put((byte)Program.SCHEMA).put((byte)Program.COUNT);
        for(int[] row:p){
            if(row.length!=Program.COUNT)throw new IOException("Wrong parameter count");
            for(int k=0;k<row.length;k++){
                if(row[k]!=Program.limit(k,row[k]))throw new IOException("Invalid parameter "+k);
                out.put((byte)row[k]);
            }
        }
        CRC32 crc=new CRC32();crc.update(out.array(),0,SIZE-4);out.putInt((int)crc.getValue());return out.array();
    }
    static int[][] decode(byte[] raw)throws IOException{
        if(raw.length<HEADER+4||raw[0]!='L'||raw[1]!='D'||raw[2]!='P'||raw[3]!='1')throw new IOException("Not an LDP1 performance");
        int schema=raw[4]&255,count=raw[5]&255;
        // Only known append-only schemas; new fields receive current defaults.
        int expected=schema==1?25:schema==2?36:schema==3?37:schema==4?38:schema==5?43:schema==6?44:0;
        if(expected==0||count!=expected||count>Program.COUNT||raw.length!=HEADER+4*count+4)throw new IOException("Unsupported performance schema");
        ByteBuffer in=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        CRC32 crc=new CRC32();crc.update(raw,0,raw.length-4);
        if(crc.getValue()!=Integer.toUnsignedLong(in.getInt(raw.length-4)))throw new IOException("Performance checksum mismatch");
        in.position(HEADER);
        int[][] p=new int[4][];
        for(int i=0;i<4;i++){
            p[i]=Program.DEFAULT.clone();
            for(int k=0;k<count;k++){
                int v=in.get()&255;
                if(v!=Program.limit(k,v))throw new IOException("Invalid parameter "+k);
                p[i][k]=v;
            }
        }
        return p;
    }
    static byte[] read(InputStream in)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[SIZE];
        int n;while((n=in.read(buf))!=-1){
            if(n==0)throw new IOException("Empty read");
            if(out.size()+n>SIZE)throw new IOException("Oversized performance");
            out.write(buf,0,n);
        }
        byte[] b=out.toByteArray();decode(b);return b;
    }
    static String key(int bank,int slot){
        if(bank<0||bank>=BANKS||slot<0||slot>=SLOTS)throw new IllegalArgumentException("bank/slot");
        return "bank"+bank+"_"+slot;
    }
}
