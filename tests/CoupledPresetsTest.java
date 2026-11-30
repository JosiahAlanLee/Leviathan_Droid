package org.leviathan.droid;
import java.util.Arrays;
public class CoupledPresetsTest {
    public static void main(String[] args){
        if(Program.DEFAULT.length!=Program.COUNT)throw new AssertionError("schema length");
        int[][] p=new int[4][];for(int c=0;c<4;c++)p[c]=Program.DEFAULT.clone();
        for(int i=0;i<3;i++){
            int[][] a=CoupledPresets.build(i,p),b=CoupledPresets.build(i,p);
            if(!Arrays.deepEquals(a,b))throw new AssertionError("non deterministic");
            for(int[] row:a)for(int k=0;k<Program.COUNT;k++)if(row[k]!=Program.limit(k,row[k]))throw new AssertionError("range "+k);
            int[][] clear=CoupledPresets.build(3,a);
            for(int c=0;c<4;c++){
                if(clear[c][25]!=0||clear[c][28]!=0)throw new AssertionError("not clear");
                for(int k=0;k<25;k++)if(clear[c][k]!=a[c][k])throw new AssertionError("changed old parameter");
            }
        }
        System.out.println("Coupled performance tests passed");
    }
}
