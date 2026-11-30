package org.leviathan.droid;
public class PanelLayoutTest {
    public static void main(String[] args){
        if(PanelLayout.columns(360)!=1||PanelLayout.columns(579)!=1||PanelLayout.columns(580)!=2||
           PanelLayout.columns(899)!=2||PanelLayout.columns(900)!=4||PanelLayout.columns(1920)!=4)throw new AssertionError();
        System.out.println("Responsive panel breakpoint tests passed");
    }
}
