package ru.npk.calc;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** График дневника EC/pH (этап 4.4) — без внешних зависимостей.
 *  EC — синяя линия (шкала авто), pH — зелёная (шкала 0..14 справа). */
public class JournalChartView extends View {

    private double[] ec = new double[0];
    private double[] ph = new double[0];

    public JournalChartView(Context ctx) { super(ctx); }

    public void setData(double[] ec, double[] ph) {
        this.ec = ec == null ? new double[0] : ec;
        this.ph = ph == null ? new double[0] : ph;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        Paint bg = new Paint();
        bg.setColor(Color.rgb(20, 24, 20));
        c.drawRect(0, 0, w, h, bg);

        Paint grid = new Paint();
        grid.setColor(Color.rgb(60, 70, 60));
        grid.setStrokeWidth(1f);

        Paint ecP = new Paint();
        ecP.setColor(Color.rgb(90, 160, 255));
        ecP.setStrokeWidth(4f);
        ecP.setStyle(Paint.Style.STROKE);
        ecP.setStrokeCap(Paint.Cap.ROUND);

        Paint phP = new Paint();
        phP.setColor(Color.rgb(90, 220, 120));
        phP.setStrokeWidth(4f);
        phP.setStyle(Paint.Style.STROKE);
        phP.setStrokeCap(Paint.Cap.ROUND);

        Paint txt = new Paint();
        txt.setColor(Color.rgb(200, 205, 200));
        txt.setTextSize(26f);

        double ecMax = 0.1;
        for (double v : ec) if (v > ecMax) ecMax = v;
        ecMax *= 1.15;

        // сетка + подписи EC слева, pH справа
        for (int i = 0; i <= 4; i++) {
            float y = 10 + (h - 46) * i / 4f;
            c.drawLine(0, y, w, y, grid);
            double ecV = ecMax * (4 - i) / 4.0;
            double phV = 14.0 * (4 - i) / 4.0;
            c.drawText(String.format(java.util.Locale.US, "%.1f", ecV), 8, y - 6, txt);
            c.drawText(String.format(java.util.Locale.US, "%.0f", phV), w - 42, y - 6, txt);
        }

        int n = Math.max(ec.length, ph.length);
        if (n == 0) {
            txt.setTextSize(30f);
            c.drawText("Нет замеров", w / 2f - 80, h / 2f, txt);
            return;
        }
        float x0 = 50, x1 = w - 50;
        // EC
        if (ec.length > 0) {
            android.graphics.Path p = new android.graphics.Path();
            for (int i = 0; i < ec.length; i++) {
                float x = ec.length == 1 ? (x0 + x1) / 2 : x0 + (x1 - x0) * i / (ec.length - 1);
                float y = 10 + (h - 46) * (float) (1 - ec[i] / ecMax);
                if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            c.drawPath(p, ecP);
        }
        // pH
        if (ph.length > 0) {
            android.graphics.Path p = new android.graphics.Path();
            for (int i = 0; i < ph.length; i++) {
                float x = ph.length == 1 ? (x0 + x1) / 2 : x0 + (x1 - x0) * i / (ph.length - 1);
                float y = 10 + (h - 46) * (float) (1 - ph[i] / 14.0);
                if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            c.drawPath(p, phP);
        }
        c.drawText("EC", 8, h - 8, ecP);
        c.drawText("pH", w - 50, h - 8, phP);
    }
}
