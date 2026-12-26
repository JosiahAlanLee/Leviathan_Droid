package org.leviathan.droid;
final class Program {
    static final int COUNT=48, SCHEMA=8;
    static final String[] ENGINES={"Folded phase","FM","Inharmonic","Phase feedback","OTIS ROM scan","Twin scan","Programmable graph"};
    static final String[] SOURCES={"Sine","Band-limited saw","ROM scanner","FM","Resonator lattice","Coupled phase","Neural spectrum","Granular memory","Spectral imprint","Recurrent spectrum"};
    static final String[] SHAPES={"Bypass","Fold","Ring modulation","Saturation"};
    static final String[] FILTERS={"Bypass","Lowpass","Bandpass","Highpass"};
    static final String[] TABLES={"Formant","Odd / metallic","Pulse","Sync","Warm formant","Warm metallic","Warm pulse","Warm sync","User frames"};
    static final String[] DEST={"Off","X","Y","Z","W"};
    static final String[] MOD_SOURCE={"Off","Part 1 audio","Part 2 audio","Part 3 audio","Part 4 audio","Logistic map","Random hold","Beat LFO","Register 1","Register 2","Register 3","Register 4"};
    static final String[] MOD_DEST={"Off","X","Y","Z","W","Phase","Amplitude"};
    static final String[] MEMORY_MODE={"Hold / freeze","Record","Overdub"};
    static final String[] MEMORY_BANK={"Part 1","Part 2","Part 3","Part 4","Own part"};
    static final String[] DIRECTION={"Forward","Reverse"};
    static final String[] TREMOLO={"4 beats","2 beats","1 beat","Half beat","Quarter beat"};
    static final String[] CLOCK={"Internal","MIDI tick","3 ticks","6 ticks","12 ticks","24 ticks","48 ticks"};
    static final String[] REGISTER={"Counter","Rotate XOR","Random byte","Sample audio"};
    static final String[] REGISTER_INPUT={"Part 1","Part 2","Part 3","Part 4","Local random hold"};
    static final int[] DEFAULT={0,32,45,0,89,0,0,64,64,0,0,0,0,1,0,127,0,0,0,2,0,127,0,0,0,0,0,64,0,0,64,48,0,0,64,4,127,2,0,4,64,0,4,96,32,64,127,64};
    static int max(int k){
        if(k==0)return ENGINES.length-1;
        if(k==9)return 9;
        if(k==10||k==11)return 3;
        if(k==12)return 8;
        if(k>=13&&k<25&&(k-13)%3==0)return 4;
        if(k==25||k==28)return 11;
        if(k==26||k==29||k==32)return 6;
        if(k==33)return 3;
        if(k==35||k==37||k==39||k==42)return 4;
        if(k==38)return 2;
        if(k==41)return 1;
        return 127;
    }
    /** Envelope setting k (44 attack, 45 decay, 46 sustain, 47 release) as heard: the time
     *  to 90% of the move, or the sustain level. Mirrors the curves in program.hpp. */
    static String envelope(int k,int v){
        if(k==46)return v==0?"silent":String.format(java.util.Locale.US,"%.1f dB",40*Math.log10(v/127.));
        double seconds=2.3026*(k==44?.004*Math.pow(2,(v-32)/12.):.085*Math.pow(2,(v-64)/14.));
        return seconds<1?Math.round(seconds*1000)+" ms":String.format(java.util.Locale.US,"%.1f s",seconds);
    }
    static int limit(int k,int value){return Math.max(0,Math.min(max(k),value));}
}
