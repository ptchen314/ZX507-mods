package dev.walkman.zx507.modes;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;

/**
 * W.music's own icons, read from the installed app (the image carries Sony's W.music from the
 * owner's firmware) when ZX507 Home draws, so the home looks like W.music's library. Nothing
 * of W.music is copied into the kit: only the resource names are here, and a missing one
 * gives null, for which the home draws its own.
 */
final class WMusic {
    static final String PACKAGE = "com.sony.walkman.highresmediaplayer";

    // The library screen's "All songs", its keyword search, the mini player's play/pause
    // button (frame 01 shows play, 19 pause) and the cover shown when a track has none.
    static final String NOTE = "btn_music_library_filter_all_songs_normal";
    static final String SEARCH = "btn_music_library_filter_keyword_search_normal";
    static final String PLAY = "btn_audio_miniplayer_play_pause_normal_01";
    static final String PAUSE = "btn_audio_miniplayer_play_pause_normal_19";
    static final String NO_COVER = "ic_audio_miniplayer_substitute_jacket_picture";

    private final Resources mRes;

    WMusic(Context c) {
        Resources r = null;
        try {
            r = c.createPackageContext(PACKAGE, 0).getResources();
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            r = null;
        }
        mRes = r;
    }

    /** The drawable or mipmap of that name, or null. */
    Drawable get(String name) {
        if (mRes == null) {
            return null;
        }
        for (String type : new String[] {"drawable", "mipmap"}) {
            int id = mRes.getIdentifier(name, type, PACKAGE);
            if (id != 0) {
                try {
                    return mRes.getDrawable(id, null);
                } catch (RuntimeException e) {
                    return null;
                }
            }
        }
        return null;
    }
}
