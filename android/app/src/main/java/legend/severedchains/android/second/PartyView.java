package legend.severedchains.android.second;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Party page on the second screen: level, EXP, HP/MP/SP, Dragoon level and the chosen Addition. UI thread only. */
final class PartyView extends View {
    private final Paint background = new Paint();
    private final Paint card = fill(Color.argb(220, 30, 34, 48));
    private final Paint cardEdge = stroke(Color.rgb(70, 78, 98), 2.0f);
    private final Paint barBack = fill(Color.rgb(14, 16, 22));
    private final Paint hp = fill(Color.rgb(84, 196, 110));
    private final Paint hpLow = fill(Color.rgb(226, 82, 64));
    private final Paint mp = fill(Color.rgb(80, 140, 235));
    private final Paint sp = fill(Color.rgb(236, 170, 60));
    private final Paint xp = fill(Color.rgb(170, 140, 230));
    private final Paint name = text(Color.WHITE, 38.0f, true);
    private final Paint small = text(Color.rgb(190, 196, 210), 26.0f, false);
    private final Paint value = text(Color.rgb(230, 232, 240), 26.0f, true);
    private final Paint header = text(Color.rgb(140, 150, 170), 28.0f, true);
    private final Paint dragoon = text(Color.rgb(255, 214, 102), 26.0f, true);
    private final RectF rect = new RectF();
    /** HD portrait frame and picture (Portraits; drawn only when the HD menus jar is on the device) */
    private final android.graphics.Paint portraitPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Path portraitClip = new android.graphics.Path();
    private final android.graphics.Rect portraitSource = new android.graphics.Rect();

    private PartySnapshot snapshot = PartySnapshot.EMPTY;

    PartyView(final Context context) {
        super(context);
    }

    void show(final PartySnapshot snapshot) {
        this.snapshot = snapshot;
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
    protected void onDraw(final Canvas canvas) {
        canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.background);
        final PartySnapshot s = this.snapshot;
        final float pad = 28.0f;
        canvas.drawText("PARTY", pad, pad + 26.0f, this.header);
        final String purse = "Gold " + s.gold + "    Stardust " + s.stardust + " / 50";
        canvas.drawText(purse, this.getWidth() - pad - this.header.measureText(purse), pad + 26.0f, this.header);

        final int n = Math.max(1, s.members.size());
        final float top = pad + 48.0f;
        // Compact cards (bars two to a row): three fit with room to spare, and fewer members don't stretch them
        final float cardH = Math.min(CARD_HEIGHT, (this.getHeight() - top - pad - (n - 1) * 14.0f) / n);
        // One value column width for every bar, so the bars line up from card to card
        float valueW = this.value.measureText("999 / 999");
        for(final PartySnapshot.Member m : s.members) {
            valueW = Math.max(valueW, this.value.measureText(m.hp() + " / " + m.maxHp()));
            valueW = Math.max(valueW, this.value.measureText(m.mp() + " / " + m.maxMp()));
            valueW = Math.max(valueW, this.value.measureText(m.sp() + " / " + m.maxSp()));
            valueW = Math.max(valueW, this.value.measureText(m.xp() + " / " + m.xpNext()));
        }
        for(int i = 0; i < s.members.size(); i++) {
            this.drawMember(canvas, s.members.get(i), pad, top + i * (cardH + 14.0f), this.getWidth() - pad * 2, cardH, valueW + 18.0f);
        }
    }

    private static final float CARD_HEIGHT = 182.0f;

