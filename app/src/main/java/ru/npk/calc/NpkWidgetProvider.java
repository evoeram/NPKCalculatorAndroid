package ru.npk.calc;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Этап 5.3: виджет с последним расчётом (культура/фаза, EC, PPM, всего). */
public class NpkWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        Db db = Db.get(ctx);
        String culture = db.getSetting("w_culture");
        String line1 = db.getSetting("w_line1");
        String line2 = db.getSetting("w_line2");
        for (int id : ids) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_npk);
            rv.setTextViewText(R.id.widgetTitle, culture == null || culture.isEmpty()
                    ? "NPK Calculator" : culture);
            rv.setTextViewText(R.id.widgetLine1, line1 == null ? "Откройте приложение" : line1);
            rv.setTextViewText(R.id.widgetLine2, line2 == null ? "" : line2);
            Intent i = new Intent(ctx, MainActivity.class);
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            rv.setOnClickPendingIntent(R.id.widgetRoot, pi);
            mgr.updateAppWidget(id, rv);
        }
    }

    /** Обновить все экземпляры виджета (вызывается из recalc()). */
    public static void refresh(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, NpkWidgetProvider.class));
        if (ids.length > 0) new NpkWidgetProvider().onUpdate(ctx, mgr, ids);
    }
}
