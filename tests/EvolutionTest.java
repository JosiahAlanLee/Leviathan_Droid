package org.leviathan.droid;
import java.util.Arrays;
import java.io.*;
public class EvolutionTest {
    static void check(boolean x){if(!x)throw new AssertionError();}
    static boolean same(int[][] a,int[][] b){return Arrays.deepEquals(a,b);}
    static void protectedGenes(int[][] a,int[][] b,int mask){
        for(int c=0;c<4;c++){
            if((mask&(1<<c))==0)check(Arrays.equals(a[c],b[c]));
            for(int k:new int[]{3,4,38,40,42})check(a[c][k]==b[c][k]);
            for(int k=0;k<Program.COUNT;k++)check(b[c][k]==Program.limit(k,b[c][k]));
        }
    }
    public static void main(String[] args)throws Exception{
        int[][] p=new int[4][];
        for(int c=0;c<4;c++){
            p[c]=Program.DEFAULT.clone();p[c][0]=c;p[c][4]=30+c;p[c][38]=c%3;p[c][40]=97;p[c][42]=c;
        }
        int[][] initial=Evolution.copy(p);
        for(int profile=0;profile<3;profile++)for(int mask=1;mask<=15;mask++)for(int n=0;n<6;n++){
            int[][] a=Evolution.child(p,42,1,n,profile,mask);
            check(same(a,Evolution.child(p,42,1,n,profile,mask)));
            check(Evolution.differences(p,a)>0);
            protectedGenes(p,a,mask);
            if(profile==0)for(int c=0;c<4;c++)for(int k=0;k<Program.COUNT;k++)
                if(k!=1&&k!=2&&(k<5||k>8))check(p[c][k]==a[c][k]);
            if(profile==1)for(int c=0;c<4;c++){
                check(p[c][0]==a[c][0]&&p[c][9]==a[c][9]&&p[c][10]==a[c][10]&&p[c][11]==a[c][11]);
                check(p[c][25]==a[c][25]&&p[c][28]==a[c][28]);
            }
            check(same(a,PerformanceFile.decode(PerformanceFile.encode(a))));
        }
        check(same(initial,p));
        check(!same(Evolution.child(p,1,0,0,2,15),Evolution.child(p,2,0,0,2,15)));
        Evolution.Session s=new Evolution.Session(p,1234,2,5);
        int[][] a=s.candidate(0),b=s.candidate(1);
        s.preview(0);check(same(s.audition(),a));
        s.parentPreview();check(same(s.audition(),p));
        s.morphPreview(1,0);check(same(s.audition(),p));
        s.morphPreview(1,100);check(same(s.audition(),b));
        s.morphPreview(1,50);protectedGenes(p,s.audition(),5);
        s.breedPreview(0,1);int[][] bred=s.audition();protectedGenes(p,bred,5);
        // Route triples inherit intact, not unrelated selector and endpoint values.
        for(int c=0;c<4;c++)for(int k:new int[]{13,16,19,22,25,28}){
            int[] x=Arrays.copyOfRange(bred[c],k,k+3);
            check(Arrays.equals(x,Arrays.copyOfRange(a[c],k,k+3))||Arrays.equals(x,Arrays.copyOfRange(b[c],k,k+3)));
        }
        s.promote();check(s.generation()==1&&same(s.parent(),bred)&&same(s.original(),p));
        s.reroll();check(s.generation()==2&&same(s.parent(),bred)&&same(s.audition(),bred));
        s.preview(3);int[][] snapshot=s.audition();snapshot[0][0]=999;check(s.audition()[0][0]!=999);
        check(same(s.original(),p));
        // Parent/child categorical controls switch only at midpoint.
        int[][] pa=Evolution.copy(p),pb=Evolution.copy(p);pb[0][0]=6;pb[0][9]=6;pb[0][13]=3;pb[0][14]=100;pb[0][15]=12;
        int[][] m=Evolution.morph(pa,pb,49,1);check(m[0][0]==pa[0][0]&&m[0][13]==pa[0][13]&&m[0][14]==pa[0][14]);
        m=Evolution.morph(pa,pb,50,1);check(m[0][0]==6&&m[0][9]==6&&m[0][13]==3&&m[0][14]==100&&m[0][15]==12);
        System.out.println("Evolution determinism, scope, protected genes, morph, crossover and lineage tests passed");
    }
}
