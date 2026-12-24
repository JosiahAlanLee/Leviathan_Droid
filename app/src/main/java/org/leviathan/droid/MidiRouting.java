package org.leviathan.droid;

/** External MIDI only. Native parts remain 0–3, including UI audition. */
final class MidiRouting {
    static final int[] DEFAULT_CC={16,17,18,7};
    static final int SUSTAIN=64;
    private final int[] channel={1,2,3,4}; // 0=off, otherwise 1-based
    private final int[][] controls=new int[4][4];
    MidiRouting(){for(int p=0;p<4;p++)reset(p);}
    int channel(int part){return channel[part];}
    void setChannel(int part,int ch){if(ch<0||ch>16)throw new IllegalArgumentException("channel");channel[part]=ch;}
    int cc(int part,int target){return controls[part][target];}
    void reset(int part){System.arraycopy(DEFAULT_CC,0,controls[part],0,4);}
    static boolean learnable(int cc){
        return cc>=1&&cc<120&&cc!=6&&cc!=32&&cc!=38&&(cc<96||cc>101);
    }
    boolean setCC(int part,int target,int cc){
        if(!learnable(cc))return false;
        for(int i=0;i<4;i++)if(i!=target&&controls[part][i]==cc)return false;
        controls[part][target]=cc;return true;
    }
    void restore(int part,int[] cc){
        if(cc.length!=4){reset(part);return;}
        for(int i=0;i<4;i++){
            if(!learnable(cc[i])){reset(part);return;}
            for(int j=0;j<i;j++)if(cc[i]==cc[j]){reset(part);return;}
        }
        System.arraycopy(cc,0,controls[part],0,4);
    }
    int mask(int external,boolean remote){
        if(external<1||external>16||(remote&&external==16))return 0;
        int m=0;for(int i=0;i<4;i++)if(channel[i]==external)m|=1<<i;
        return m;
    }
    /** Map CC to the fixed native destination, or -1 for ignored. Safety CCs pass, and
     *  so does the sustain pedal unless CC64 was learned as a control. */
    int translate(int part,int cc){
        if(cc==120||cc==121||cc==123)return cc;
        for(int i=0;i<4;i++)if(controls[part][i]==cc)return DEFAULT_CC[i];
        return cc==SUSTAIN?cc:-1;
    }
}
