package legend.severedchains.android.second;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/**
 * Shop helper under the moved shop menu: for the highlighted piece of equipment, what it would change for each
 * character compared with what they wear now. Draws only below {@link #top}; above it the menu shows through. UI thread.
 */
final class ShopView extends View {
    private static final float PAD = 22.0f;

    private final Paint background = fill(Color.rgb(16, 18, 26));
    private final Paint rule = fill(Color.argb(120, 226, 200, 140));
    private final Paint title = text(Color.rgb(240, 222, 170), 30.0f, true);
    private final Paint muted = text(Color.rgb(130, 136, 150), 23.0f, false);
    private final Paint name = text(Color.rgb(236, 236, 240), 24.0f, true);
    private final Paint up = text(Color.rgb(130, 220, 150), 23.0f, true);
    private final Paint down = text(Color.rgb(250, 130, 120), 23.0f, true);
    private final Paint same = text(Color.rgb(170, 176, 190), 23.0f, false);
    private final Paint gold = text(Color.rgb(236, 210, 120), 24.0f, true);
    private final Paint poor = text(Color.rgb(250, 130, 120), 24.0f, true);

    private ShopSnapshot snapshot;
    private int top;

    ShopView(final Context context) {
        super(context);
    }

    /** {@code top}: first pixel row under the menu picture */
    void show(final ShopSnapshot snapshot, final int top) {
        this.snapshot = snapshot;
        this.top = top;
        this.invalidate();
    }

    private static Paint fill(final int colour) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colour);
        return p;
    }

    private static Paint text(final int colour, final float size, final boolean bold) {
        final Paint p = fill(colour);
        p.setTextSize(size);
        p.setFakeBoldText(bold);
        return p;
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        final ShopSnapshot s = this.snapshot;
        if(s == null) {
            return;
        }
        final float w = this.getWidth();
        final float h = this.getHeight();
        canvas.drawRect(0, this.top, w, h, this.background);
        canvas.drawRect(0, this.top, w, this.top + 2.0f, this.rule);

        // Header: name and slot, how many are in the bag, price against the gold carried
        float y = this.top + PAD + 26.0f;
        final String header = s.slot() != null ? s.item() + "  ·  " + s.slot() : s.item();
        canvas.drawText(fit(header, this.title, w * 0.6f), PAD, y, this.title);
        final String price = s.price() + " G";
        final String carried = "you have " + s.gold() + " G";
        final float right = w - PAD;
        canvas.drawText(carried, right - this.muted.measureText(carried), y, this.muted);
        final float priceX = right - this.muted.measureText(carried) - 18.0f - this.gold.measureText(price);
        canvas.drawText(price, priceX, y, s.gold() >= s.price() ? this.gold : this.poor);
        y += 32.0f;
        canvas.drawText(s.owned() > 0 ? "In your bag: " + s.owned() : "None in your bag", PAD, y, this.muted);

        if(!s.equipment()) {
            return;
        }

        // One line per character: name, what they wear in this slot, then what would change
        final int count = s.rows().size();
        final float rowsTop = y + 14.0f;
        final float row = count > 0 ? Math.min(52.0f, (h - rowsTop - 8.0f) / count) : 0.0f;
        final float nameW = 190.0f;
        final float wornW = 270.0f;
        for(int i = 0; i < count; i++) {
            final ShopSnapshot.Row r = s.rows().get(i);
            final float base = rowsTop + row * i + row * 0.72f;
            canvas.drawText(fit(r.name(), this.name, nameW - 12.0f), PAD, base, this.name);
            final String worn = r.current() != null ? r.current() : "(nothing)";
            canvas.drawText(fit(worn, this.muted, wornW - 16.0f), PAD + nameW, base, this.muted);
            float x = PAD + nameW + wornW;
            if(r.diff() == null) {
                canvas.drawText("can't equip", x, base, this.same);
                continue;
            }
            if(r.wearing()) {
                canvas.drawText("wearing this", x, base, this.same);
                continue;
            }
            boolean any = false;
            for(int k = 0; k < r.diff().length; k++) {
                final int d = r.diff()[k];
                if(d == 0) {
                    continue;
                }
                final String part = ShopSnapshot.STATS[k] + (d > 0 ? " +" : " ") + d;
                final Paint paint = d > 0 ? this.up : this.down;
                final float pw = paint.measureText(part);
                if(x + pw > right) {
                    canvas.drawText("…", x, base, this.same);
                    break;
                }
                canvas.drawText(part, x, base, paint);
                x += pw + 20.0f;
                any = true;
            }
            if(!any) {
                canvas.drawText("no stat change", x, base, this.same);
            }
        }
    }

    private static String fit(final String text, final Paint paint, final float width) {
        if(paint.measureText(text) <= width) {
            return text;
        }
        String t = text;
        while(t.length() > 1 && paint.measureText(t + "…") > width) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "…";
    }
}
