package com.chrober.lmsmaterial.nowplaying;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/** Shared, deterministic navigation rules for the native font list. */
final class FontListNavigation {
    static final String[] CATEGORY_LABELS={"All categories","Sans serif","Serif","Display","Handwriting","Monospace"};
    static final String[] CATEGORY_KEYS={"all","sans-serif","serif","display","handwriting","monospace"};

    // Landscape layouts need enough width for both readable columns.
    // Use window dimensions and TV mode; portrait and narrow windows
    // always retain the single-column presentation.
    static boolean sideBySide(int widthDp,int heightDp){
        return sideBySide(widthDp,heightDp,false);
    }
    static boolean sideBySide(int widthDp,int heightDp,boolean television){
        return widthDp>=600 && heightDp>0 && (television||heightDp<=600)
                && (long)widthDp*5 >= (long)heightDp*6;
    }
    static int categoryIndex(String key){
        for(int i=0;i<CATEGORY_KEYS.length;i++)if(CATEGORY_KEYS[i].equals(key))return i;
        return 0;
    }
    static String categoryKey(int position){
        return position>=0&&position<CATEGORY_KEYS.length?CATEGORY_KEYS[position]:CATEGORY_KEYS[0];
    }
    static int repeatStep(long heldMillis){
        if(heldMillis>=3000)return 25;
        if(heldMillis>=1500)return 10;
        if(heldMillis>=500)return 3;
        return 1;
    }
    static int pageStep(int visibleRows){return Math.max(1,visibleRows-1);}
    static int target(int current,int delta,int count){
        if(count<=0)return -1;
        return (int)Math.max(0,Math.min(count-1L,(long)Math.max(0,current)+delta));
    }
    static String initial(String name){
        if(name==null||name.trim().isEmpty())return "#";
        String upper=name.trim().toUpperCase(Locale.ROOT);
        char ch=upper.charAt(0);
        return ch>='A'&&ch<='Z'?String.valueOf(ch):"#";
    }
    static List<String> initials(List<String> names){
        TreeSet<String> available=new TreeSet<>();
        for(String name:names)available.add(initial(name));
        return new ArrayList<>(available);
    }
    static int firstForInitial(List<String> names,String initial){
        for(int i=0;i<names.size();i++)if(initial(names.get(i)).equals(initial))return i;
        return -1;
    }
    private FontListNavigation(){}
}
