package legend.severedchains.android.second;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/**
 * Collection page on the second screen: chests opened and Stardust found per area, grouped by disc, from the map
 * scripts and the save's flags. Drag to scroll. UI thread only.
 */
final class CollectionView extends View {
    private static final float ROW = 56.0f;
    private static final float DISC_ROW = 64.0f;

    private final Paint background = new Paint();
    private final Paint header = text(Color.rgb(140, 150, 170), 28.0f, true);
    private final Paint disc = text(Color.rgb(226, 200, 140), 30.0f, true);
    private final Paint area = text(Color.rgb(230, 232, 240), 28.0f, false);
    private final Paint areaDone = text(Color.rgb(120, 200, 140), 28.0f, false);
    private final Paint count = text(Color.rgb(230, 232, 240), 28.0f, true);
    private final Paint countDone = text(Color.rgb(120, 200, 140), 28.0f, true);
    private final Paint muted = text(Color.rgb(120, 126, 140), 26.0f, false);
    private final Paint rowBack = fill(Color.argb(140, 30, 34, 48));
    private final Paint rule = fill(Color.rgb(60, 66, 84));
    private final Paint chest = fill(Color.rgb(196, 132, 60));
    private final Paint chestBand = fill(Color.rgb(240, 200, 90));
    private final Paint star = fill(Color.rgb(255, 230, 120));
    private final RectF rect = new RectF();
    private final android.graphics.Path starPath = new android.graphics.Path();

    private List<AreaTreasure.Row> rows = List.of();
    private int scanned;
    private int total;
    private int stardust;
    private float scroll;
    private float lastY;

    CollectionView(final Context context) {
        super(context);
    }

    void show(final List<AreaTreasure.Row> rows, final int scanned, final int total, final int stardust) {
        this.rows = rows;
        this.scanned = scanned;
        this.total = total;
        this.stardust = stardust;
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
    protected void onSizeChanged(final int w, final int h, final int oldw, final int oldh) {
        this.background.setShader(new LinearGradient(0, 0, 0, h, Color.rgb(16, 18, 28), Color.rgb(6, 7, 12), Shader.TileMode.CLAMP));
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        switch(event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> this.lastY = event.getY();
            case MotionEvent.ACTION_MOVE -> {
                this.scroll = Math.max(0.0f, Math.min(this.maxScroll(), this.scroll - (event.getY() - this.lastY)));
                this.lastY = event.getY();
                this.invalidate();
            }
            default -> { }
        }
        return true;
    }

    private float contentHeight() {
        int discs = 0;
        int lastDisc = -1;
        for(final AreaTreasure.Row r : this.rows) {
            if(r.disc() != lastDisc) {
                discs++;
                lastDisc = r.disc();
            }
        }
        return 140.0f + discs * DISC_ROW + this.rows.size() * ROW;
    }

    private float maxScroll() {
        return Math.max(0.0f, this.contentHeight() - this.getHeight());
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.background);
        final float pad = 28.0f;
        this.scroll = Math.min(this.scroll, this.maxScroll());
        canvas.save();
        canvas.translate(0.0f, -this.scroll);

        canvas.drawText("COLLECTION", pad, pad + 26.0f, this.header);
        final String stars = "Stardust " + this.stardust + " / 50";
        canvas.drawText(stars, this.getWidth() - pad - this.header.measureText(stars), pad + 26.0f, this.header);
        final String note = this.scanned < this.total ? "Reading the maps… " + this.scanned + " / " + this.total + " areas" :
            "Chests and Stardust found on the maps (story gifts not counted)";
        canvas.drawText(note, pad, pad + 70.0f, this.muted);

        final float colStar = this.getWidth() - pad - 150.0f;
        final float colChest = colStar - 190.0f;
        float y = pad + 110.0f;
        int lastDisc = -1;
        boolean odd = false;
        for(final AreaTreasure.Row r : this.rows) {
            if(r.disc() != lastDisc) {
                lastDisc = r.disc();
                y += 16.0f;
                canvas.drawText("Disc " + r.disc(), pad, y + 30.0f, this.disc);
                this.drawChestIcon(canvas, colChest + 20.0f, y + 18.0f);
                this.drawStarIcon(canvas, colStar + 20.0f, y + 18.0f);
                canvas.drawRect(pad, y + DISC_ROW - 22.0f, this.getWidth() - pad, y + DISC_ROW - 20.0f, this.rule);
                y += DISC_ROW - 16.0f;
                odd = false;
            }
            if(y + ROW >= this.scroll && y <= this.scroll + this.getHeight()) {
                if(odd) {
                    this.rect.set(pad, y, this.getWidth() - pad, y + ROW);
                    canvas.drawRoundRect(this.rect, 8.0f, 8.0f, this.rowBack);
                }
                final boolean done = r.chestsOpened() >= r.chests() && r.stardustFound() >= r.stardust();
                canvas.drawText((done ? "✓ " : "") + r.name(), pad + 14.0f, y + 38.0f, done ? this.areaDone : this.area);
                if(r.chests() > 0) {
                    final String c = r.chestsOpened() + " / " + r.chests();
                    canvas.drawText(c, colChest, y + 38.0f, r.chestsOpened() >= r.chests() ? this.countDone : this.count);
                }
                if(r.stardust() > 0) {
                    final String st = r.stardustFound() + " / " + r.stardust();
                    canvas.drawText(st, colStar, y + 38.0f, r.stardustFound() >= r.stardust() ? this.countDone : this.count);
                }
            }
            odd = !odd;
            y += ROW;
        }
        canvas.restore();
    }

    private void drawChestIcon(final Canvas canvas, final float x, final float y) {
        this.rect.set(x - 16.0f, y - 11.0f, x + 16.0f, y + 11.0f);
        canvas.drawRoundRect(this.rect, 4.0f, 4.0f, this.chest);
        canvas.drawRect(x - 16.0f, y - 3.0f, x + 16.0f, y + 1.0f, this.chestBand);
    }

    private void drawStarIcon(final Canvas canvas, final float x, final float y) {
        this.starPath.reset();
        for(int i = 0; i < 10; i++) {
            final double a = Math.PI / 5.0 * i - Math.PI / 2.0;
            final float r = i % 2 == 0 ? 15.0f : 6.5f;
            final float px = x + (float)(Math.cos(a) * r);
            final float py = y + (float)(Math.sin(a) * r);
            if(i == 0) {
                this.starPath.moveTo(px, py);
            } else {
                this.starPath.lineTo(px, py);
            }
        }
        this.starPath.close();
        canvas.drawPath(this.starPath, this.star);
    }
}
