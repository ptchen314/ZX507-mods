package dev.walkman.zx507.modes;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Bluetooth receiver page, laid out as a player's now-playing screen: the phone and the
 * Walkman's volume step along the top, the cover as large as the screen allows, the codec and
 * the track number under it, the title, artist and album, how far the track has played, and
 * previous, play/pause and next. The track, its position and the controls come from AVRCP
 * through the Bluetooth app's own media session (BluetoothMediaBrowserService); the codec from
 * BtCodec; the volume from MasterVolume. The look is the kit's own (black and gold, icons
 * drawn as paths); it uses none of Sony's player artwork.
 *
 * While it waits for a phone, the page makes the Walkman discoverable, so a phone that has
 * not paired with it can find it; when a phone connects or the page closes it is connectable
 * only again. That is what Android's own "Pair new device" page does while it is open (its
 * AlwaysDiscoverable); otherwise only phones paired before could reach the receiver
 * (2026-11-30).
 */
public class BtReceiverActivity extends ModeScreen {
    private static final int A2DP_SINK = 11; // BluetoothProfile.A2DP_SINK, a system API
    private static final String SINK_CONNECTION =
            "android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED";
    private static final String SINK_PLAYING =
            "android.bluetooth.a2dp-sink.profile.action.PLAYING_STATE_CHANGED";
    private static final ComponentName BROWSER = new ComponentName("com.android.bluetooth",
            "com.android.bluetooth.avrcpcontroller.BluetoothMediaBrowserService");

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private final Runnable mCodecRefresh = this::refreshCodec;
    private MasterVolume mVolume;
    private BluetoothProfile mSink;
    private MediaBrowser mBrowser;
    private MediaController mController;
    private long mBrowserRetry;
    private boolean mDiscoverable;   // this page made the Walkman discoverable
    private long mScanModeRetry;

    private String mDevice;    // address of the phone the codec below is for
    private String mCodec;     // its codec, null if not known yet
    private int mRate = -1;
    private boolean mCodecBusy;
    private boolean mCodecAgain;
    private String mArtUri;
    private boolean mPlaying;
    private boolean mHasTrack;
    private String mHint = "";       // shown in the artist line while there is no track
    private long mDurationMs = -1;   // of the current track, -1 if not known
    private PlaybackState mState;

    private TextView mName;
    private TextView mStatus;
    private TextView mVolumeText;
    private LinearLayout mCodecRow;
    private TextView mCodecName;
    private TextView mCodecDetail;
    private ImageView mArt;
    private Glyph mArtPlaceholder;
    private TextView mTitle;
    private TextView mArtist;
    private TextView mAlbum;
    private TextView mTrackNo;
    private ProgressLine mProgress;
    private TextView mElapsed;
    private TextView mTotal;
    private LinearLayout mControls;
    private Glyph mPlayGlyph;

    private final BluetoothProfile.ServiceListener mSinkListener =
            new BluetoothProfile.ServiceListener() {
                @Override
                public void onServiceConnected(int profile, BluetoothProfile proxy) {
                    mSink = proxy;
                    refreshSoon();
                }

                @Override
                public void onServiceDisconnected(int profile) {
                    mSink = null;
                }
            };

