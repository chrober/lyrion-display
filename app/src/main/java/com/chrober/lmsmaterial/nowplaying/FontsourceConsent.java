package com.chrober.lmsmaterial.nowplaying;

import android.content.Context;
import android.content.SharedPreferences;

/** Versioned, local-only permission for the optional external font service. */
final class FontsourceConsent {
    static final int NOTICE_VERSION=1;
    static final String POLICY_URL="https://github.com/chrober/lyrion-display/blob/main/PRIVACY.md";
    static final String NOTICE="Online fonts use Fontsource (api.fontsource.org) and its CDN "
            +"jsDelivr (cdn.jsdelivr.net). These services receive your IP address, technical "
            +"request information and the requested font files or metadata. They may retain "
            +"request logs or process them outside your country. No search terms, music library, "
            +"playback information or Lyrion server details are sent by this feature. "
            +"Online access is optional and can be disabled here at any time. "
            +"Downloaded fonts remain available offline.";
    private final SharedPreferences prefs;
    FontsourceConsent(Context context){
        prefs=context.getSharedPreferences("online_font_privacy",Context.MODE_PRIVATE);
    }
    boolean enabled(){return prefs.getInt("allowed_notice",0)==NOTICE_VERSION;}
    boolean needsNotice(){return prefs.getInt("seen_notice",0)!=NOTICE_VERSION;}
    // A display preference, not permission to contact the provider.
    boolean previewsEnabled(){return prefs.getBoolean("show_previews",false);}
    void setPreviewsEnabled(boolean enabled){prefs.edit().putBoolean("show_previews",enabled).apply();}
    String category(){return FontListNavigation.categoryKey(
            FontListNavigation.categoryIndex(prefs.getString("font_category","all")));}
    void setCategory(String key){prefs.edit().putString("font_category",
            FontListNavigation.categoryKey(FontListNavigation.categoryIndex(key))).apply();}
    void markSeen(){prefs.edit().putInt("seen_notice",NOTICE_VERSION).apply();}
    void setEnabled(boolean enabled){
        prefs.edit().putInt("seen_notice",NOTICE_VERSION)
                .putInt("allowed_notice",enabled?NOTICE_VERSION:0)
                .putLong("generation",prefs.getLong("generation",0)+1)
                .apply();
    }
    FontsourceClient.Session session(){
        long generation=prefs.getLong("generation",0);
        return new FontsourceClient.Session(() -> enabled()&&prefs.getLong("generation",0)==generation);
    }
}
