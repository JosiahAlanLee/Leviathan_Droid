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
    static final int HYBRID_SIZE=SIZE+1+4*4+198;
    static final class Hybrid {
        final int[][] parts, routes;
        final byte[] patch;
        final int channel;
        Hybrid(int[][] p,byte[] v,int[][] r,int c){parts=p;patch=v;routes=r;channel=c;}
    }
    static byte[] encodeHybrid(int[][] p,byte[] patch,int[][] routes,int channel)throws IOException{
        byte[] legacy=encode(p);
        if(patch==null)return legacy;
        if(patch.length!=198||routes==null||routes.length!=4||channel<0||channel>15)throw new IOException("Invalid Venom sidecar");
        ByteBuffer out=ByteBuffer.allocate(HYBRID_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        out.put(legacy,0,SIZE-4);out.put(4,(byte)(Program.SCHEMA+1));
        // Hardware authorization is session state, never portable patch data.
        out.put((byte)(1|(channel<<4)));
        for(int[] r:routes){
            if(r==null||r.length!=4||r[0]<0||r[0]>15||r[1]<0||r[1]>15||r[2]<0||r[2]>127||r[3]<0||r[3]>127)throw new IOException("Invalid Venom route");
            for(int v:r)out.put((byte)v);
        }
        out.put(patch);
        CRC32 crc=new CRC32();crc.update(out.array(),0,HYBRID_SIZE-4);out.putInt((int)crc.getValue());
        return out.array();
    }
    static Hybrid decodeHybrid(byte[] raw)throws IOException{
        if(raw==null||raw.length<HEADER+4)throw new IOException("Not an LDP1 performance");
        // A Venom sidecar follows the parts in schemas 7 (44 parameters) and 9.
        int schema=raw[4]&255;
        if(schema!=7&&schema!=9)return new Hybrid(decodeLegacy(raw),null,new int[4][4],0);
        int count=schema==7?44:Program.COUNT,size=HEADER+PARTS*count+4;
        if(raw.length!=size+1+4*4+198||raw[0]!='L'||raw[1]!='D'||raw[2]!='P'||raw[3]!='1'||(raw[5]&255)!=count)throw new IOException("Invalid hybrid performance");
        ByteBuffer in=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        CRC32 crc=new CRC32();crc.update(raw,0,raw.length-4);
        if(crc.getValue()!=Integer.toUnsignedLong(in.getInt(raw.length-4)))throw new IOException("Performance checksum mismatch");
        byte[] old=java.util.Arrays.copyOf(raw,size);old[4]=(byte)(schema-1);
        crc.reset();crc.update(old,0,size-4);ByteBuffer.wrap(old).order(ByteOrder.LITTLE_ENDIAN).putInt(size-4,(int)crc.getValue());
        int[][] p=decodeLegacy(old);
        in.position(size-4);int flags=in.get()&255;
        if((flags&8)!=0)throw new IOException("Unknown Venom flags");
        int[][] routes=new int[4][4];
        for(int i=0;i<4;i++)for(int j=0;j<4;j++){int v=in.get()&255;if(v>(j<2?15:127))throw new IOException("Invalid Venom route");routes[i][j]=v;}
        byte[] patch=new byte[198];in.get(patch);
        return new Hybrid(p,(flags&1)!=0?patch:null,routes,flags>>>4);
    }
    static int[][] decode(byte[] raw)throws IOException{return decodeHybrid(raw).parts;}
    private static int[][] decodeLegacy(byte[] raw)throws IOException{
        if(raw.length<HEADER+4||raw[0]!='L'||raw[1]!='D'||raw[2]!='P'||raw[3]!='1')throw new IOException("Not an LDP1 performance");
        int schema=raw[4]&255,count=raw[5]&255;
        // Only known append-only schemas; new fields receive current defaults.
        int expected=schema==1?25:schema==2?36:schema==3?37:schema==4?38:schema==5?43:schema==6?44:schema==8?48:0;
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
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[HYBRID_SIZE];
        int n;while((n=in.read(buf))!=-1){
            if(n==0)throw new IOException("Empty read");
            if(out.size()+n>HYBRID_SIZE)throw new IOException("Oversized performance");
            out.write(buf,0,n);
        }
        byte[] b=out.toByteArray();decode(b);return b;
    }
    static String key(int bank,int slot){
        if(bank<0||bank>=BANKS||slot<0||slot>=SLOTS)throw new IllegalArgumentException("bank/slot");
        return "bank"+bank+"_"+slot;
    }
}
