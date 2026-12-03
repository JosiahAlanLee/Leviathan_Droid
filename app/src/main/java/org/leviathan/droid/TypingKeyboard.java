package org.leviathan.droid;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Activity-thread-only typing keyboard. No Android dependencies or polling. */
final class TypingKeyboard {
    interface Sink { void send(int status,int note,int velocity); }
    private static final String LOWER="zsxdcvgbhnjm,l.;/";
    private static final String UPPER="q2w3er5t6y7ui9o0p";
    private final Sink sink;
    private final Map<Long,Integer> held=new HashMap<>();
    private final int[] refs=new int[4*128];
    private int part=0,octave=4,velocity=100;
    TypingKeyboard(Sink sink){this.sink=sink;}
    static int offset(char key){
        int low=LOWER.indexOf(key);if(low>=0)return low;
        int high=UPPER.indexOf(key);return high<0?-1:12+high;
    }
    int part(){return part;}
    int octave(){return octave;}
    int velocity(){return velocity;}
    int heldCount(){return held.size();}
    void configure(int part,int octave,int velocity){
        if(part<0||part>3||octave<0||octave>7||velocity<1||velocity>127)
            throw new IllegalArgumentException("typing keyboard settings");
        // Retune only after releasing old notes. Never reinterpret a key-up.
        if(this.part!=part||this.octave!=octave)releaseAll();
        this.part=part;this.octave=octave;this.velocity=velocity;
    }
    private static long identity(int device,int keyCode){
        return ((long)device<<32)|(keyCode&0xffffffffL);
    }
    boolean down(int device,int keyCode,char key,boolean repeat){
        int offset=offset(key);if(offset<0)return false;
        long id=identity(device,keyCode);
        if(repeat||held.containsKey(id))return true;
        int note=(octave+1)*12+offset,index=part*128+note;
        held.put(id,index);
        // The two rows overlap. Multiple physical keys for the same pitch
        // share one gate so releasing either key cannot cut the other off.
        if(refs[index]++==0)sink.send(0x90|part,note,velocity);
        return true;
    }
    boolean up(int device,int keyCode){
        Integer index=held.remove(identity(device,keyCode));
        if(index==null)return false;
        release(index);return true;
    }
    private void release(int index){
        if(--refs[index]==0)sink.send(0x80|(index/128),index%128,0);
    }
    void releaseDevice(int device){
        Iterator<Map.Entry<Long,Integer>> it=held.entrySet().iterator();
        while(it.hasNext()){
            Map.Entry<Long,Integer> entry=it.next();
            if((int)(entry.getKey()>>32)==device){
                release(entry.getValue());it.remove();
            }
        }
    }
    void releaseAll(){
        for(int index:held.values())release(index);
        held.clear();
    }
}
