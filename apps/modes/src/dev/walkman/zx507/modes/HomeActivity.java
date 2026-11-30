package dev.walkman.zx507.modes;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * The kit's home screen, a light alternative to Launcher3 and the default home (HomeDefault).
 * It looks like W.music's library screen: a title, the rounded search box, a two-column list
 * of icon and name (music, USB DAC, the Bluetooth receiver, Sony's Sound adjustment, the
 * apps, Settings, then the apps the owner pinned), and W.music's mini player along the bottom
 * for whatever is playing. The sizes and colours are W.music's (its library_top,
 * library_top_pager_fragment_item, mini_player and album_row layouts; C1-C3 and A1); its
 * icons are read from the installed W.music at run time (WMusic), and the ones it has no
 * counterpart for are the kit's own, drawn white.
 *
 * Kept light for the unit's GPU: an opaque black window, so the wallpaper is not composited
 * under it; plain views; no overscroll stretch; app icons and the cover drawn once into small
 * bitmaps on a worker thread; and a one-second tick only while it is visible. Launcher3 stays
 * installed, and the Recents button still opens its overview.
 */
public class HomeActivity extends Activity {
    private static final String PLAYER = WMusic.PACKAGE;
    private static final String SOUND_ADJUSTMENT = "com.sony.walkman.soundeffectapp";
    private static final String BLUETOOTH = "com.android.bluetooth";
    private static final String PINNED = "pinned";
    private static final int MENU_PIN = 1;
    private static final int MENU_UNPIN = 2;
    private static final int MENU_INFO = 3;

