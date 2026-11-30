package org.leviathan.droid;

/** MIDI 1.0 byte stream; running status survives realtime bytes and packet splits. */
final class MidiParser {
    interface Sink { void send(int status,int a,int b); }
    private final Sink sink;
    private int status=0, needed=0, count=0, first=0;
    private boolean sysex=false;
    MidiParser(Sink s){sink=s;}
    void accept(byte[] bytes,int offset,int size){
        for(int i=offset;i<offset+size;i++){
            int b=bytes[i]&255;
            if(b>=0xf8){sink.send(b,0,0);continue;}
            if(b>=0x80){
                count=0;
                if(b==0xf0){sysex=true;status=needed=0;continue;}
                sysex=false;
                status=b;
                if(b<0xf0)needed=((b&0xf0)==0xc0||(b&0xf0)==0xd0)?1:2;
                else needed=(b==0xf1||b==0xf3)?1:b==0xf2?2:0;
                if(needed==0)status=0;
                continue;
            }
            if(sysex||status==0||needed==0)continue;
            if(count==0)first=b;
            count++;
            if(count==needed){
                if(status<0xf0||status==0xf2)sink.send(status,first,needed==2?b:0);
                if(status>=0xf0)status=0;
                count=0;
            }
        }
    }
}
