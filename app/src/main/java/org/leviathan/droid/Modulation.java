package org.leviathan.droid;
import java.util.Arrays;
/** Pure, host-testable 25 Hz coupling packet generator. At most four active
 * targets and four retiring targets (48 bytes); ordinary ticks <=24 bytes. */
final class Modulation {
    private static final int[] MSB={3,71,54,50,51,49,30,31,86,14,75,22,91,93,103,104};
    private static final int[] LSB={35,-1,-1,-1,-1,-1,62,63,-1,-1,-1,-1,-1,-1,-1,-1};
    private static final int[] ADDR={106,108,103,23,22,25,30,34,38,43,6,11,118,119,84,85};
    private final float[] delta=new float[16],smooth=new float[16];
    private final int[] slew=new int[16],last=new int[16];
    private final boolean[] used=new boolean[16],previous=new boolean[16];
    Modulation(){reset();}
    void reset(){Arrays.fill(previous,false);Arrays.fill(smooth,0);Arrays.fill(last,-1);}
    static int base(byte[] patch,int t){int a=ADDR[t];return LSB[t]<0?patch[a]&127:((patch[a]&127)<<7)|(patch[a+1]&127);}
    private static int cc(byte[] b,int n,int ch,int cc,int v){b[n++]=(byte)(176|ch);b[n++]=(byte)cc;b[n++]=(byte)v;return n;}
    private static int write(byte[] b,int n,int ch,int t,int value){
        if(LSB[t]<0)return cc(b,n,ch,MSB[t],value);
        return cc(b,cc(b,n,ch,MSB[t],value>>>7),ch,LSB[t],value&127);
    }
    int restore(byte[] patch,int ch,byte[] out){
        int n=0;for(int t=0;t<16;t++)if(previous[t])n=write(out,n,ch,t,base(patch,t));reset();return n;
    }
    int compute(float[] src,int[][] routes,byte[] patch,int ch,byte[] out){
        Arrays.fill(used,false);Arrays.fill(delta,0);Arrays.fill(slew,0);
        for(int[] r:routes){
            if(r[0]==0||r[2]==64)continue;
            float x=src[r[0]-1];if(!Float.isFinite(x))continue;
            int t=r[1];used[t]=true;delta[t]+=Math.max(-1,Math.min(1,x))*(r[2]-64)/(r[2]<64?64f:63f);slew[t]=Math.max(slew[t],r[3]);
        }
        int n=0;
        for(int t=0;t<16;t++){
            if(!used[t]){
                if(previous[t])n=write(out,n,ch,t,base(patch,t));previous[t]=false;last[t]=-1;smooth[t]=0;continue;
            }
            previous[t]=true;
            // Time constant 0..~800 ms at a fixed 40 ms update period.
            float alpha=slew[t]==0?1f:(float)(1-Math.exp(-40.0/(6.3*slew[t])));
            smooth[t]+=alpha*(Math.max(-1,Math.min(1,delta[t]))-smooth[t]);
            int max=LSB[t]<0?127:16383;
            int v=Math.max(0,Math.min(max,Math.round(base(patch,t)+smooth[t]*max)));
            if(last[t]<0||Math.abs(v-last[t])>=(LSB[t]<0?1:3)){n=write(out,n,ch,t,v);last[t]=v;}
        }
        return n;
    }
}