    // W.music's palette: C1, C2, C3, White1, and A1, the gold the kit uses too.
    private static final int WHITE = 0xFFFFFFFF;
    private static final int WHITE_60 = 0x99FFFFFF;
    private static final int WHITE_38 = 0x61FFFFFF;
    private static final int WHITE_20 = 0x33FFFFFF;
    private static final int GOLD = Style.GOLD;
    private static final Typeface W300 = Typeface.create(Typeface.SANS_SERIF, 300, false);
    private static final Typeface W400 = Typeface.create(Typeface.SANS_SERIF, 400, false);
    private static final Typeface W500 = Typeface.create(Typeface.SANS_SERIF, 500, false);

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            tick();
            mHandler.postDelayed(this, 1000);
        }
    };
    private final AppAdapter mAdapter = new AppAdapter();

    private WMusic mWMusic;
    private MasterVolume mVolume;
    private MediaSessionManager mSessions;
    private MediaController mController;
    private SharedPreferences mPrefs;
    private List<App> mApps = Collections.emptyList();
    private List<App> mShown = Collections.emptyList(); // mApps through the search
    private int mAppsGeneration;
    private int mArtGeneration;
    private Object mArtSource;  // the cover shown: a Bitmap, a URI string or null
    private int mIconPx;
    private Boolean mUsbShown;
    private Boolean mBtShown;
    private int mVolumeShown = Integer.MIN_VALUE;
    private Boolean mPlayingShown;

    private View mHome;
    private View mAppsPage;
    private ListView mList;
    private EditText mSearch;
    private TextView mVolumeText;
    private Mode mUsb;
    private Mode mBt;
    private LinearLayout mPinnedGrid;
    private TextView mPinnedHint;
    private LinearLayout mBar;
    private ThinLine mBarProgress;
    private ImageView mBarArt;
    private Drawable mNoCover;
    private TextView mBarTitle;
    private TextView mBarArtist;
    private ImageView mBarPlay;
    private Glyph mBarPlayGlyph;  // when W.music's button is not there
    private Drawable mPlayIcon;
    private Drawable mPauseIcon;

    /** A launchable activity, its icon already drawn at the home's size. */
    private static final class App {
        final ComponentName component;
        final String key;
        final String label;
        final Bitmap icon;

        App(ComponentName component, String label, Bitmap icon) {
            this.component = component;
            this.key = component.flattenToString();
            this.label = label;
            this.icon = icon;
        }
    }

    /** The USB DAC or receiver entry: gold, with "On" under its name, while the mode is on. */
    private static final class Mode {
        Drawable icon;
        TextView name;
        TextView state;
    }

    private final BroadcastReceiver mPackages = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            loadApps();
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener mSessionsChanged =
            this::pickSession;

    private final MediaController.Callback mMediaCallback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            showTrack();
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            showTrack();
        }

        @Override
        public void onSessionDestroyed() {
            setController(null);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        AudioRoute.applyOnce(this);
        mWMusic = new WMusic(this);
        mVolume = new MasterVolume(this);
        mSessions = getSystemService(MediaSessionManager.class);
        mPrefs = getSharedPreferences("home", MODE_PRIVATE);
        mIconPx = Style.dp(this, 48);
        getWindow().setBackgroundDrawable(new ColorDrawable(Style.BLACK));
        getWindow().setStatusBarColor(Style.BLACK);
        getWindow().setNavigationBarColor(Style.BLACK);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Style.BLACK);
        mHome = buildHome();
        mAppsPage = buildApps();
        mAppsPage.setVisibility(View.GONE);
        root.addView(mHome, new FrameLayout.LayoutParams(-1, -1));
        root.addView(mAppsPage, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        registerReceiver(mPackages, f, Context.RECEIVER_NOT_EXPORTED);
        loadApps();
    }

    @Override
    protected void onStart() {
        super.onStart();
        mVolume.bind();
        try {
            mSessions.addOnActiveSessionsChangedListener(mSessionsChanged, null, mHandler);
            pickSession(mSessions.getActiveSessions(null));
        } catch (SecurityException e) {
            pickSession(null);
        }
        mHandler.removeCallbacks(mTick);
        mTick.run();
    }

    @Override
    protected void onStop() {
        mHandler.removeCallbacks(mTick);
        mSessions.removeOnActiveSessionsChangedListener(mSessionsChanged);
        setController(null);
        mVolume.unbind();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(mPackages);
        mWorker.shutdownNow();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        showApps(false, false); // the Home button goes back to the first page
    }

    @Override
    public void onBackPressed() {
        showApps(false, false); // a home screen has nowhere else to go back to
    }

    // ---- The home page, after W.music's library_top

    private View buildHome() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // The title, and the Walkman's volume step where W.music has its buttons.
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        int side = Style.dp(this, 16);
        head.setPadding(side, 0, side, 0);
        TextView title = Style.text(this, 20, WHITE, W500);
        title.setText(R.string.home_title);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView volume = Style.text(this, 14, WHITE_60, W300);
        volume.setText(R.string.screen_volume);
        head.addView(volume);
        mVolumeText = Style.text(this, 20, WHITE, W300);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Style.dp(this, 8);
        head.addView(mVolumeText, lp);
        page.addView(head, new LinearLayout.LayoutParams(-1, Style.dp(this, 56)));

        // The search box opens the apps with the keyboard up.
        TextView search = Style.text(this, 16, WHITE_38, W300);
        search.setText(R.string.home_search);
        styleSearch(search);
        search.setOnClickListener(v -> showApps(true, true));
        page.addView(search, searchParams());

        ScrollView scroll = new ScrollView(this);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int edge = Style.dp(this, 9);
        content.setPadding(edge, Style.dp(this, 26), edge, Style.dp(this, 8));
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2));

        // What the player does, two to a row as W.music lists its library.
        mUsb = new Mode();
        mBt = new Mode();
        Drawable note = mWMusic.get(WMusic.NOTE);
        View music = note != null ? image(note, 0) : glyph(Glyph.NOTE);
        content.addView(row(
                entry(music, getString(R.string.home_music), null, v -> launch(PLAYER), null),
                entry(vector(R.drawable.ic_usbdac, mUsb), getString(R.string.usbdac_label), mUsb,
                        v -> start(new Intent(this, UsbDacActivity.class)), null)));
        content.addView(row(
                entry(vector(R.drawable.ic_btreceiver, mBt), getString(R.string.home_btreceiver),
                        mBt, v -> start(new Intent(this, BtReceiverActivity.class)), null),
                entry(vector(R.drawable.ic_dsee, null), getString(R.string.home_sound), null,
                        v -> launch(SOUND_ADJUSTMENT), null)));
        content.addView(row(
                entry(glyph(Glyph.APPS), getString(R.string.home_apps), null,
                        v -> showApps(true, false), null),
                entry(glyph(Glyph.GEAR), getString(R.string.home_settings), null,
                        v -> start(new Intent(Settings.ACTION_SETTINGS)), null)));

        // The apps the owner pinned, in the same rows.
        mPinnedGrid = new LinearLayout(this);
        mPinnedGrid.setOrientation(LinearLayout.VERTICAL);
        content.addView(mPinnedGrid, new LinearLayout.LayoutParams(-1, -2));
        mPinnedHint = Style.text(this, 14, WHITE_38, W300);
        mPinnedHint.setSingleLine(false);
        mPinnedHint.setText(R.string.home_pinned_hint);
        mPinnedHint.setVisibility(View.GONE); // until the apps are read
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Style.dp(this, 12);
        lp.leftMargin = Style.dp(this, 7);
        lp.rightMargin = Style.dp(this, 7);
        content.addView(mPinnedHint, lp);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        page.addView(buildMiniPlayer(), new LinearLayout.LayoutParams(-1, Style.dp(this, 72)));
        return page;
    }

    /** W.music's mini_player: a 2 dp line, the cover at the left, the track, play/pause. */
    private View buildMiniPlayer() {
        mBar = new LinearLayout(this);
        mBar.setOrientation(LinearLayout.VERTICAL);
        mBar.setBackground(ripple());
        mBar.setOnClickListener(v -> openPlayer());
        mBarProgress = new ThinLine(this);
        mBar.addView(mBarProgress, new LinearLayout.LayoutParams(-1, Style.dp(this, 2)));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        mNoCover = mWMusic.get(WMusic.NO_COVER);
        mBarArt = new ImageView(this);
        mBarArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (mNoCover == null) {
            mBarArt.setBackgroundColor(0xFF282828); // W.music's B1
        }
        int a = Style.dp(this, 64);
        row.addView(mBarArt, new LinearLayout.LayoutParams(a, a));

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setGravity(Gravity.CENTER_HORIZONTAL);
        mBarTitle = Style.text(this, 20, WHITE, W400);
        mBarTitle.setGravity(Gravity.CENTER);
        words.addView(mBarTitle, new LinearLayout.LayoutParams(-1, -2));
        mBarArtist = Style.text(this, 16, WHITE_60, W300);
        mBarArtist.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Style.dp(this, 8);
        words.addView(mBarArtist, lp);
        lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = Style.dp(this, 8);
        lp.rightMargin = Style.dp(this, 8);
        row.addView(words, lp);

        FrameLayout play = new FrameLayout(this);
        play.setContentDescription(getString(R.string.screen_play_pause));
        play.setOnClickListener(v -> playPause());
        mPlayIcon = mWMusic.get(WMusic.PLAY);
        mPauseIcon = mWMusic.get(WMusic.PAUSE);
        if (mPlayIcon != null && mPauseIcon != null) {
            mBarPlay = new ImageView(this);
            mBarPlay.setImageDrawable(mPlayIcon);
            play.addView(mBarPlay, new FrameLayout.LayoutParams(-1, -1));
        } else {
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setStroke(Style.dp(this, 1.5f), WHITE);
            FrameLayout circle = new FrameLayout(this);
            circle.setBackground(ring);
            mBarPlayGlyph = new Glyph(this, Glyph.PLAY, WHITE);
            int g = Style.dp(this, 22);
            circle.addView(mBarPlayGlyph, new FrameLayout.LayoutParams(g, g, Gravity.CENTER));
            int c = Style.dp(this, 50);
            play.addView(circle, new FrameLayout.LayoutParams(c, c, Gravity.CENTER));
        }
        int b = Style.dp(this, 60);
        lp = new LinearLayout.LayoutParams(b, b);
        lp.rightMargin = Style.dp(this, 2);
        row.addView(play, lp);
        mBar.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
        mBar.setVisibility(View.GONE);
        return mBar;
    }

    // ---- The apps page, a W.music list

    private View buildApps() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout back = new FrameLayout(this);
        back.setContentDescription(getString(R.string.home_back));
        back.setBackground(ripple());
        back.setOnClickListener(v -> showApps(false, false));
        int c = Style.dp(this, 18);
        back.addView(new Glyph(this, Glyph.BACK, WHITE),
                new FrameLayout.LayoutParams(c, c, Gravity.CENTER));
        head.addView(back, new LinearLayout.LayoutParams(Style.dp(this, 52), -1));
        TextView title = Style.text(this, 20, WHITE, W500);
        title.setText(R.string.home_apps);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(head, new LinearLayout.LayoutParams(-1, Style.dp(this, 56)));

        mSearch = new EditText(this);
        mSearch.setTextSize(16);
        mSearch.setTypeface(W300);
        mSearch.setTextColor(WHITE);
        mSearch.setHintTextColor(WHITE_38);
        mSearch.setHint(R.string.home_search);
        mSearch.setSingleLine(true);
        mSearch.setIncludeFontPadding(false);
        mSearch.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        mSearch.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        styleSearch(mSearch);
        mSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                filter();
            }
        });
        mSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (!mShown.isEmpty()) {
                launch(mShown.get(0));
            }
            return true;
        });
        page.addView(mSearch, searchParams());

        mList = new ListView(this);
        mList.setDivider(new ColorDrawable(0x1FFFFFFF));
        mList.setDividerHeight(Math.max(1, Style.dp(this, 0.7f)));
        mList.setSelector(new ColorDrawable(0));
        mList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mList.setAdapter(mAdapter);
        mList.setOnItemClickListener((p, v, pos, id) -> launch(mShown.get(pos)));
        mList.setOnItemLongClickListener((p, v, pos, id) -> {
            menu(v, mShown.get(pos));
            return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1);
        lp.topMargin = Style.dp(this, 8);
        page.addView(mList, lp);
        return page;
    }

    private void showApps(boolean apps, boolean typing) {
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        mAppsPage.setVisibility(apps ? View.VISIBLE : View.GONE);
        mHome.setVisibility(apps ? View.GONE : View.VISIBLE);
        if (!apps || !typing) {
            imm.hideSoftInputFromWindow(mSearch.getWindowToken(), 0);
            mSearch.clearFocus();
        }
        if (!apps) {
            mSearch.setText("");
            return;
        }
        mList.setSelection(0);
        if (typing) {
            mSearch.requestFocus();
            mSearch.post(() -> imm.showSoftInput(mSearch, InputMethodManager.SHOW_IMPLICIT));
        }
    }

    // ---- Pieces

    /** W.music's search box: 40 dp, a 1 dp outline, 20 dp corners, the magnifier first. */
    private void styleSearch(TextView t) {
        GradientDrawable box = new GradientDrawable();
        box.setColor(Style.BLACK);
        box.setCornerRadius(Style.dp(this, 20));
        box.setStroke(Math.max(1, Style.dp(this, 1)), WHITE_38);
        t.setBackground(box);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(Style.dp(this, 12), 0, Style.dp(this, 12), 0);
        Drawable glass = mWMusic.get(WMusic.SEARCH);
        if (glass != null) {
            int s = Style.dp(this, 24);
            glass.setBounds(0, 0, s, s);
            t.setCompoundDrawablesRelative(glass, null, null, null);
            t.setCompoundDrawablePadding(Style.dp(this, 8));
        }
    }

    private LinearLayout.LayoutParams searchParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Style.dp(this, 40));
        lp.leftMargin = Style.dp(this, 16);
        lp.rightMargin = Style.dp(this, 16);
        return lp;
    }

    /** W.music's touch feedback: a white ripple at 20 %. */
    private static Drawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(WHITE_20), null,
                new ColorDrawable(WHITE));
    }

    private View image(Drawable d, int pad) {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImageDrawable(d);
        v.setPadding(pad, pad, pad, pad);
        return v;
    }

    /** One of the app's vector icons, drawn white the size of W.music's glyphs. */
    private View vector(int drawable, Mode mode) {
        Drawable d = getDrawable(drawable).mutate();
        d.setTint(WHITE);
        if (mode != null) {
            mode.icon = d;
        }
        return image(d, Style.dp(this, 10));
    }

    private View glyph(int kind) {
        FrameLayout box = new FrameLayout(this);
        int g = Style.dp(this, 28);
        box.addView(new Glyph(this, kind, WHITE),
                new FrameLayout.LayoutParams(g, g, Gravity.CENTER));
        return box;
    }

    /**
     * One entry, after library_top_pager_fragment_item: the icon in a 48 dp box, then the
     * name, 16.5 sp light. A pinned app shows its own icon there.
     */
    private View entry(View icon, String name, Mode mode, View.OnClickListener click,
            View.OnLongClickListener longClick) {
        LinearLayout e = new LinearLayout(this);
        e.setGravity(Gravity.CENTER_VERTICAL);
        e.setBackground(ripple());
        e.setPadding(Style.dp(this, 9), 0, Style.dp(this, 9), 0);
        e.setOnClickListener(click);
        if (longClick != null) {
            e.setOnLongClickListener(longClick);
        }
        int box = Style.dp(this, 48);
        e.addView(icon, new LinearLayout.LayoutParams(box, box));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView label = Style.text(this, 16.5f, WHITE, W300);
        label.setText(name);
        words.addView(label, new LinearLayout.LayoutParams(-1, -2));
        if (mode != null) {
            mode.name = label;
            mode.state = Style.text(this, 12, GOLD, W400);
            mode.state.setText(R.string.home_on);
            mode.state.setVisibility(View.GONE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Style.dp(this, 4);
            words.addView(mode.state, lp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = Style.dp(this, 2);
        e.addView(words, lp);
        return e;
    }

    /** Two entries side by side, 85 dp high (W.music's 162 px at this screen's density). */
    private LinearLayout row(View left, View right) {
        LinearLayout r = new LinearLayout(this);
        r.addView(left, new LinearLayout.LayoutParams(0, Style.dp(this, 85), 1));
        if (right != null) {
            r.addView(right, new LinearLayout.LayoutParams(0, Style.dp(this, 85), 1));
        } else {
            r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        }
        return r;
    }

    /** The mini player's progress: 2 dp, white over 20 % white. */
    private static final class ThinLine extends View {
        private final Paint mPaint = new Paint();
        private float mFraction = -1;

        ThinLine(Context c) {
            super(c);
        }

        void set(float f) {
            if (f > 1) {
                f = 1;
            }
            if ((f < 0) != (mFraction < 0) || Math.abs(f - mFraction) > 0.001f) {
                mFraction = f;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            mPaint.setColor(WHITE_20);
            canvas.drawRect(0, 0, getWidth(), getHeight(), mPaint);
            if (mFraction > 0) {
                mPaint.setColor(WHITE);
                canvas.drawRect(0, 0, getWidth() * mFraction, getHeight(), mPaint);
            }
        }
    }

    private void tick() {
        mUsbShown = showMode(mUsb, UsbDac.requested(), mUsbShown);
        mBtShown = showMode(mBt, BtReceiver.isOn(), mBtShown);
        int v = mVolume.get();
        if (v != mVolumeShown) { // setText lays out again, so only on a change
            mVolumeShown = v;
            mVolumeText.setText(v < 0 ? "–" : Integer.toString(v));
        }
        showProgress();
    }

    private Boolean showMode(Mode m, boolean on, Boolean shown) {
        if (shown == null || shown != on) {
            m.icon.setTint(on ? GOLD : WHITE);
            m.name.setTextColor(on ? GOLD : WHITE);
            m.state.setVisibility(on ? View.VISIBLE : View.GONE);
        }
        return on;
    }

    // ---- Apps

    private void loadApps() {
        final int generation = ++mAppsGeneration;
        final PackageManager pm = getPackageManager();
        final String self = getPackageName();
        final int px = mIconPx;
        try {
            mWorker.execute(() -> {
                Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<App> apps = new ArrayList<>();
                for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
                    ActivityInfo a = r.activityInfo;
                    if (a == null || self.equals(a.packageName)) {
                        continue;
                    }
                    CharSequence label = r.loadLabel(pm);
                    apps.add(new App(new ComponentName(a.packageName, a.name),
                            label == null ? a.packageName : label.toString(),
                            render(r.loadIcon(pm), px)));
                }
                Collator collator = Collator.getInstance();
                apps.sort((x, y) -> collator.compare(x.label, y.label));
                mHandler.post(() -> {
                    if (generation == mAppsGeneration && !isDestroyed()) {
                        mApps = apps;
                        filter();
                        showPinned();
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            // closing
        }
    }

    /** The apps whose name holds what is typed in the search box. */
    private void filter() {
        String q = mSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            mShown = mApps;
        } else {
            List<App> l = new ArrayList<>();
            for (App a : mApps) {
                if (a.label.toLowerCase(Locale.ROOT).contains(q)) {
                    l.add(a);
                }
            }
            mShown = l;
        }
        mAdapter.notifyDataSetChanged();
    }

    /** Draws an icon (often adaptive, a masked layer pair) once, so a frame only copies it. */
    private static Bitmap render(Drawable d, int px) {
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        if (d != null) {
            d.setBounds(0, 0, px, px);
            d.draw(new Canvas(b));
        }
        return b;
    }

    /** W.music's album_row: 72 dp, the picture in a 72 dp square, the name at 16 sp. */
    private final class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return mShown.size();
        }

        @Override
        public Object getItem(int position) {
            return mShown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            LinearLayout row = (LinearLayout) convert;
            if (row == null) {
                Context c = HomeActivity.this;
                row = new LinearLayout(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(ripple());
                row.setLayoutParams(new AbsListView.LayoutParams(-1, Style.dp(c, 72)));
                ImageView icon = new ImageView(c);
                icon.setScaleType(ImageView.ScaleType.CENTER);
                row.addView(icon, new LinearLayout.LayoutParams(Style.dp(c, 72), -1));
                TextView name = Style.text(c, 16, WHITE, W400);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.leftMargin = Style.dp(c, 8);
                lp.rightMargin = Style.dp(c, 16);
                row.addView(name, lp);
            }
            App app = mShown.get(position);
            ((ImageView) row.getChildAt(0)).setImageBitmap(app.icon);
            ((TextView) row.getChildAt(1)).setText(app.label);
            return row;
        }
    }

    private List<String> pinned() {
        List<String> l = new ArrayList<>();
        for (String k : mPrefs.getString(PINNED, "").split("\n")) {
            if (!k.isEmpty()) {
                l.add(k);
            }
        }
        return l;
    }

    private void setPinned(List<String> l) {
        mPrefs.edit().putString(PINNED, String.join("\n", l)).apply();
        showPinned();
    }

    /** The pinned apps that are installed, in the order they were pinned, two to a row. */
    private void showPinned() {
        List<App> shown = new ArrayList<>();
        for (String k : pinned()) {
            for (App a : mApps) {
                if (a.key.equals(k)) {
                    shown.add(a);
                    break;
                }
            }
        }
        mPinnedGrid.removeAllViews();
        for (int i = 0; i < shown.size(); i += 2) {
            mPinnedGrid.addView(row(pinnedEntry(shown.get(i)),
                    i + 1 < shown.size() ? pinnedEntry(shown.get(i + 1)) : null));
        }
        mPinnedHint.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private View pinnedEntry(App app) {
        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImageBitmap(app.icon);
        int p = Style.dp(this, 3);
        icon.setPadding(p, p, p, p);
        return entry(icon, app.label, null, v -> launch(app), v -> {
            menu(v, app);
            return true;
        });
    }

    private void menu(View anchor, App app) {
        PopupMenu m = new PopupMenu(this, anchor);
        boolean isPinned = pinned().contains(app.key);
        m.getMenu().add(0, isPinned ? MENU_UNPIN : MENU_PIN, 0,
                isPinned ? R.string.home_unpin : R.string.home_pin);
        m.getMenu().add(0, MENU_INFO, 1, R.string.home_app_info);
        m.setOnMenuItemClickListener(item -> {
            List<String> l = pinned();
            switch (item.getItemId()) {
                case MENU_PIN:
                    l.remove(app.key);
                    l.add(app.key);
                    setPinned(l);
                    return true;
                case MENU_UNPIN:
                    l.remove(app.key);
                    setPinned(l);
                    return true;
                case MENU_INFO:
                    start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", app.component.getPackageName(), null)));
                    return true;
                default:
                    return false;
            }
        });
        m.show();
    }

    private void launch(App app) {
        start(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(app.component)
                .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
    }

    private void launch(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) {
            start(i);
        }
    }

    private void start(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            // removed or disabled meanwhile
        }
    }

    // ---- Now playing

    /** The session that is playing, else the first one with a track. */
    private void pickSession(List<MediaController> list) {
        MediaController pick = null;
        if (list != null) {
            for (MediaController c : list) {
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                    pick = c;
                    break;
                }
                if (pick == null && c.getMetadata() != null) {
                    pick = c;
                }
            }
        }
        setController(pick);
    }

    private void setController(MediaController c) {
        if (mController != null && c != null
                && mController.getSessionToken().equals(c.getSessionToken())) {
            showTrack();
            return;
        }
        if (mController != null) {
            mController.unregisterCallback(mMediaCallback);
        }
        mController = c;
        if (c != null) {
            c.registerCallback(mMediaCallback, mHandler);
        }
        mArtGeneration++;
        mArtSource = null;
        mBarArt.setImageDrawable(mNoCover);
        showTrack();
    }

    /** Shown while there is a track or something plays (a phone may send no track names). */
    private void showTrack() {
        MediaController c = mController;
        MediaMetadata md = c == null ? null : c.getMetadata();
        PlaybackState s = c == null ? null : c.getPlaybackState();
        boolean playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
        String title = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
        boolean hasTitle = title != null && !title.isEmpty();
        if (!hasTitle && !playing) {
            mBar.setVisibility(View.GONE);
            return;
        }
        mBar.setVisibility(View.VISIBLE);
        String artist = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_ARTIST);
        setIfChanged(mBarTitle, hasTitle ? title : appName(c.getPackageName()));
        setIfChanged(mBarArtist, artist == null ? "" : artist);
        mBarArtist.setVisibility(artist == null || artist.isEmpty() ? View.GONE : View.VISIBLE);
        if (mPlayingShown == null || mPlayingShown != playing) {
            mPlayingShown = playing;
            if (mBarPlay != null) {
                mBarPlay.setImageDrawable(playing ? mPauseIcon : mPlayIcon);
            } else {
                mBarPlayGlyph.setKind(playing ? Glyph.PAUSE : Glyph.PLAY);
            }
        }
        Object art = null;
        if (md != null) {
            art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (art == null) {
                art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            // The receiver's AVRCP cover comes as a content URI.
            for (String k : new String[] {MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                    MediaMetadata.METADATA_KEY_ART_URI}) {
                String u = md.getString(k);
                if (art == null && u != null && !u.isEmpty()) {
                    art = u;
                }
            }
        }
        showArt(art);
        showProgress();
    }

    /** The position now: the last report moved on by the time since, while playing. */
    private void showProgress() {
        MediaController c = mController;
        if (c == null || mBar.getVisibility() != View.VISIBLE) {
            return;
        }
        MediaMetadata md = c.getMetadata();
        PlaybackState s = c.getPlaybackState();
        long duration = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (s == null || duration <= 0
                || s.getPosition() == PlaybackState.PLAYBACK_POSITION_UNKNOWN) {
            mBarProgress.set(-1);
            return;
        }
        long pos = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime())
                    * s.getPlaybackSpeed());
        }
        mBarProgress.set(Math.max(0, pos) / (float) duration);
    }

    private String appName(String pkg) {
        if (BLUETOOTH.equals(pkg)) {
            return getString(R.string.home_btreceiver);
        }
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private static void setIfChanged(TextView t, String s) {
        if (!s.contentEquals(t.getText())) {
            t.setText(s);
        }
    }

    /**
     * A player's cover is often 1000 px or more; the bar gets a 64 dp copy, made once.
     * {@code src} is the cover's Bitmap or a content URI string for it.
     */
    private void showArt(Object src) {
        if (src == mArtSource || (src instanceof String && src.equals(mArtSource))) {
            return;
        }
        mArtSource = src;
        final int generation = ++mArtGeneration;
        if (src == null) {
            mBarArt.setImageDrawable(mNoCover);
            return;
        }
        final int px = Style.dp(this, 64);
        try {
            mWorker.execute(() -> {
                Bitmap small = square(src instanceof Bitmap ? (Bitmap) src
                        : load((String) src, px), px);
                mHandler.post(() -> {
                    if (generation == mArtGeneration) {
                        if (small != null) {
                            mBarArt.setImageBitmap(small);
                        } else {
                            mBarArt.setImageDrawable(mNoCover);
                        }
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            // closing
        }
    }

    /** Decodes a cover at the smallest power-of-two step still at least {@code px} across. */
    private Bitmap load(String uri, int px) {
        try {
            Uri u = Uri.parse(uri);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(u)) {
                BitmapFactory.decodeStream(in, null, o);
            }
            int sample = 1;
            while (Math.min(o.outWidth, o.outHeight) / (sample * 2) >= px) {
                sample *= 2;
            }
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            try (InputStream in = getContentResolver().openInputStream(u)) {
                return BitmapFactory.decodeStream(in, null, o);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap square(Bitmap src, int px) {
        if (src == null) {
            return null;
        }
        try {
            int w = src.getWidth(), h = src.getHeight(), side = Math.min(w, h);
            Bitmap sq = Bitmap.createBitmap(src, (w - side) / 2, (h - side) / 2, side, side);
            return Bitmap.createScaledBitmap(sq, px, px, true);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void playPause() {
        MediaController c = mController;
        if (c == null) {
            return;
        }
        PlaybackState s = c.getPlaybackState();
        if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
            c.getTransportControls().pause();
        } else {
            c.getTransportControls().play();
        }
    }

    /** The receiver's page for the Bluetooth receiver; otherwise the player's own screen. */
    private void openPlayer() {
        MediaController c = mController;
        if (c == null) {
            return;
        }
        if (BLUETOOTH.equals(c.getPackageName())) {
            start(new Intent(this, BtReceiverActivity.class));
            return;
        }
        PendingIntent pi = c.getSessionActivity();
        if (pi != null) {
            try {
                pi.send();
                return;
            } catch (PendingIntent.CanceledException e) {
                // fall through to the app's launcher entry
            }
        }
        launch(c.getPackageName());
    }
}
