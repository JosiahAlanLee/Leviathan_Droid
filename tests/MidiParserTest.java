package org.leviathan.droid;
import java.util.*;
public class MidiParserTest {
    public static void main(String[] args){
        List<String> got=new ArrayList<>();
        MidiParser p=new MidiParser((s,a,b)->got.add(s+":"+a+":"+b));
        byte[] x={(byte)0x90,60,(byte)0xf8};
        p.accept(x,0,x.length);
        byte[] y={100,61,0,(byte)0xf0,1,2,(byte)0xf8,(byte)0xf7,62,100,(byte)0xc1,3,2,(byte)0xf2,8,(byte)0xf8,1,64};
        p.accept(y,0,y.length);
        List<String> want=Arrays.asList("248:0:0","144:60:100","144:61:0","248:0:0","193:3:0","193:2:0","248:0:0","242:8:1");
        if(!got.equals(want))throw new AssertionError(got);
        System.out.println("MIDI parser smoke tests passed");
    }
}
