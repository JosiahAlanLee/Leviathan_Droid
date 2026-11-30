package org.leviathan.droid;
public class AudioPolicyTest {
    static void check(boolean x){if(!x)throw new AssertionError();}
    public static void main(String[] args){
        check(AudioPolicy.mode(0,true)==2&&AudioPolicy.mode(0,false)==1);
        check(AudioPolicy.mode(1,true)==1&&AudioPolicy.mode(2,false)==2);
        check(AudioPolicy.initialBursts(-1,1)==4&&AudioPolicy.initialBursts(-1,2)==8);
        check(AudioPolicy.initialBursts(0,2)==2&&AudioPolicy.initialBursts(3,1)==12);
        check(AudioPolicy.targetFrames(8,192,1024)==1024);
        check(AudioPolicy.grow(384,192,3072,5,6,true)==576);
        check(AudioPolicy.grow(384,192,3072,5,5,true)==384);
        check(AudioPolicy.grow(384,192,3072,5,6,false)==384);
        check(AudioPolicy.grow(960,192,1024,5,6,true)==1024);
        check(AudioPolicy.grow(3072,192,8192,5,6,true)==3072);
        check(AudioPolicy.grow(384,192,3072,-1,6,true)==384);
        check(AudioPolicy.grow(4096,192,8192,5,6,true)==4096);
        check(PanelLayout.scale(0)==.85f&&PanelLayout.scale(1)==1f&&PanelLayout.scale(3)==1.5f);
        System.out.println("Audio mode, buffer policy and scale tests passed");
    }
}
