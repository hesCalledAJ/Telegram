package org.telegram.ui.Components;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.tgnet.tl.TL_bots;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.utils.twidget.WidgetMedia;
import org.telegram.utils.twidget.WidgetSandboxMessage;
import org.telegram.utils.twidget.WidgetSandboxTheme;

public final class BotHomeWidgetSnapshotRenderer implements WidgetSandboxPlayer.Host, WidgetMedia.PageHost {
    public interface Callback {
        void onSnapshot(Bitmap bitmap, boolean loaded, String error);
    }

    private static final long LOAD_TIMEOUT_MS = 15_000;
    private static final int MAX_BITMAP_DIMENSION = 2048;
    private static final long MAX_BITMAP_PIXELS = 4L * 1024 * 1024;

    private final int account;
    private final long botId;
    private final int appWidgetId;
    private final int widthPx;
    private final int heightPx;
    private final int backgroundColor;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());

    private WidgetSandboxMessage message;
    private WidgetSandboxPlayer player;
    private boolean released;
    private boolean delivered;
    private boolean renderQueued;
    private boolean timedOut;

    private final Runnable render = () -> {
        renderQueued = false;
        renderSnapshot();
    };
    private final Runnable timeout = () -> {
        timedOut = true;
        renderSnapshot();
    };

    public BotHomeWidgetSnapshotRenderer(int account, long botId, int appWidgetId, int widthPx, int heightPx, Callback callback) {
        this.account = account;
        this.botId = botId;
        this.appWidgetId = appWidgetId;
        int[] size = boundedSize(widthPx, heightPx);
        this.widthPx = size[0];
        this.heightPx = size[1];
        this.callback = callback;
        backgroundColor = Theme.getColor(Theme.key_windowBackgroundWhite);
    }

    public void start(TL_bots.TL_botProfileWidget widget) {
        runOnMain(() -> {
            if (released || delivered) return;
            if (widget == null || widget.payload == null) {
                deliver(null, false, "Bot has no available profile widget");
                return;
            }
            message = WidgetMedia.profileWidgetInstance(account, botId, widget, appWidgetId);
            if (message == null) {
                deliver(null, false, "Bot widget could not be loaded");
                return;
            }
            player = new WidgetSandboxPlayer(this, AndroidUtilities.density);
            showRuntime();
            main.removeCallbacks(timeout);
            main.postDelayed(timeout, LOAD_TIMEOUT_MS);
            scheduleRender();
        });
    }

    private void showRuntime() {
        if (message == null || released || delivered) return;
        message.setWidthPx(widthPx);
        message.setTheme(WidgetSandboxTheme.page(null));
        player.bind(message);
        player.setVisible(true);
        WidgetMedia.setPage(message, this);
        WidgetMedia.onShown(message);
    }

    private void scheduleRender() {
        if (released || delivered || renderQueued) return;
        renderQueued = true;
        main.post(render);
    }

    private void renderSnapshot() {
        if (released || delivered || message == null || player == null) return;
        Bitmap bitmap = null;
        try {
            bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(backgroundColor);
            player.draw(canvas, widthPx);
        } catch (Throwable error) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            deliver(null, false, error.getMessage() == null ? "Widget snapshot failed" : error.getMessage());
            return;
        }

        boolean loaded = message.hasLoadedFrame();
        String failure = message.failure();
        if (!loaded && !timedOut && failure == null) {
            bitmap.recycle();
            return;
        }
        String error = failure;
        if (!loaded && error == null) error = "Widget did not finish loading";
        deliver(bitmap, loaded, error);
    }

    private void deliver(Bitmap bitmap, boolean loaded, String error) {
        if (released || delivered) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            return;
        }
        delivered = true;
        main.removeCallbacks(timeout);
        main.removeCallbacks(render);
        renderQueued = false;
        try {
            callback.onSnapshot(bitmap, loaded, error);
            bitmap = null;
        } catch (Throwable callbackError) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        } finally {
            releaseRuntime();
            released = true;
        }
    }

    public void release() {
        runOnMain(() -> {
            if (released) return;
            released = true;
            main.removeCallbacks(timeout);
            main.removeCallbacks(render);
            releaseRuntime();
        });
    }

    private void releaseRuntime() {
        if (player != null) {
            player.setVisible(false);
            player.unbind();
            player = null;
        }
        if (message != null) {
            WidgetMedia.onHidden(message);
            WidgetMedia.setPage(message, null);
            WidgetMedia.releasePage(message);
            message = null;
        }
    }

    @Override
    public void onWidgetResized() {
        scheduleRender();
    }

    @Override
    public void invalidateWidget() {
        scheduleRender();
    }

    @Override
    public void disallowParentIntercept(boolean disallow) {
    }

    @Override
    public View hostView() {
        return null;
    }

    @Override
    public void restartWidget() {
        runOnMain(() -> {
            if (released || delivered || message == null || player == null) return;
            main.removeCallbacks(timeout);
            player.setVisible(false);
            player.unbind();
            WidgetMedia.onHidden(message);
            showRuntime();
            main.postDelayed(timeout, LOAD_TIMEOUT_MS);
        });
    }

    private void runOnMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) action.run();
        else main.post(action);
    }

    private static int[] boundedSize(int requestedWidth, int requestedHeight) {
        int width = Math.max(1, requestedWidth);
        int height = Math.max(1, requestedHeight);
        float scale = Math.min(1f, Math.min(MAX_BITMAP_DIMENSION / (float) width, MAX_BITMAP_DIMENSION / (float) height));
        double pixels = (double) width * height * scale * scale;
        if (pixels > MAX_BITMAP_PIXELS) scale *= (float) Math.sqrt(MAX_BITMAP_PIXELS / pixels);
        return new int[] {Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale))};
    }
}