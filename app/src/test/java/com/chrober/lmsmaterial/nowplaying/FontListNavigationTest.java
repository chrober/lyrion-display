package com.chrober.lmsmaterial.nowplaying;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public final class FontListNavigationTest {
    @Test public void accelerationUsesElapsedHoldTime(){
        assertEquals(1,FontListNavigation.repeatStep(499));
        assertEquals(3,FontListNavigation.repeatStep(500));
        assertEquals(3,FontListNavigation.repeatStep(1499));
        assertEquals(10,FontListNavigation.repeatStep(1500));
        assertEquals(10,FontListNavigation.repeatStep(2999));
        assertEquals(25,FontListNavigation.repeatStep(3000));
    }
    @Test public void pageJumpsOverlapOneRowAndClampToList(){
        assertEquals(7,FontListNavigation.pageStep(8));
        assertEquals(1,FontListNavigation.pageStep(0));
        assertEquals(0,FontListNavigation.target(3,-25,100));
        assertEquals(99,FontListNavigation.target(95,25,100));
        assertEquals(57,FontListNavigation.target(50,7,100));
        assertEquals(-1,FontListNavigation.target(0,1,0));
    }
    @Test public void jumpUsesOnlyFilteredInitials(){
        java.util.List<String> names=Arrays.asList("42dot Sans","Abel","Amatic SC","Caveat","Work Sans","WindSong");
        assertEquals(Arrays.asList("#","A","C","W"),FontListNavigation.initials(names));
        assertEquals(0,FontListNavigation.firstForInitial(names,"#"));
        assertEquals(1,FontListNavigation.firstForInitial(names,"A"));
        assertEquals(4,FontListNavigation.firstForInitial(names,"W"));
        assertEquals(-1,FontListNavigation.firstForInitial(names,"Z"));
    }
    @Test public void compactLandscapeUsesSideControlsOnlyWhenWideEnough(){
        assertTrue(FontListNavigation.sideBySide(960,540));
        assertTrue(FontListNavigation.sideBySide(600,360));
        assertFalse(FontListNavigation.sideBySide(599,360));
        assertFalse(FontListNavigation.sideBySide(720,650));
        assertFalse(FontListNavigation.sideBySide(1280,720,false));
        assertTrue(FontListNavigation.sideBySide(1280,720,true));
        assertFalse(FontListNavigation.sideBySide(360,640,true));
        assertFalse(FontListNavigation.sideBySide(600,550));
        assertFalse(FontListNavigation.sideBySide(360,640));
        assertFalse(FontListNavigation.sideBySide(900,0));
    }

    @Test public void categoryKeysAreStable(){
        assertEquals("sans-serif",FontListNavigation.categoryKey(1));
        assertEquals(4,FontListNavigation.categoryIndex("handwriting"));
        assertEquals(0,FontListNavigation.categoryIndex("obsolete"));
        assertEquals("all",FontListNavigation.categoryKey(-1));
    }
}
