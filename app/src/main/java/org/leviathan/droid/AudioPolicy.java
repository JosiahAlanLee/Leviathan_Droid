package org.leviathan.droid;
/** Pure buffer/mode policy. No Android runtime dependencies. */
final class AudioPolicy {
    static final String[] MODES={"Auto (Bluetooth-aware)","Low latency","Compatible / Bluetooth"};
    static final int[] BURSTS={2,4,8,12};
    static int mode(int choice,boolean bluetooth){return choice==2||choice==0&&bluetooth?2:1;}
    static int initialBursts(int configured,int effectiveMode){
        if(configured>=0&&configured<BURSTS.length)return BURSTS[configured];
        return effectiveMode==2?8:4;
    }
    static int targetFrames(int bursts,int burst,int capacity){
        if(burst<=0||capacity<=0)return 0;
        return (int)Math.min(capacity,(long)Math.max(1,bursts)*burst);
    }
    static int grow(int actual,int burst,int capacity,int previousXruns,int xruns,boolean adaptive){
        if(!adaptive||actual<=0||burst<=0||capacity<=0||previousXruns<0||xruns<=previousXruns)return actual;
        int ceiling=targetFrames(16,burst,capacity);
        if(actual>=ceiling)return actual;
        return (int)Math.min(ceiling,(long)actual+burst);
    }
}