    private void drawMember(final Canvas canvas, final PartySnapshot.Member m, final float x, final float y, final float w0, final float h, final float valueW) {
        this.rect.set(x, y, x + w0, y + h);
        canvas.drawRoundRect(this.rect, 18.0f, 18.0f, this.card);
        canvas.drawRoundRect(this.rect, 18.0f, 18.0f, this.cardEdge);

        // HD portrait on the left; everything else moves right by its width
        final float shift = this.drawPortrait(canvas, m.charId(), x, y, h);
        final float w = w0 - shift;
        final float ix = x + shift + 22.0f;
        float line = y + 46.0f;
        canvas.drawText(m.name(), ix, line, this.name);
        float tagX = ix + this.name.measureText(m.name()) + 18.0f;
        final String level = "Lv " + m.level();
        canvas.drawText(level, tagX, line, this.value);
        tagX += this.value.measureText(level) + 18.0f;
        if(m.hasDragoon()) {
            canvas.drawText("Dragoon Lv " + m.dragoonLevel(), tagX, line, this.dragoon);
        }

        // Bars two to a row: HP | MP, then SP | EXP (EXP on the left without a Dragoon)
        final float rowH = Math.max(24.0f, Math.min(38.0f, (h - 106.0f) / 2.0f));
        final float gap = 30.0f;
        final float colW = (w - 44.0f - gap) / 2.0f;
        line += 8.0f;
        this.drawBar(canvas, "HP", m.hp(), m.maxHp(), m.hp() * 4 <= m.maxHp() ? this.hpLow : this.hp, ix, line, colW, rowH, valueW);
        this.drawBar(canvas, "MP", m.mp(), m.maxMp(), this.mp, ix + colW + gap, line, colW, rowH, valueW);
        line += rowH;
        if(m.hasDragoon()) {
            this.drawBar(canvas, "SP", m.sp(), m.maxSp(), this.sp, ix, line, colW, rowH, valueW);
            this.drawBar(canvas, "EXP", m.xp(), m.xpNext(), this.xp, ix + colW + gap, line, colW, rowH, valueW);
        } else {
            this.drawBar(canvas, "EXP", m.xp(), m.xpNext(), this.xp, ix, line, colW, rowH, valueW);
        }
        line += rowH;

        if(m.addition() != null && line + 24.0f < y + h) {
            final String label = m.addition() + (m.additionLevel() > 0 ? "  Lv " + m.additionLevel() : "") + "  ·  " + m.additionPresses() + " presses";
            canvas.drawText(label, ix, line + 30.0f, this.small);
            if(m.additionUses() >= 0) {
                final String uses = m.additionUsesNext() > 0 ? "Uses " + m.additionUses() + " / " + m.additionUsesNext() : "Uses " + m.additionUses() + " · Max";
                canvas.drawText(uses, x + w0 - 20.0f - this.small.measureText(uses), line + 30.0f, this.small);
            }
        }
    }

    /** Draws the HD portrait square at the card's left edge; returns how far the text has to move right (0 without a portrait) */
    private float drawPortrait(final Canvas canvas, final int charId, final float x, final float y, final float h) {
        final android.graphics.Bitmap portrait = Portraits.get(charId, this);
        if(portrait == null) {
            return 0.0f;
        }
        final float inset = 12.0f;
        final float side = h - inset * 2.0f;
        this.rect.set(x + inset, y + inset, x + inset + side, y + inset + side);
        this.portraitClip.reset();
        this.portraitClip.addRoundRect(this.rect, 14.0f, 14.0f, android.graphics.Path.Direction.CW);
        // Square crop from the top of the picture: the faces sit there
        final int crop = Math.min(portrait.getWidth(), portrait.getHeight());
        this.portraitSource.set((portrait.getWidth() - crop) / 2, 0, (portrait.getWidth() + crop) / 2, crop);
        canvas.save();
        canvas.clipPath(this.portraitClip);
        canvas.drawBitmap(portrait, this.portraitSource, this.rect, this.portraitPaint);
        canvas.restore();
        canvas.drawRoundRect(this.rect, 14.0f, 14.0f, this.cardEdge);
        return side + inset;
    }

    private void drawBar(final Canvas canvas, final String label, final int current, final int max, final Paint colour,
                         final float x, final float y, final float w, final float h, final float valueW) {
        if(max <= 0) {
            return;
        }
        final float labelW = 66.0f;
        final float barH = Math.max(10.0f, h * 0.36f);
        final float barY = y + (h - barH) / 2.0f;
        canvas.drawText(label, x, barY + barH / 2.0f + 9.0f, this.small);
        final float bx = x + labelW;
        final float bw = Math.max(20.0f, w - labelW - valueW);
        this.rect.set(bx, barY, bx + bw, barY + barH);
        canvas.drawRoundRect(this.rect, barH / 2.0f, barH / 2.0f, this.barBack);
        final float fraction = Math.max(0.0f, Math.min(1.0f, (float)current / max));
        if(fraction > 0.0f) {
            this.rect.set(bx, barY, bx + Math.max(barH, bw * fraction), barY + barH);
            canvas.drawRoundRect(this.rect, barH / 2.0f, barH / 2.0f, colour);
        }
        final String text = current + " / " + max;
        canvas.drawText(text, x + w - this.value.measureText(text), barY + barH / 2.0f + 9.0f, this.value);
    }
}
