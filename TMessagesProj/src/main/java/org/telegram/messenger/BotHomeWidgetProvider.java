package org.telegram.messenger;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.RemoteViews;

import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.BotHomeWidgetSnapshotRenderer;
import org.telegram.ui.LaunchActivity;

import java.util.HashMap;

public final class BotHomeWidgetProvider extends AppWidgetProvider {
    private static final HashMap<Integer, BotHomeWidgetSnapshotRenderer> renderers = new HashMap<>();

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) updateWidget(context, manager, id);
    }

    @Override
    public void onDeleted(Context context, int[] ids) {
        SharedPreferences.Editor editor = context.getSharedPreferences(BotHomeWidgetPinReceiver.PREFS, Context.MODE_PRIVATE).edit();
        for (int id : ids) {
            editor.remove("account_" + id).remove("bot_" + id);
            BotHomeWidgetSnapshotRenderer renderer = renderers.remove(id);
            if (renderer != null) renderer.release();
        }
        editor.apply();
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        updateWidget(context, manager, id);
    }

    public static void updateWidget(Context context, AppWidgetManager manager, int appWidgetId) {
        SharedPreferences prefs = context.getSharedPreferences(BotHomeWidgetPinReceiver.PREFS, Context.MODE_PRIVATE);
        int account = prefs.getInt("account_" + appWidgetId, -1);
        long botId = prefs.getLong("bot_" + appWidgetId, 0);
        RemoteViews views = new RemoteViews(context.getPackageName(), org.telegram.messenger.R.layout.bot_home_widget);
        Intent launch = new Intent(context, LaunchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent click = PendingIntent.getActivity(context, appWidgetId, launch, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(org.telegram.messenger.R.id.bot_home_widget_root, click);

        if (account < 0 || botId <= 0) {
            views.setTextViewText(org.telegram.messenger.R.id.bot_home_widget_status, "Open a bot profile and add its widget");
            manager.updateAppWidget(appWidgetId, views);
            return;
        }

        ApplicationLoader.postInitApplication();
        TLRPC.UserFull full = MessagesController.getInstance(account).getUserFull(botId);
        if (full == null || full.bot_profile_widget == null) {
            views.setTextViewText(org.telegram.messenger.R.id.bot_home_widget_status, "Widget data unavailable. Open the bot profile in Telegram.");
            manager.updateAppWidget(appWidgetId, views);
            return;
        }

        Bundle options = manager.getAppWidgetOptions(appWidgetId);
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.max(1, Math.round(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) * density));
        int height = Math.max(1, Math.round(options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110) * density));
        views.setTextViewText(org.telegram.messenger.R.id.bot_home_widget_status, "Loading");
        manager.updateAppWidget(appWidgetId, views);

        BotHomeWidgetSnapshotRenderer old = renderers.remove(appWidgetId);
        if (old != null) old.release();
        BotHomeWidgetSnapshotRenderer renderer = new BotHomeWidgetSnapshotRenderer(account, botId, appWidgetId, width, height, (bitmap, loaded, error) -> {
            BotHomeWidgetSnapshotRenderer current = renderers.remove(appWidgetId);
            if (bitmap != null && loaded) {
                RemoteViews result = new RemoteViews(context.getPackageName(), org.telegram.messenger.R.layout.bot_home_widget);
                result.setImageViewBitmap(org.telegram.messenger.R.id.bot_home_widget_image, bitmap);
                result.setViewVisibility(org.telegram.messenger.R.id.bot_home_widget_image, android.view.View.VISIBLE);
                result.setViewVisibility(org.telegram.messenger.R.id.bot_home_widget_status, android.view.View.GONE);
                result.setOnClickPendingIntent(org.telegram.messenger.R.id.bot_home_widget_root, click);
                manager.updateAppWidget(appWidgetId, result);
                bitmap.recycle();
            } else {
                RemoteViews result = new RemoteViews(context.getPackageName(), org.telegram.messenger.R.layout.bot_home_widget);
                result.setTextViewText(org.telegram.messenger.R.id.bot_home_widget_status, error == null ? "Widget could not be rendered" : error);
                result.setOnClickPendingIntent(org.telegram.messenger.R.id.bot_home_widget_root, click);
                manager.updateAppWidget(appWidgetId, result);
                if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            }
        });
        renderers.put(appWidgetId, renderer);
        renderer.start(full.bot_profile_widget);
    }
}
