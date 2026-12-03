package org.leviathan.droid;
import java.util.ArrayList;
import java.util.Arrays;
public final class TypingKeyboardTest {
    static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        ArrayList<String> events=new ArrayList<>();
        TypingKeyboard k=new TypingKeyboard((s,n,v)->events.add(s+":"+n+":"+v));
        String lower="zsxdcvgbhnjm,l.;/",upper="q2w3er5t6y7ui9o0p";
        for(int i=0;i<lower.length();i++)check(TypingKeyboard.offset(lower.charAt(i))==i);
        for(int i=0;i<upper.length();i++)check(TypingKeyboard.offset(upper.charAt(i))==12+i);
        check(TypingKeyboard.offset('1')==-1);
        check(!k.down(1,1,'1',false));
        check(k.down(1,2,'z',true)&&events.isEmpty());
        k.down(1,2,'z',false);k.down(1,2,'z',true);k.down(1,2,'z',false);
        k.down(1,3,'s',false);k.up(1,2);k.up(1,3);
        check(events.equals(Arrays.asList("144:60:100","144:61:100","128:60:0","128:61:0")));
        events.clear();
        // Overlapping pitch across rows and devices.
        k.down(1,4,',',false);k.down(2,5,'q',false);
        k.releaseDevice(1);check(events.equals(Arrays.asList("144:72:100")));
        k.releaseDevice(2);check(events.equals(Arrays.asList("144:72:100","128:72:0")));
        check(!k.up(2,5)&&k.heldCount()==0);
        events.clear();
        k.down(1,2,'z',false);k.configure(3,7,127);
        check(events.equals(Arrays.asList("144:60:100","128:60:0")));
        check(!k.up(1,2));
        k.down(1,5,'p',false);k.configure(3,7,1);k.releaseAll();k.releaseAll();
        check(events.equals(Arrays.asList("144:60:100","128:60:0","147:124:127","131:124:0")));
        events.clear();k.configure(0,0,1);k.down(-1,7,'z',false);k.releaseDevice(-1);
        check(events.equals(Arrays.asList("144:12:1","128:12:0")));
        check(k.heldCount()==0);
        boolean rejected=false;try{k.configure(4,0,1);}catch(IllegalArgumentException e){rejected=true;}
        check(rejected);
        System.out.println("Typing keyboard mapping, repeats, polyphony, overlap and release tests passed");
    }
}
