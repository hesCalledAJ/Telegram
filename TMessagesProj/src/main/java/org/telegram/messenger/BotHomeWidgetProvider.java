package org.telegram.messenger;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.RemoteViews;

import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.BotHomeWidgetSnapshotRenderer;
import org.telegram.ui.LaunchActivity;

import java.util.HashMap;
import java.util.Map;

public final class BotHomeWidgetProvider extends AppWidgetProvider {
    private static final HashMap<Integer, BotHomeWidgetSnapshotRenderer> renderers = new HashMap<>();
    private static final HashMap<Integer, Long> fullUserRequests = new HashMap<>();

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) updateWidget(context, manager, id);
    }

    @Override
    public void onRestored(Context context, int[] oldIds, int[] newIds) {
        SharedPreferences prefs = context.getSharedPreferences(BotHomeWidgetPinReceiver.PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit();
        for (int i = 0; i < Math.min(oldIds.length, newIds.length); i++) {
            int oldId = oldIds[i];
            int newId = newIds[i];
            if (prefs.contains("account_" + oldId)) editor.putInt("account_" + newId, prefs.getInt("account_" + oldId, -1));
            if (prefs.contains("bot_" + oldId)) editor.putLong("bot_" + newId, prefs.getLong("bot_" + oldId, 0));
            if (prefs.getBoolean("rendered_" + oldId, false)) editor.putBoolean("rendered_" + newId, true);
            editor.remove("account_" + oldId).remove("bot_" + oldId).remove("rendered_" + oldId);
            fullUserRequests.remove(oldId);
            BotHomeWidgetSnapshotRenderer renderer = renderers.remove(oldId);
            if (renderer != null) renderer.release();
        }
        editor.apply();
        super.onRestored(context, oldIds, newIds);
    }

    @Override
    public void onDeleted(Context context, int[] ids) {
        SharedPreferences.Editor editor = context.getSharedPreferences(BotHomeWidgetPinReceiver.PREFS, Context.MODE_PRIVATE).edit();
        for (int id : ids) {
            editor.remove("account_" + id).remove("bot_" + id).remove("rendered_" + id);
            fullUserRequests.remove(id);
            BotHomeWidgetSnapshotRenderer renderer = renderers.remove(id);
            if (renderer != null) renderer.release();
        }
        editor.apply();
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        updateWidget(context, manager, id);
    }

    public static void removeAccount(int account) {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(BotHomeWidgetPinReceiver.PREFS, Context.MODE_PRIVATE);
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        SharedPreferences.Editor editor = prefs.edit();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith("account_") || !(entry.getValue() instanceof Integer) || (Integer) entry.getValue() != account) continue;
            int id;
            try { id = Integer.parseInt(key.substring(8)); } catch (NumberFormatException ignored) { continue; }
            editor.remove(key).remove("bot_" + id).remove("rendered_" + id);
            fullUserRequests.remove(id);
            BotHomeWidgetSnapshotRenderer renderer = renderers.remove(id);
            if (renderer != null) renderer.release();
            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.bot_home_widget);
            views.setTextViewText(R.id.bot_home_widget_status, "Telegram account signed out");
            manager.updateAppWidget(id, views);
        }
        editor.apply();
    }

    private static boolean isStillBound(Context context, int appWidgetId, int account, long botId) {
        SharedPreferences prefs = context.getSharedPreferences(BotHomeWidgetPinReceiver.PREFS, Context.MODE_PRIVATE);
        return prefs.getInt("account_" + appWidgetId, -1) == account && prefs.getLong("bot_" + appWidgetId, 0) == botId;
    }

    public static void refreshBot(int account, long botId) {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(BotHomeWidgetPinReceiver.PREFS, Context.MODE_PRIVATE);
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (java.util.Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith("bot_")) continue;
            int id;
            try {
                id = Integer.parseInt(key.substring(4));
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (entry.getValue() instanceof Long && ((Long) entry.getValue()) == botId && prefs.getInt("account_" + id, -1) == account) {
                updateWidget(context, manager, id);
            }
        }
    }

    public static void updateWidget(Context context, AppWidgetManager manager, int appWidgetId) {
        SharedPreferences prefs = context.getSharedPreferences(BotHomeWidgetPinReceiver.PREFS, Context.MODE_PRIVATE);
        int account = prefs.getInt("account_" + appWidgetId, -1);
        long botId = prefs.getLong("bot_" + appWidgetId, 0);
        RemoteViews views = new RemoteViews(context.getPackageName(), org.telegram.messenger.R.layout.bot_home_widget);
        Intent launch = new Intent(context, BotHomeWidgetClickReceiver.class)
                .setAction("com.tmessages.openchat.botwidget." + appWidgetId)
                .putExtra(BotHomeWidgetClickReceiver.EXTRA_APP_WIDGET_ID, appWidgetId)
                .putExtra(BotHomeWidgetClickReceiver.EXTRA_ACCOUNT, account)
                .putExtra(BotHomeWidgetClickReceiver.EXTRA_BOT_ID, botId);
        PendingIntent click = PendingIntent.getBroadcast(context, appWidgetId, launch, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(org.telegram.messenger.R.id.bot_home_widget_root, click);

        if (account < 0 || botId <= 0) {
            views.setTextViewText(org.telegram.messenger.R.id.bot_home_widget_status, "Open a bot profile and add its widget");
            manager.updateAppWidget(appWidgetId, views);
            return;
        }

        ApplicationLoader.postInitApplication();
        MessagesController controller = MessagesController.getInstance(account);
        TLRPC.UserFull full = controller.getUserFull(botId);
        if (full == null) {
            TLRPC.User bot = controller.getUser(botId);
            long now = android.os.SystemClock.elapsedRealtime();
            Long lastRequest = fullUserRequests.get(appWidgetId);
            if (bot != null && (lastRequest == null || now - lastRequest > 30_000L)) {
                fullUserRequests.put(appWidgetId, now);
                controller.loadFullUser(bot, 0, true, loaded -> AndroidUtilities.runOnUIThread(() -> AndroidUtilities.runOnUIThread(() -> {
                    fullUserRequests.remove(appWidgetId);
                    if (isStillBound(context, appWidgetId, account, botId)) updateWidget(context, AppWidgetManager.getInstance(context), appWidgetId);
                })));
            }
            if (!prefs.getBoolean("rendered_" + appWidgetId, false)) {
                views.setTextViewText(org.telegram.messenger.R.id.bot_home_widget_status, bot == null
                        ? "Open Telegram to load this bot's profile data."
                        : "Loading bot widget data…");
                manager.updateAppWidget(appWidgetId, views);
            }
            return;
        }
        if (full.bot_profile_widget == null) {
            views.setTextViewText(org.telegram.messenger.R.id.bot_home_widget_status, "This bot does not currently provide a profile widget.");
            views.setViewVisibility(org.telegram.messenger.R.id.bot_home_widget_image, android.view.View.GONE);
            views.setViewVisibility(org.telegram.messenger.R.id.bot_home_widget_status, android.view.View.VISIBLE);
            manager.updateAppWidget(appWidgetId, views);
            prefs.edit().putBoolean("rendered_" + appWidgetId, false).apply();
            return;
        }

        Bundle options = manager.getAppWidgetOptions(appWidgetId);
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.max(1, Math.round(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) * density));
        int height = Math.max(1, Math.round(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110) * density));
        BotHomeWidgetSnapshotRenderer old = renderers.remove(appWidgetId);
        if (old != null) old.release();
        final BotHomeWidgetSnapshotRenderer[] holder = new BotHomeWidgetSnapshotRenderer[1];
        BotHomeWidgetSnapshotRenderer renderer = new BotHomeWidgetSnapshotRenderer(account, botId, appWidgetId, width, height, (bitmap, loaded, error) -> {
            if (renderers.get(appWidgetId) != holder[0]) {
                if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
                return;
            }
            renderers.remove(appWidgetId);
            if (bitmap != null && loaded) {
                RemoteViews result = new RemoteViews(context.getPackageName(), org.telegram.messenger.R.layout.bot_home_widget);
                result.setImageViewBitmap(org.telegram.messenger.R.id.bot_home_widget_image, bitmap);
                result.setViewVisibility(org.telegram.messenger.R.id.bot_home_widget_image, android.view.View.VISIBLE);
                result.setViewVisibility(org.telegram.messenger.R.id.bot_home_widget_status, android.view.View.GONE);
                result.setOnClickPendingIntent(org.telegram.messenger.R.id.bot_home_widget_root, click);
                manager.updateAppWidget(appWidgetId, result);
                prefs.edit().putBoolean("rendered_" + appWidgetId, true).apply();
                bitmap.recycle();
            } else {
                if (!prefs.getBoolean("rendered_" + appWidgetId, false)) {
                    RemoteViews result = new RemoteViews(context.getPackageName(), org.telegram.messenger.R.layout.bot_home_widget);
                    result.setTextViewText(org.telegram.messenger.R.id.bot_home_widget_status, error == null ? "Widget could not be rendered" : error);
                    result.setOnClickPendingIntent(org.telegram.messenger.R.id.bot_home_widget_root, click);
                    manager.updateAppWidget(appWidgetId, result);
                }
                if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            }
        });
        holder[0] = renderer;
        renderers.put(appWidgetId, renderer);
        renderer.start(full.bot_profile_widget);
    }
}
