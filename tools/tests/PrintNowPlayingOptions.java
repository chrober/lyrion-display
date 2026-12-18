package com.chrober.lmsmaterial.nowplaying;

/** Standalone JVM bridge for the browser layout regression harness. */
public final class PrintNowPlayingOptions {
    public static void main(String[] args) {
        if (args.length != 4 && args.length != 5)
            throw new IllegalArgumentException("progress tech queue toolbar [font]");
        System.out.print(NowPlayingDisplayOptions.script(0,
                Boolean.parseBoolean(args[0]), Boolean.parseBoolean(args[1]),
                Boolean.parseBoolean(args[2]), false, Boolean.parseBoolean(args[3]),
                false, true, true, args.length == 5 ? args[4] : DisplayFonts.DEFAULT));
    }
}
