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

import legend.game.combat.DropRate;

/**
 * Bestiary page on the second screen: one card per enemy met, in the order they were first met, newest at the bottom.
 * Drag to scroll. UI thread only.
 */
final class BestiaryView extends View {
    private static final float CARD = 214.0f;
    private static final float GAP = 14.0f;
    private static final float TOP = 120.0f;

    private final Paint background = new Paint();
    private final Paint header = text(Color.rgb(140, 150, 170), 28.0f, true);
    private final Paint muted = text(Color.rgb(120, 126, 140), 26.0f, false);
    private final Paint name = text(Color.rgb(240, 222, 170), 32.0f, true);
    private final Paint line = text(Color.rgb(225, 228, 235), 26.0f, false);
    private final Paint value = text(Color.rgb(236, 236, 240), 26.0f, true);
    private final Paint statLabel = text(Color.rgb(140, 150, 170), 22.0f, true);
    private final Paint weak = text(Color.rgb(255, 170, 120), 26.0f, true);
    private final Paint drops = text(Color.rgb(150, 220, 170), 26.0f, false);
    private final Paint card = fill(Color.argb(170, 30, 34, 48));
    private final Paint cardEdge = stroke(Color.argb(120, 226, 200, 140), 1.5f);
    private final Paint dot = fill(Color.WHITE);
    private final Paint dotEdge = stroke(Color.argb(160, 0, 0, 0), 2.0f);
    private final RectF rect = new RectF();

    private List<Bestiary.Entry> entries = List.of();
    private DropRate rate = DropRate.ORIGINAL;
    private float scroll;
    private float lastY;
    private boolean followNewest = true;
    private int shownCount;

    BestiaryView(final Context context) {
        super(context);
    }

    void show(final List<Bestiary.Entry> entries, final DropRate rate) {
        if(entries == this.entries && rate == this.rate) {
            return;
        }
        // Jump to a newly met enemy unless the player scrolled up to read older ones
        final boolean grew = entries.size() > this.shownCount;
        this.entries = entries;
        this.rate = rate != null ? rate : DropRate.ORIGINAL;
        this.shownCount = entries.size();
        if(grew && this.followNewest) {
            this.scroll = this.maxScroll();
        }
        this.invalidate();
    }

    private static Paint fill(final int colour) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colour);
        return p;
    }

    private static Paint stroke(final int colour, final float width) {
        final Paint p = fill(colour);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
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
                this.followNewest = this.scroll >= this.maxScroll() - 4.0f;
                this.invalidate();
            }
            default -> { }
        }
        return true;
    }

    private float maxScroll() {
        return Math.max(0.0f, TOP + this.entries.size() * (CARD + GAP) + 20.0f - this.getHeight());
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.background);
        final float pad = 28.0f;
        this.scroll = Math.min(this.scroll, this.maxScroll());
        canvas.save();
        canvas.translate(0.0f, -this.scroll);

        canvas.drawText("BESTIARY", pad, pad + 26.0f, this.header);
        final String count = this.entries.size() == 1 ? "1 enemy" : this.entries.size() + " enemies";
        canvas.drawText(count, this.getWidth() - pad - this.header.measureText(count), pad + 26.0f, this.header);
        final String note = this.entries.isEmpty() ? "Enemies appear here once you have fought them" :
            this.rate == DropRate.ORIGINAL ? "In the order you met them; drop chances as in the original" :
            "Drop chances with your Enemy Drop Rate setting";
        canvas.drawText(note, pad, pad + 70.0f, this.muted);

        float y = TOP;
        for(final Bestiary.Entry e : this.entries) {
            if(y + CARD >= this.scroll && y <= this.scroll + this.getHeight()) {
                this.drawCard(canvas, e, pad, y, this.getWidth() - pad * 2);
            }
            y += CARD + GAP;
        }
        canvas.restore();
    }

    private void drawCard(final Canvas canvas, final Bestiary.Entry e, final float x, final float y, final float w) {
        this.rect.set(x, y, x + w, y + CARD);
        canvas.drawRoundRect(this.rect, 14.0f, 14.0f, this.card);
        canvas.drawRoundRect(this.rect, 14.0f, 14.0f, this.cardEdge);
        final float ix = x + 22.0f;
        final float right = x + w - 22.0f;

        // Name and how often met
        canvas.drawText(fit(e.name(), this.name, w * 0.7f), ix, y + 44.0f, this.name);
        final String met = e.met() == 1 ? "met once" : "met " + e.met() + "×";
        canvas.drawText(met, right - this.muted.measureText(met), y + 42.0f, this.muted);

        // Element and weakness
        float lx = ix;
        final float ly = y + 84.0f;
        if(e.element() != null) {
            this.dot.setColor(e.elementColour() != 0 ? e.elementColour() : Color.WHITE);
            canvas.drawCircle(lx + 10.0f, ly - 9.0f, 10.0f, this.dot);
            canvas.drawCircle(lx + 10.0f, ly - 9.0f, 10.0f, this.dotEdge);
            lx += 30.0f;
            canvas.drawText(e.element(), lx, ly, this.line);
            lx += this.line.measureText(e.element());
            if(e.weakness() != null) {
                final String text = "  ·  weak to " + e.weakness();
                canvas.drawText(text, lx, ly, this.weak);
            }
        } else {
            canvas.drawText("No element", lx, ly, this.line);
        }

        // Stats in columns
        final String[] labels = {"HP", "AT", "DF", "MAT", "MDF", "SPD"};
        final int[] values = {e.hp(), e.attack(), e.defence(), e.magicAttack(), e.magicDefence(), e.speed()};
        final float colW = (w - 44.0f) / labels.length;
        for(int i = 0; i < labels.length; i++) {
            final float cx = ix + i * colW;
            canvas.drawText(labels[i], cx, y + 118.0f, this.statLabel);
            canvas.drawText(Integer.toString(values[i]), cx, y + 148.0f, this.value);
        }

        // Rewards and drops
        final StringBuilder b = new StringBuilder();
        b.append("EXP ").append(e.xp()).append("  ·  Gold ").append(e.gold()).append("  ·  ");
        if(e.drops().isEmpty()) {
            b.append("Drops nothing");
        } else {
            b.append("Drops ");
            for(int i = 0; i < e.drops().size(); i++) {
                final Bestiary.Drop d = e.drops().get(i);
                if(i > 0) {
                    b.append(", ");
                }
                b.append(d.item()).append(' ').append(this.rate.apply(d.chance())).append('%');
            }
        }
        canvas.drawText(fit(b.toString(), this.drops, w - 44.0f), ix, y + 192.0f, this.drops);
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
