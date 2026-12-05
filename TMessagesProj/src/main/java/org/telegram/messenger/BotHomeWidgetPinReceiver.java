package org.telegram.messenger;

import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public final class BotHomeWidgetPinReceiver extends BroadcastReceiver {
    static final String PREFS = "bot_home_widgets";

    @Override
    public void onReceive(Context context, Intent intent) {
        int appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        int account = intent.getIntExtra("account", -1);
        long botId = intent.getLongExtra("bot_id", 0);
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || account < 0 || botId <= 0) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit()
                .putInt("account_" + appWidgetId, account)
                .putLong("bot_" + appWidgetId, botId)
                .apply();
        BotHomeWidgetProvider.updateWidget(context, AppWidgetManager.getInstance(context), appWidgetId);
    }
}