    private final BroadcastReceiver mSinkReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // A new connection or a restarted stream: the codec may have changed.
            mHandler.removeCallbacks(mCodecRefresh);
            mHandler.postDelayed(mCodecRefresh, 400);
        }
    };

    private final MediaController.Callback mMediaCallback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            showTrack(metadata);
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            showPlayback(state);
        }

        @Override
        public void onSessionDestroyed() {
            dropBrowser();
        }
    };

    @Override
    CharSequence title() {
        return getString(R.string.screen_bt_title);
    }

    @Override
    protected void onCreate(Bundle saved) {
        mVolume = new MasterVolume(this);
        super.onCreate(saved);
    }

    @Override
    void buildBody(LinearLayout body) {
        body.setGravity(Gravity.CENTER_HORIZONTAL);

        // The phone and the volume.
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        mName = Style.text(this, 15, Style.TEXT, Style.MEDIUM);
        head.addView(mName, new LinearLayout.LayoutParams(-2, -2));
        mStatus = Style.text(this, 13, Style.MUTED, Style.MEDIUM);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Style.dp(this, 8);
        head.addView(mStatus, lp);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        head.addView(Style.label(this, getString(R.string.screen_volume)));
        mVolumeText = Style.text(this, 18, Style.TEXT, Style.LIGHT);
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Style.dp(this, 8);
        head.addView(mVolumeText, lp);
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Style.dp(this, 12);
        body.addView(head, lp);

        // The cover: square, as large as the space between the top row and the track.
        FrameLayout slot = new FrameLayout(this);
        CoverBox cover = new CoverBox(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Style.SURFACE);
        bg.setCornerRadius(Style.dp(this, 6));
        cover.setBackground(bg);
        cover.setClipToOutline(true);
        mArtPlaceholder = new Glyph(this, Glyph.NOTE, Style.LINE);
        int ph = Style.dp(this, 72);
        cover.addView(mArtPlaceholder, new FrameLayout.LayoutParams(ph, ph, Gravity.CENTER));
        mArt = new ImageView(this);
        mArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.addView(mArt, new FrameLayout.LayoutParams(-1, -1));
        slot.addView(cover, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        lp = new LinearLayout.LayoutParams(-1, 0, 1);
        lp.topMargin = Style.dp(this, 14);
        body.addView(slot, lp);

        // The codec, and the track's place in the phone's list.
        LinearLayout format = new LinearLayout(this);
        format.setGravity(Gravity.CENTER_VERTICAL);
        mCodecRow = new LinearLayout(this);
        mCodecRow.setGravity(Gravity.CENTER_VERTICAL);
        mCodecName = Style.badge(this);
        mCodecRow.addView(mCodecName);
        mCodecDetail = Style.text(this, 13, Style.MUTED, Style.MEDIUM);
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Style.dp(this, 10);
        mCodecRow.addView(mCodecDetail, lp);
        format.addView(mCodecRow, new LinearLayout.LayoutParams(0, -2, 1));
        mTrackNo = Style.text(this, 13, Style.MUTED, Style.MEDIUM);
        format.addView(mTrackNo, new LinearLayout.LayoutParams(-2, -2));
        lp = new LinearLayout.LayoutParams(-1, Style.dp(this, 26));
        lp.topMargin = Style.dp(this, 14);
        body.addView(format, lp);

        // The track.
        mTitle = Style.text(this, 19, Style.TEXT, Style.MEDIUM);
        mTitle.setGravity(Gravity.CENTER);
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Style.dp(this, 12);
        body.addView(mTitle, lp);
        mArtist = Style.text(this, 14, Style.MUTED, Style.MEDIUM);
        mArtist.setGravity(Gravity.CENTER);
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Style.dp(this, 7);
        body.addView(mArtist, lp);
        mAlbum = Style.text(this, 13, Style.MUTED, Style.LIGHT);
        mAlbum.setGravity(Gravity.CENTER);
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Style.dp(this, 4);
        body.addView(mAlbum, lp);

        // How far it has played.
        mProgress = new ProgressLine(this);
        lp = new LinearLayout.LayoutParams(-1, Style.dp(this, 14));
        lp.topMargin = Style.dp(this, 14);
        body.addView(mProgress, lp);
        LinearLayout times = new LinearLayout(this);
        mElapsed = Style.text(this, 12, Style.MUTED, Style.MEDIUM);
        times.addView(mElapsed, new LinearLayout.LayoutParams(0, -2, 1));
        mTotal = Style.text(this, 12, Style.MUTED, Style.MEDIUM);
        times.addView(mTotal, new LinearLayout.LayoutParams(-2, -2));
        lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Style.dp(this, 2);
        body.addView(times, lp);

        // Previous, play/pause, next.
        mControls = new LinearLayout(this);
        mControls.setGravity(Gravity.CENTER_VERTICAL);
        int small = Style.dp(this, 48), big = Style.dp(this, 58), gap = Style.dp(this, 34);
        Glyph prev = new Glyph(this, Glyph.PREV, Style.TEXT);
        prev.setContentDescription(getString(R.string.screen_previous));
        prev.setOnClickListener(v -> transport(Glyph.PREV));
        mControls.addView(prev, new LinearLayout.LayoutParams(small, small));
        FrameLayout play = new FrameLayout(this);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(Style.dp(this, 1.5f), Style.GOLD);
        play.setBackground(ring);
        mPlayGlyph = new Glyph(this, Glyph.PLAY, Style.GOLD);
        int g = Style.dp(this, 26);
        play.addView(mPlayGlyph, new FrameLayout.LayoutParams(g, g, Gravity.CENTER));
        play.setContentDescription(getString(R.string.screen_play_pause));
        play.setOnClickListener(v -> transport(Glyph.PLAY));
        lp = new LinearLayout.LayoutParams(big, big);
        lp.leftMargin = gap;
        lp.rightMargin = gap;
        mControls.addView(play, lp);
        Glyph next = new Glyph(this, Glyph.NEXT, Style.TEXT);
        next.setContentDescription(getString(R.string.screen_next));
        next.setOnClickListener(v -> transport(Glyph.NEXT));
        mControls.addView(next, new LinearLayout.LayoutParams(small, small));
        lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Style.dp(this, 10);
        lp.bottomMargin = Style.dp(this, 14);
        body.addView(mControls, lp);

        showTrack(null);
        showPlayback(null);
    }

    /** Square: the smaller of the width and height it is given, centred in its slot. */
    private static final class CoverBox extends FrameLayout {
        CoverBox(Context c) {
            super(c);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec), h = MeasureSpec.getSize(heightSpec);
            int side = MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED ? w
                    : Math.min(w, h);
            int exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY);
            super.onMeasure(exact, exact);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        mVolume.bind();
        BluetoothAdapter a = BtReceiver.adapter(this);
        if (a != null) {
            a.getProfileProxy(this, mSinkListener, A2DP_SINK);
        }
        IntentFilter f = new IntentFilter(SINK_CONNECTION);
        f.addAction(SINK_PLAYING);
        registerReceiver(mSinkReceiver, f, Context.RECEIVER_EXPORTED);
        refreshSoon();
    }

    @Override
    protected void onStop() {
        unregisterReceiver(mSinkReceiver);
        mHandler.removeCallbacks(mCodecRefresh);
        dropBrowser();
        BluetoothAdapter a = BtReceiver.adapter(this);
        discoverable(a, false);
        if (a != null && mSink != null) {
            a.closeProfileProxy(A2DP_SINK, mSink);
        }
        mSink = null;
        mVolume.unbind();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        mWorker.shutdownNow();
        super.onDestroy();
    }

    @Override
    boolean update() {
        boolean on = BtReceiver.isOn();
        boolean restarting = BtReceiver.isRestarting();
        BluetoothAdapter adapter = BtReceiver.adapter(this);
        boolean btOn = adapter != null && adapter.isEnabled();

        BluetoothDevice device = null;
        if (on && !restarting && btOn && mSink != null) {
            try {
                List<BluetoothDevice> l = mSink.getConnectedDevices();
                device = l.isEmpty() ? null : l.get(0);
            } catch (RuntimeException e) {
                device = null; // the Bluetooth process went away
            }
        }

        // mSink is null for a moment as the page starts, when a phone may be connected.
        discoverable(adapter, on && !restarting && btOn && mSink != null && device == null);

        String hint = "";
        mStatus.setText("");
        if (!on) {
            mName.setText(R.string.screen_bt_off);
        } else if (restarting) {
            mName.setText(R.string.screen_bt_restarting);
        } else if (!btOn) {
            mName.setText(R.string.screen_bt_bluetooth_off);
        } else if (device == null) {
            mName.setText(R.string.screen_bt_waiting);
            if (mDiscoverable) {
                mStatus.setText(R.string.screen_bt_discoverable);
            }
            String me = adapter.getName();
            hint = me == null ? "" : getString(R.string.screen_bt_hint, me);
        } else {
            String alias = device.getAlias();
            mName.setText(alias != null ? alias : device.getAddress());
            mStatus.setText(mPlaying ? R.string.screen_bt_playing : R.string.screen_bt_connected);
        }
        if (!hint.equals(mHint)) {
            mHint = hint;
            if (!mHasTrack) {
                mArtist.setText(hint);
            }
        }
        showProgress();

        showCodec(device);
        int v = mVolume.get();
        mVolumeText.setText(v < 0 ? "–" : Integer.toString(v));

        if (on && !restarting && btOn && mBrowser == null
                && SystemClock.uptimeMillis() >= mBrowserRetry) {
            connectBrowser();
        }
        if (!on && mBrowser != null) {
            dropBrowser();
        }

        boolean active = on || restarting;
        setButton(active ? R.string.screen_bt_end : R.string.screen_bt_start);
        return active;
    }

    /**
     * Discoverable while {@code want}; connectable only once this page no longer wants it, if
     * it was this page that made it discoverable. Set again if the stack's discoverable
     * timeout ends it while the page still waits.
     */
    private void discoverable(BluetoothAdapter a, boolean want) {
        if (a == null) {
            mDiscoverable = false;
            return;
        }
        if (!want) {
            if (mDiscoverable) {
                mDiscoverable = false;
                setScanMode(a, BluetoothAdapter.SCAN_MODE_CONNECTABLE);
            }
            return;
        }
        int mode;
        try {
            mode = a.getScanMode();
        } catch (RuntimeException e) {
            return; // the Bluetooth process went away
        }
        if (mode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE) {
            mDiscoverable = true;
        } else if (SystemClock.uptimeMillis() >= mScanModeRetry) {
            mScanModeRetry = SystemClock.uptimeMillis() + 5000;
            mDiscoverable = setScanMode(a, BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE);
        }
    }

    /** BluetoothAdapter.setScanMode, a system API (BLUETOOTH_PRIVILEGED) on Android 13. */
    private static boolean setScanMode(BluetoothAdapter a, int mode) {
        try {
            Object r = BluetoothAdapter.class.getMethod("setScanMode", int.class).invoke(a, mode);
            return Integer.valueOf(0).equals(r); // BluetoothStatusCodes.SUCCESS
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private void showCodec(BluetoothDevice device) {
        if (device == null) {
            mDevice = null;
            mCodec = null;
            mRate = -1;
            mCodecRow.setVisibility(View.INVISIBLE);
            return;
        }
        if (!device.getAddress().equals(mDevice)) {
            mDevice = device.getAddress();
            mCodec = null;
            mRate = -1;
            refreshCodec();
        }
        int[] ldac = BtCodec.ldac();
        String detail;
        if (ldac != null) {
            mCodec = "LDAC";
            detail = getString(R.string.screen_bt_ldac_detail, Style.khz(ldac[0]), ldac[1],
                    ldac[2]);
        } else {
            int rate = BtCodec.sampleRate(mSink, device);
            if (rate != mRate) {
                mRate = rate;
                refreshCodec(); // a reconfigured stream
            }
            if (rate <= 0) {
                detail = "";
            } else if ("LDAC".equals(mCodec)) {
                detail = getString(R.string.screen_khz, Style.khz(rate));
            } else {
                detail = getString(R.string.screen_bt_detail, Style.khz(rate), 16);
            }
        }
        mCodecName.setText(mCodec != null ? mCodec : "A2DP");
        mCodecDetail.setText(detail);
        mCodecRow.setVisibility(View.VISIBLE);
    }

    /** Reads the log on the worker; keeps the last answer if the log has nothing. */
    private void refreshCodec() {
        if (mCodecBusy) {
            mCodecAgain = true;
            return;
        }
        mCodecBusy = true;
        final String forDevice = mDevice;
        try {
            mWorker.execute(() -> {
                int sep = BtCodec.lastSinkSep();
                mHandler.post(() -> {
                    mCodecBusy = false;
                    String name = BtCodec.name(sep);
                    if (name != null && forDevice != null && forDevice.equals(mDevice)
                            && BtCodec.ldac() == null) {
                        mCodec = name;
                    }
                    if (mCodecAgain) {
                        mCodecAgain = false;
                        refreshCodec();
                    }
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            mCodecBusy = false;
        }
    }

    private void connectBrowser() {
        mBrowserRetry = SystemClock.uptimeMillis() + 3000;
        mBrowser = new MediaBrowser(this, BROWSER, new MediaBrowser.ConnectionCallback() {
            @Override
            public void onConnected() {
                if (mBrowser == null) {
                    return;
                }
                mController = new MediaController(BtReceiverActivity.this,
                        mBrowser.getSessionToken());
                mController.registerCallback(mMediaCallback, mHandler);
                showTrack(mController.getMetadata());
                showPlayback(mController.getPlaybackState());
            }

            @Override
            public void onConnectionSuspended() {
                dropBrowser();
            }

            @Override
            public void onConnectionFailed() {
                dropBrowser();
            }
        }, null);
        mBrowser.connect();
    }

    private void dropBrowser() {
        if (mController != null) {
            mController.unregisterCallback(mMediaCallback);
            mController = null;
        }
        if (mBrowser != null) {
            MediaBrowser b = mBrowser;
            mBrowser = null;
            try {
                b.disconnect();
            } catch (RuntimeException e) {
                // already gone
            }
        }
        showTrack(null);
        showPlayback(null);
    }

    private void transport(int which) {
        MediaController c = mController;
        if (c == null) {
            return;
        }
        MediaController.TransportControls t = c.getTransportControls();
        if (which == Glyph.PREV) {
            t.skipToPrevious();
        } else if (which == Glyph.NEXT) {
            t.skipToNext();
        } else if (mPlaying) {
            t.pause();
        } else {
            t.play();
        }
    }

    private void showPlayback(PlaybackState state) {
        boolean playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        if (playing && !mPlaying) {
            mHandler.removeCallbacks(mCodecRefresh);
            mHandler.postDelayed(mCodecRefresh, 400);
        }
        mPlaying = playing;
        mState = state;
        showProgress();
        if (mPlayGlyph != null) {
            mPlayGlyph.setKind(playing ? Glyph.PAUSE : Glyph.PLAY);
            boolean usable = mController != null;
            mControls.setAlpha(usable ? 1f : 0.3f);
            for (int i = 0; i < mControls.getChildCount(); i++) {
                mControls.getChildAt(i).setEnabled(usable);
            }
        }
    }

    private void showTrack(MediaMetadata md) {
        String title = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
        boolean any = title != null && !title.isEmpty();
        mHasTrack = any;
        mTitle.setText(any ? title : getString(R.string.screen_bt_no_track));
        mTitle.setTextColor(any ? Style.TEXT : Style.MUTED);
        mArtist.setText(any ? orEmpty(md.getString(MediaMetadata.METADATA_KEY_ARTIST)) : mHint);
        mAlbum.setText(any ? orEmpty(md.getString(MediaMetadata.METADATA_KEY_ALBUM)) : "");
        long duration = any ? md.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0;
        mDurationMs = duration > 0 ? duration : -1;
        long no = any ? md.getLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER) : 0;
        long of = any ? md.getLong(MediaMetadata.METADATA_KEY_NUM_TRACKS) : 0;
        mTrackNo.setText(no > 0 && of >= no ? no + " / " + of : "");
        showProgress();

        Bitmap bmp = null;
        String uri = null;
        if (md != null) {
            bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (bmp == null) {
                bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            uri = firstOf(md, MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                    MediaMetadata.METADATA_KEY_ART_URI,
                    MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
        }
        if (bmp != null) {
            mArtUri = null;
            showArt(bmp);
        } else if (uri == null) {
            mArtUri = null;
            showArt(null);
        } else if (!uri.equals(mArtUri)) {
            mArtUri = uri;
            showArt(null);
            final String want = uri;
            try {
                mWorker.execute(() -> {
                    Bitmap b = load(want);
                    mHandler.post(() -> {
                        if (want.equals(mArtUri)) {
                            showArt(b);
                        }
                    });
                });
            } catch (java.util.concurrent.RejectedExecutionException e) {
                // closing
            }
        }
    }

    /** The position now: AVRCP's last report moved on by the time since, while playing. */
    private void showProgress() {
        if (mProgress == null) {
            return;
        }
        PlaybackState st = mState;
        long pos = -1;
        if (mHasTrack && st != null
                && st.getPosition() != PlaybackState.PLAYBACK_POSITION_UNKNOWN) {
            pos = st.getPosition();
            if (st.getState() == PlaybackState.STATE_PLAYING) {
                pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime())
                        * st.getPlaybackSpeed());
            }
            if (pos < 0) {
                pos = 0;
            }
            if (mDurationMs > 0 && pos > mDurationMs) {
                pos = mDurationMs;
            }
        }
        String none = mHasTrack ? "\u2013:\u2013\u2013" : "";
        mProgress.set(pos >= 0 && mDurationMs > 0 ? (float) pos / mDurationMs : -1);
        mElapsed.setText(pos >= 0 ? clock(pos) : none);
        mTotal.setText(mDurationMs > 0 ? clock(mDurationMs) : none);
    }

    /** 83000 -> "1:23", 3723000 -> "1:02:03". */
    private static String clock(long ms) {
        long t = ms / 1000, h = t / 3600, m = t / 60 % 60, sec = t % 60;
        return h > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, sec)
                : String.format(java.util.Locale.ROOT, "%d:%02d", m, sec);
    }

    private void showArt(Bitmap b) {
        mArt.setImageBitmap(b);
        mArtPlaceholder.setVisibility(b == null ? View.VISIBLE : View.INVISIBLE);
    }

    private Bitmap load(String uri) {
        try (InputStream in = getContentResolver().openInputStream(Uri.parse(uri))) {
            return in == null ? null : BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            return null;
        }
    }

    private static String firstOf(MediaMetadata md, String... keys) {
        for (String k : keys) {
            String v = md.getString(k);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    @Override
    void onButton() {
        if (BtReceiver.set(this, !BtReceiver.isOn())) {
            refreshSoon();
        }
    }
}
