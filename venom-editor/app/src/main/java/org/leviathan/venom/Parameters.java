package org.leviathan.venom;
import java.util.*;
public final class Parameters {
    public static final class Param{
        public final String label; public final int address,max,min; public final String[] options;
        Param(String label,int address,int min,int max,String[] options){
            this.label=label;this.address=address;this.min=min;this.max=max;this.options=options;
        }
        public int get(byte[] p){return address==106?((p[106]&127)*128+(p[107]&127)):p[address]&255;}
    }
    static Param p(String label,int a){return new Param(label,a,0,127,null);}
    static Param r(String label,int a,int min,int max){return new Param(label,a,min,max,null);}
    static Param e(String label,int a,String... options){return new Param(label,a,0,options.length-1,options);}
    public static final String[] SECTIONS={"Oscillators","Mixer / filter","Envelopes","LFOs","Matrix","Effects / voice"};
    public static List<Param> section(int index){
        List<Param> out=new ArrayList<>();
        switch(index){
        case 0:
            int[] base={26,29,33};
            for(int i=0;i<3;i++){int a=base[i];String n="Osc "+(i+1)+" ";
                out.add(r(n+"wave index",a,0,93));out.add(p(n+"coarse",a+1));out.add(p(n+"fine",a+2));
                out.add(p(n+"level",100+i));
            }
            Collections.addAll(out,p("Drift",20),p("FM amount",23),p("Ring modulation",22),p("Wave shape width",25),p("Filter boost",32),p("Glide time",1));
            break;
        case 1:
            Collections.addAll(out,e("External source",104,"Off","Analog L","Analog R","Analog L+R","USB L","USB R","USB L+R"),
                p("External input level",103),e("Filter",105,"Off","LP 12","BP 12","HP 12","LP 24","BP 24","HP 24"),
                r("Cutoff (14-bit)",106,0,16383),p("Resonance",108),p("Channel volume",115),p("Pan",116),
                p("Direct level",117),p("Aux 1 send",118),p("Aux 2 send",119));
            break;
        case 2:
            String[] stages={"Attack","Hold","Decay","Sustain","Release"};
            for(int i=0;i<3;i++)for(int k=0;k<5;k++)out.add(p("Env "+(i+1)+" "+stages[k],4+i*5+k));
            break;
        case 3:
            for(int i=0;i<3;i++){
                int a=37+5*i;String n="LFO "+(i+1)+" ";
                out.add(r(n+"wave index",a,0,7));out.add(r(n+"rate",a+1,0,123));out.add(p(n+"delay",a+2));
                out.add(p(n+"attack",a+3));out.add(p(n+"start phase",a+4));
            }
            break;
        case 4:
            for(int i=0;i<16;i++){
                String n="Route "+(i+1)+" ";
                out.add(r(n+"source index",52+i,0,30));
                // Supported destination IDs are 0..17 and 64..79, not the hole.
                out.add(new Param(n+"destination ID",68+i,0,79,null));out.add(p(n+"amount",84+i));
            }
            break;
        case 5:
            Collections.addAll(out,e("Voice mode",111,"Mono","Poly"),r("Unison count",113,2,12),p("Unison detune",114),
                e("Insert effect",120,"Off","EQ","Compressor","Auto wah","Distortion","Reducer"),
                p("Compressor threshold",135),p("Compressor ratio",136),p("Compressor gain",137),
                e("Distortion type",138,"Overdrive","Distortion","Fuzz"),p("Distortion depth",139),p("Distortion pre gain",140),p("Distortion post gain",141),
                r("Reducer bits",146,0,12),p("Reducer rate",147),p("Reverb depth",150),p("Reverb time",154),
                p("Delay depth",162),p("Delay time",166),p("Delay feedback",167),p("Program volume",171));
            break;
        default:throw new IllegalArgumentException();
        }
        return out;
    }
    public static boolean allowed(Param p,int v){
        if(v<p.min||v>p.max)return false;
        return !(p.address>=68&&p.address<=83&&v>17&&v<64);
    }
    public static int safeValue(Param p,int v){
        v=Math.max(p.min,Math.min(p.max,v));
        if(p.address>=68&&p.address<=83&&v>17&&v<64)v=v<41?17:64;
        return v;
    }
}
