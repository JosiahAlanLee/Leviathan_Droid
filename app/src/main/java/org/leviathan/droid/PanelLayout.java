package org.leviathan.droid;
/** Width rules shared by the responsive activity and host tests. */
final class PanelLayout {
    static int columns(float usableDp){return usableDp>=900?4:usableDp>=580?2:1;}
}
