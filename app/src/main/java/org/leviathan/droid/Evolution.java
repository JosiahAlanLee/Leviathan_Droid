package org.leviathan.droid;

import java.util.Random;

/** Deterministic, bounded patch genetics. No DSP or Android dependency. */
final class Evolution {
    static final int CHILDREN=6;
    static final String[] PROFILES={"Micro variation","Timbre mutation","Structural mutation"};
    // Linked genes are inherited as units: routes retain their endpoints,
    // and a source is inherited with the associated table/topology.
    private static final int[][] GENES={
        {0,9,10,11,12},{1},{2},{5},{6},{7},{8},
        {13,14,15},{16,17,18},{19,20,21},{22,23,24},
        {25,26,27},{28,29,30},{31,32,33,34,35},{36},{37},
        {39,41},{44,45,46,47}
    };
    static int[][] copy(int[][] p){
        int[][] result=new int[4][];
        for(int c=0;c<4;c++)result[c]=p[c].clone();
        return result;
    }
    static int differences(int[][] a,int[][] b){
        int count=0;
        for(int c=0;c<4;c++)for(int k=0;k<Program.COUNT;k++)if(a[c][k]!=b[c][k])count++;
        return count;
    }
    private static Random random(long seed,int generation,int candidate,int purpose){
        long z=seed^((long)generation*0x9e3779b97f4a7c15L)^((long)(candidate+1)*0x632be59bd9b4e019L)^purpose;
        z=(z^(z>>>30))*0xbf58476d1ce4e5b9L;z=(z^(z>>>27))*0x94d049bb133111ebL;
        return new Random(z^(z>>>31));
    }
    private static void nudge(int[] p,int k,int range,Random r){
        int delta=1+r.nextInt(range);if(r.nextBoolean())delta=-delta;
        int next=Program.limit(k,p[k]+delta);
        if(next==p[k])next=Program.limit(k,p[k]-delta);
        p[k]=next;
    }
    private static void pick(int[] p,int k,int max,Random r){
        int v=r.nextInt(max+1);
        if(v==p[k])v=(v+1)%(max+1);
        p[k]=v;
    }
    static int[][] child(int[][] parent,long seed,int generation,int candidate,int profile,int mask){
        if(profile<0||profile>2||mask<1||mask>15||candidate<0||candidate>=CHILDREN)throw new IllegalArgumentException("Evolution selection");
        Random r=random(seed,generation,candidate,11);
        int[][] out=copy(parent);
        int[] basic={1,2,5,6,7,8};
        for(int c=0;c<4;c++)if((mask&(1<<c))!=0){
            int[] p=out[c];int range=profile==0?9:profile==1?36:64;
            for(int k:basic)if(r.nextInt(100)<(profile==0?40:65))nudge(p,k,range,r);
            if(profile>=1){
                for(int k=13;k<25;k+=3)if(p[k]!=0){
                    if(r.nextBoolean())nudge(p,k+1,range,r);
                    if(r.nextBoolean())nudge(p,k+2,range,r);
                }
                // Do not turn a dormant feedback route on in timbre mode.
                for(int k:new int[]{25,28})if(p[k]!=0&&p[k+1]!=0&&r.nextBoolean())nudge(p,k+2,Math.min(18,range),r);
                if(p[0]==6&&p[9]==6)nudge(p,36,range,r);
                if(p[0]==4||p[0]==5||(p[0]==6&&p[9]==2))if(r.nextBoolean())pick(p,12,7,r);
                if(r.nextBoolean())nudge(p,31,range,r);
            }
            if(profile==2){
                // Explore synthesis structure, but do not choose an empty memory
                // source or a user asset that may not exist. Existing choices
                // can be inherited untouched.
                if(r.nextInt(100)<40)pick(p,0,6,r);
                if(p[0]==6){
                    if(r.nextBoolean())pick(p,9,6,r);
                    if(r.nextBoolean())pick(p,10,3,r);
                    if(r.nextBoolean())pick(p,11,3,r);
                }
                if(r.nextBoolean()){
                    int k=13+3*r.nextInt(4);
                    pick(p,k,4,r);p[k+1]=r.nextInt(64);p[k+2]=64+r.nextInt(64);
                }
                if(r.nextBoolean()){
                    int k=25+3*r.nextInt(2);
                    p[k]=1+r.nextInt(11);p[k+1]=1+r.nextInt(6);
                    // New feedback route starts at modest signed depth.
                    p[k+2]=64+(r.nextBoolean()?1:-1)*(8+r.nextInt(17));
                }
                if(r.nextBoolean())pick(p,32,6,r);
                if(r.nextBoolean())pick(p,33,3,r);
                if(r.nextBoolean())nudge(p,34,64,r);
            }
        }
        if(differences(parent,out)==0){
            int c=Integer.numberOfTrailingZeros(mask);
            nudge(out[c],1,rangeFor(profile),r);
        }
        return out;
    }
    private static int rangeFor(int profile){return profile==0?9:profile==1?36:64;}
    static int[][] breed(int[][] parent,int[][] a,int[][] b,long seed,int generation,int ai,int bi,int mask){
        Random r=random(seed,generation,ai*CHILDREN+bi,29);
        int[][] out=copy(parent);
        for(int c=0;c<4;c++)if((mask&(1<<c))!=0)
            for(int[] gene:GENES){
                int[] donor=r.nextBoolean()?a[c]:b[c];
                for(int k:gene)out[c][k]=donor[k];
            }
        return out;
    }
    static int[][] morph(int[][] a,int[][] b,int percent,int mask){
        if(percent<0||percent>100)throw new IllegalArgumentException("Morph amount");
        int[][] out=copy(a);
        for(int c=0;c<4;c++)if((mask&(1<<c))!=0){
            for(int[] gene:GENES)for(int k:gene){
                // Enumerations and seeds switch, never interpolate IDs.
                // Route endpoint/depth changes are coherent when the
                // destination/source itself changes.
                boolean discrete=Program.max(k)<127||k==34;
                if(k>=14&&k<25&&(k-13)%3!=0){
                    int start=13+3*((k-13)/3);discrete|=a[c][start]!=b[c][start];
                }
                if(k==27||k==30)discrete|=a[c][k-2]!=b[c][k-2]||a[c][k-1]!=b[c][k-1];
                out[c][k]=discrete?(percent<50?a[c][k]:b[c][k]):
                    (a[c][k]*(100-percent)+b[c][k]*percent+50)/100;
            }
        }
        return out;
    }
    static final class Session {
        final long seed;
        final int profile,mask;
        private final int[][] original;
        private int[][] parent,audition;
        private int generation=0;
        private String label="Parent";
        Session(int[][] p,long seed,int profile,int mask){
            if(profile<0||profile>2||mask<1||mask>15)throw new IllegalArgumentException("Evolution selection");
            original=copy(p);parent=copy(p);audition=copy(p);
            this.seed=seed;this.profile=profile;this.mask=mask;
        }
        int generation(){return generation;}
        String label(){return label;}
        int[][] original(){return copy(original);}
        int[][] parent(){return copy(parent);}
        int[][] audition(){return copy(audition);}
        int[][] candidate(int index){return child(parent,seed,generation,index,profile,mask);}
        void parentPreview(){audition=copy(parent);label="Parent";}
        void preview(int index){audition=candidate(index);label="Child "+(index+1);}
        void morphPreview(int index,int amount){
            audition=morph(parent,candidate(index),amount,mask);label="Child "+(index+1)+" / "+amount+"% morph";
        }
        void breedPreview(int a,int b){
            if(a==b)throw new IllegalArgumentException("Choose distinct parents");
            audition=breed(parent,candidate(a),candidate(b),seed,generation,a,b,mask);
            label="Cross "+(a+1)+" × "+(b+1);
        }
        void promote(){parent=copy(audition);generation++;label="Parent";}
        void reroll(){generation++;audition=copy(parent);label="Parent";}
    }
}
