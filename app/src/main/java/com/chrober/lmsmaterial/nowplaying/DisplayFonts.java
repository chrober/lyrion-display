package com.chrober.lmsmaterial.nowplaying;

/** Local, explicitly selected typefaces. No external service or font API. */
final class DisplayFonts {
    static final String DEFAULT = "default";
    static final String REQUEST_PREFIX = "/material/lyrion-display-fonts/";
    static final String[] KEYS = {
            DEFAULT, "just-another-hand", "boogaloo", "salsa", "loved-by-the-king",
            "style-script", "patrick-hand-sc", "dr-sugiyama", "arya", "bellefair",
            "barlow-condensed", "instrument-serif", "jolly-lodger", "league-gothic"
    };
    static final String[] LABELS = {
            "Default (Material Skin)", "Just Another Hand", "Boogaloo", "Salsa",
            "Loved by the King", "Style Script", "Patrick Hand SC", "Dr Sugiyama",
            "Arya", "Bellefair", "Barlow Condensed", "Instrument Serif",
            "Jolly Lodger", "League Gothic"
    };

    static int index(String key) {
        for (int i = 0; i < KEYS.length; i++) {
            if (KEYS[i].equals(key)) return i;
        }
        return 0;
    }

    private static String[] weights(String key) {
        if ("barlow-condensed".equals(key)) return new String[]{"regular", "medium", "bold"};
        if ("arya".equals(key)) return new String[]{"regular", "bold"};
        return new String[]{"regular"};
    }

    // Only the catalog's actual TTF files may be served. Never interpret
    // an arbitrary URL as an asset path.
    static String assetForPath(String path) {
        if (path == null || !path.startsWith(REQUEST_PREFIX)) return null;
        for (int i = 1; i < KEYS.length; i++) {
            String key = KEYS[i];
            for (String weight : weights(key)) {
                String relative = key + "/" + weight + ".ttf";
                if (path.equals(REQUEST_PREFIX + relative)) return "fonts/" + relative;
            }
        }
        return null;
    }

    static void appendCss(StringBuilder css, String selected) {
        String key = KEYS[index(selected)];
        if (DEFAULT.equals(key)) return;
        String family = "LyrionDisplay-" + key;
        for (String weight : weights(key)) {
            int number = "bold".equals(weight) ? 700 : "medium".equals(weight) ? 500 : 400;
            css.append("@font-face{font-family:").append(family)
               .append(";font-style:normal;font-weight:").append(number)
               .append(";src:url(").append(REQUEST_PREFIX).append(key).append("/")
               .append(weight).append(".ttf);font-display:swap;}");
        }
        // The native track-info subtree supplies all layout and text metrics.
        // Leave Material's time labels, toolbar, tech row and icon fonts alone.
        css.append("#np-track-info{font-family:").append(family)
           .append(",Roboto,sans-serif;}");
    }

    private DisplayFonts() { }
}
