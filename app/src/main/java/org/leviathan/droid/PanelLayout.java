package org.leviathan.droid;
/** Width rules shared by the responsive activity and host tests. */
final class PanelLayout {
    static float scale(int i){return new float[]{.85f,1f,1.25f,1.5f}[Math.max(0,Math.min(3,i))];}
    static int columns(float usableDp){return usableDp>=900?4:usableDp>=580?2:1;}
}
