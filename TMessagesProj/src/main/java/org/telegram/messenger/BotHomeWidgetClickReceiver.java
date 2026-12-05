package org.telegram.messenger;

import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.telegram.tgnet.TLRPC;
import org.telegram.ui.LaunchActivity;

public final class BotHomeWidgetClickReceiver extends BroadcastReceiver {
    static final String EXTRA_APP_WIDGET_ID = "app_widget_id";
    static final String EXTRA_ACCOUNT = "account";
    static final String EXTRA_BOT_ID = "bot_id";

    @Override
    public void onReceive(Context context, Intent intent) {
        int appWidgetId = intent.getIntExtra(EXTRA_APP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        int account = intent.getIntExtra(EXTRA_ACCOUNT, -1);
        long botId = intent.getLongExtra(EXTRA_BOT_ID, 0);
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID || account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT || botId <= 0) return;

        SharedPreferences prefs = context.getSharedPreferences(BotHomeWidgetPinReceiver.PREFS, Context.MODE_PRIVATE);
        if (prefs.getInt("account_" + appWidgetId, -1) != account || prefs.getLong("bot_" + appWidgetId, 0) != botId) return;

        ApplicationLoader.postInitApplication();
        if (!UserConfig.getInstance(account).isClientActivated()) return;
        TLRPC.User bot = MessagesController.getInstance(account).getUser(botId);
        if (bot == null || !bot.bot) return;

        Intent launch = new Intent(context, LaunchActivity.class)
                .putExtra("userId", botId)
                .putExtra("currentAccount", account)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(launch);
    }
}
