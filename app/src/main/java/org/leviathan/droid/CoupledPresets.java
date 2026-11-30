package org.leviathan.droid;
/** Complete deterministic experimental performances, or routing-only clear. */
final class CoupledPresets {
    static final String[] NAMES={"Ring of four","Clocked registers","Resonator lattice","Clear coupling"};
    static int[][] build(int preset,int[][] current){
        int[][] out=new int[4][];
        for(int c=0;c<4;c++){
            int[] p=preset==3?current[c].clone():Program.DEFAULT.clone();
            out[c]=p;
            if(preset==3){p[25]=p[26]=p[28]=p[29]=0;p[27]=p[30]=64;continue;}
            p[0]=6;p[4]=70;p[1]=45+10*c;p[2]=55;p[34]=17+19*c;
            p[25]=1+(c+3)%4;p[26]=5;p[27]=90;
            if(preset==0){
                p[9]=5;p[10]=c%2;p[11]=0;p[28]=5;p[29]=3;p[30]=84;p[31]=42+c*7;
            }else if(preset==1){
                p[9]=2;p[12]=c;p[10]=1;p[11]=1;p[32]=2+c;p[33]=c;p[35]=(c+3)%4;
                p[28]=8+(c+1)%4;p[29]=1;p[30]=108;p[27]=78;
            }else{
                p[9]=4;p[11]=0;p[7]=76;p[8]=106;p[28]=6;p[29]=3;p[30]=85;p[31]=40+c*8;
            }
        }
        return out;
    }
}
