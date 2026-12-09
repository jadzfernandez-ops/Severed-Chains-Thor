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
 * scripts and the save's flags. Drag to scroll; tap an area to list what is still missing there. UI thread only.
 */
final class CollectionView extends View {
    private static final float ROW = 56.0f;
    private static final float DISC_ROW = 64.0f;
    private static final float DETAIL_LINE = 40.0f;
    private static final float TAP_SLOP = 24.0f;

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
    private final Paint detail = text(Color.rgb(205, 210, 222), 26.0f, false);
    private final Paint detailDone = text(Color.rgb(120, 200, 140), 26.0f, false);
    private final Paint chevron = text(Color.rgb(170, 160, 130), 28.0f, true);
    private final Paint detailBack = fill(Color.argb(200, 12, 14, 22));
    private final RectF rect = new RectF();
    private final android.graphics.Path starPath = new android.graphics.Path();

    private List<AreaTreasure.Row> rows = List.of();
    private int scanned;
    private int total;
    private int stardust;
    private float scroll;
    private float lastY;
    private float downY;
    private boolean dragged;
    /** Rows opened by a tap, by disc and name */
    private final java.util.Set<String> open = new java.util.HashSet<>();
    /** Where each row was drawn last (content coordinates), for taps */
    private final java.util.List<float[]> rowTops = new java.util.ArrayList<>();
    private final java.util.List<String> rowKeys = new java.util.ArrayList<>();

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
            case MotionEvent.ACTION_DOWN -> {
                this.lastY = event.getY();
                this.downY = event.getY();
                this.dragged = false;
            }
            case MotionEvent.ACTION_MOVE -> {
                if(Math.abs(event.getY() - this.downY) > TAP_SLOP) {
                    this.dragged = true;
                }
                if(this.dragged) {
                    this.scroll = Math.max(0.0f, Math.min(this.maxScroll(), this.scroll - (event.getY() - this.lastY)));
                    this.invalidate();
                }
                this.lastY = event.getY();
            }
            case MotionEvent.ACTION_UP -> {
                if(!this.dragged) {
                    this.tap(event.getY() + this.scroll);
                }
            }
            default -> { }
        }
        return true;
    }

    private void tap(final float y) {
        for(int i = 0; i < this.rowTops.size(); i++) {
            final float[] r = this.rowTops.get(i);
            if(y >= r[0] && y < r[1]) {
                final String key = this.rowKeys.get(i);
                if(!this.open.remove(key)) {
                    this.open.add(key);
                }
                this.invalidate();
                return;
            }
        }
    }

    /** Lines under an opened row: one per closed chest, one for the Stardust left, or one saying all is found */
    private static int detailLines(final AreaTreasure.Row r) {
        final int lines = r.closedChests().size() + (r.stardustFound() < r.stardust() ? 1 : 0);
        return Math.max(1, lines);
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
        float details = 0.0f;
        for(final AreaTreasure.Row r : this.rows) {
            if(this.open.contains(r.key())) {
                details += detailLines(r) * DETAIL_LINE + 16.0f;
            }
        }
        return 140.0f + discs * DISC_ROW + this.rows.size() * ROW + details;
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
        this.rowTops.clear();
        this.rowKeys.clear();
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
            final boolean opened = this.open.contains(r.key());
            this.rowTops.add(new float[] {y, y + ROW});
            this.rowKeys.add(r.key());
            if(y + ROW >= this.scroll && y <= this.scroll + this.getHeight()) {
                if(odd) {
                    this.rect.set(pad, y, this.getWidth() - pad, y + ROW);
                    canvas.drawRoundRect(this.rect, 8.0f, 8.0f, this.rowBack);
                }
                final boolean done = r.chestsOpened() >= r.chests() && r.stardustFound() >= r.stardust();
                canvas.drawText(opened ? "▾" : "▸", pad + 12.0f, y + 37.0f, this.chevron);
                canvas.drawText((done ? "✓ " : "") + r.name(), pad + 44.0f, y + 38.0f, done ? this.areaDone : this.area);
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
            if(opened) {
                final float h = detailLines(r) * DETAIL_LINE + 16.0f;
                if(y + h >= this.scroll && y <= this.scroll + this.getHeight()) {
                    this.drawDetails(canvas, r, pad, y, h);
                }
                y += h;
            }
        }
        canvas.restore();
    }

    private void drawDetails(final Canvas canvas, final AreaTreasure.Row r, final float pad, final float y, final float h) {
        this.rect.set(pad + 30.0f, y + 2.0f, this.getWidth() - pad, y + h - 6.0f);
        canvas.drawRoundRect(this.rect, 8.0f, 8.0f, this.detailBack);
        float ly = y + 8.0f;
        final float x = pad + 60.0f;
        for(final String item : r.closedChests()) {
            this.drawChestIcon(canvas, x + 10.0f, ly + DETAIL_LINE / 2.0f);
            canvas.drawText(item, x + 40.0f, ly + 29.0f, this.detail);
            ly += DETAIL_LINE;
        }
        final int stardustLeft = r.stardust() - r.stardustFound();
        if(stardustLeft > 0) {
            this.drawStarIcon(canvas, x + 10.0f, ly + DETAIL_LINE / 2.0f);
            canvas.drawText(stardustLeft == 1 ? "1 Stardust" : stardustLeft + " Stardust", x + 40.0f, ly + 29.0f, this.detail);
            ly += DETAIL_LINE;
        }
        if(r.closedChests().isEmpty() && stardustLeft <= 0) {
            canvas.drawText("✓ Everything here is found", x, ly + 29.0f, this.detailDone);
        }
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
