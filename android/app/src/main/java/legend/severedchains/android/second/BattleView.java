package legend.severedchains.android.second;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Battle panel on the second screen: party vitals, status, Additions, and the enemies. UI thread only. */
final class BattleView extends View {
    private static final int TOP = Color.rgb(16, 18, 28);
    private static final int BOTTOM = Color.rgb(6, 7, 12);

    private final Paint background = new Paint();
    private final Paint card = fill(Color.argb(220, 30, 34, 48));
    private final Paint cardTurn = stroke(Color.rgb(240, 200, 90), 5.0f);
    private final Paint cardEdge = stroke(Color.rgb(70, 78, 98), 2.0f);
    private final Paint barBack = fill(Color.rgb(14, 16, 22));
    private final Paint hp = fill(Color.rgb(84, 196, 110));
    private final Paint hpLow = fill(Color.rgb(226, 82, 64));
    private final Paint mp = fill(Color.rgb(80, 140, 235));
    private final Paint sp = fill(Color.rgb(236, 170, 60));
    private final Paint name = text(Color.WHITE, 38.0f, true);
    private final Paint small = text(Color.rgb(190, 196, 210), 26.0f, false);
    private final Paint value = text(Color.rgb(230, 232, 240), 26.0f, true);
    private final Paint header = text(Color.rgb(140, 150, 170), 28.0f, true);
    private final Paint status = text(Color.rgb(255, 150, 120), 26.0f, true);
    private final Paint dragoon = text(Color.rgb(255, 214, 102), 26.0f, true);
    private final Paint press = fill(Color.rgb(236, 170, 60));
    private final Paint pressEdge = stroke(Color.rgb(90, 60, 20), 2.0f);
    private final RectF rect = new RectF();
    /** HD portrait frame and picture (Portraits; drawn only when the HD menus jar is on the device) */
    private final android.graphics.Paint portraitPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Path portraitClip = new android.graphics.Path();
    private final android.graphics.Rect portraitSource = new android.graphics.Rect();

    private final Paint timingPanel = fill(Color.argb(235, 12, 14, 22));
    private final Paint window = fill(Color.rgb(236, 170, 60));
    private final Paint windowHit = fill(Color.rgb(84, 196, 110));
    private final Paint windowMiss = fill(Color.rgb(226, 82, 64));
    private final Paint windowCounter = fill(Color.rgb(200, 110, 255));
    private final Paint track = fill(Color.rgb(40, 44, 58));
    private final Paint now = fill(Color.WHITE);
    private final Paint pressNow = text(Color.rgb(255, 230, 120), 44.0f, true);
    private final Paint elementDot = fill(Color.WHITE);

    private BattleSnapshot snapshot = BattleSnapshot.EMPTY;
    private BattleSnapshot.AdditionTiming timing;

    BattleView(final Context context) {
        super(context);
    }

    void show(final BattleSnapshot snapshot) {
        this.snapshot = snapshot;
        this.invalidate();
    }

    void showTiming(final BattleSnapshot.AdditionTiming timing) {
        this.timing = timing;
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
        this.background.setShader(new LinearGradient(0, 0, 0, h, TOP, BOTTOM, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.background);
        final BattleSnapshot s = this.snapshot;
        final float pad = 28.0f;
        final boolean wide = this.getWidth() > this.getHeight();

        // Party on the left (or top), enemies on the right (or bottom)
        final float partyW = wide ? this.getWidth() * 0.6f - pad * 1.5f : this.getWidth() - pad * 2;
        // The header row is as tall as the Turbo button in the top right corner
        canvas.drawText("PARTY", pad, 56.0f, this.header);
        final int n = Math.max(1, s.party.size());
        final float partyTop = 96.0f;
        final float partyBottom = wide ? this.getHeight() - pad : this.getHeight() * 0.62f;
        final float cardH = Math.min(300.0f, (partyBottom - partyTop - (n - 1) * 16.0f) / n);
        for(int i = 0; i < s.party.size(); i++) {
            final float top = partyTop + i * (cardH + 16.0f);
            this.drawPartyCard(canvas, s.party.get(i), pad, top, partyW, cardH);
        }

        final float ex = wide ? pad + partyW + pad : pad;
        final float ey = wide ? pad : partyBottom + pad;
        final float ew = wide ? this.getWidth() - ex - pad : this.getWidth() - pad * 2;
        canvas.drawText("ENEMIES", ex, ey + 26.0f, this.header);
        float y = ey + 44.0f;
        for(final BattleSnapshot.Fighter enemy : s.enemies) {
            final float h = enemyHeight(enemy);
            if(y + h > this.getHeight()) {
                break;
            }
            this.drawEnemy(canvas, enemy, ex, y, ew, h);
            y += h + 12.0f;
        }

        final BattleSnapshot.AdditionTiming t = this.timing;
        if(t != null && t.lower().length > 0) {
            this.drawTiming(canvas, t);
        }
    }

    private static float enemyHeight(final BattleSnapshot.Fighter f) {
        return 96.0f + (f.element() != null ? 34.0f : 0.0f) + (f.drops() != null ? 34.0f : 0.0f);
    }

    /**
     * The running Addition as a time line: one block per press covering the frames the game accepts, a white line for
     * now. Blocks turn green when hit, red when missed; counter-attack presses are purple.
     */
    private void drawTiming(final Canvas canvas, final BattleSnapshot.AdditionTiming t) {
        final float pad = 28.0f;
        final float panelH = 250.0f;
        final float top = this.getHeight() - panelH - pad;
        this.rect.set(pad, top, this.getWidth() - pad, top + panelH);
        canvas.drawRoundRect(this.rect, 18.0f, 18.0f, this.timingPanel);
        canvas.drawRoundRect(this.rect, 18.0f, 18.0f, this.cardEdge);
        canvas.drawText("ADDITION TIMING", pad + 22.0f, top + 42.0f, this.header);

        final int n = t.lower().length;
        final int last = t.upper()[n - 1];
        final int start = Math.max(0, t.lower()[0] - 24);
        final int end = last + 8;
        final float x0 = pad + 30.0f;
        final float x1 = this.getWidth() - pad - 30.0f;
        final float scale = (x1 - x0) / Math.max(1, end - start);
        final float trackTop = top + 110.0f;
        final float trackH = 70.0f;
        this.rect.set(x0, trackTop, x1, trackTop + trackH);
        canvas.drawRoundRect(this.rect, 10.0f, 10.0f, this.track);

        int next = -1;
        for(int i = 0; i < n; i++) {
            if(next < 0 && t.result()[i] == 0) {
                next = i;
            }
            final Paint colour = t.result()[i] > 0 ? this.windowHit : t.result()[i] < 0 ? this.windowMiss : t.counter()[i] ? this.windowCounter : this.window;
            final float wx0 = x0 + (t.lower()[i] - start) * scale;
            final float wx1 = x0 + (t.upper()[i] + 1 - start) * scale;
            this.rect.set(wx0, trackTop + 6.0f, Math.max(wx0 + 6.0f, wx1), trackTop + trackH - 6.0f);
            canvas.drawRoundRect(this.rect, 6.0f, 6.0f, colour);
            final String number = String.valueOf(i + 1);
            canvas.drawText(number, (wx0 + wx1) / 2.0f - this.small.measureText(number) / 2.0f, trackTop - 10.0f, this.small);
        }

        final float nowX = x0 + (Math.min(end, Math.max(start, t.frame())) - start) * scale;
        canvas.drawRect(nowX - 3.0f, trackTop - 6.0f, nowX + 3.0f, trackTop + trackH + 6.0f, this.now);

        // Say what to do: press now, or how long until the next window
        if(next >= 0) {
            final String what = t.counter()[next] ? "COUNTER" : "PRESS";
            final String text;
            if(t.frame() >= t.lower()[next] && t.frame() <= t.upper()[next]) {
                text = what + "!";
            } else if(t.frame() < t.lower()[next]) {
                text = "Next: " + (next + 1) + " of " + n;
            } else {
                text = "";
            }
            canvas.drawText(text, x0, top + panelH - 22.0f, this.pressNow);
        }
    }

    private void drawPartyCard(final Canvas canvas, final BattleSnapshot.Fighter f, final float x, final float y, final float w0, final float h) {
        this.rect.set(x, y, x + w0, y + h);
        canvas.drawRoundRect(this.rect, 18.0f, 18.0f, this.card);
        canvas.drawRoundRect(this.rect, 18.0f, 18.0f, f.turn() ? this.cardTurn : this.cardEdge);

        // HD portrait on the left; everything else moves right by its width
        final float shift = this.drawPortrait(canvas, f.charId(), x, y, h);
        final float w = w0 - shift;
        final float ix = x + shift + 22.0f;
        float line = y + 46.0f;
        canvas.drawText(f.name(), ix, line, this.name);
        float tagX = ix + this.name.measureText(f.name()) + 18.0f;
        if(f.dragoon()) {
            canvas.drawText("DRAGOON", tagX, line, this.dragoon);
            tagX += this.dragoon.measureText("DRAGOON") + 16.0f;
        }
        for(int i = 0; i < BattleSnapshot.STATUS_BITS.length; i++) {
            if((f.status() & BattleSnapshot.STATUS_BITS[i]) != 0) {
                canvas.drawText(BattleSnapshot.STATUS_NAMES[i], tagX, line, this.status);
                tagX += this.status.measureText(BattleSnapshot.STATUS_NAMES[i]) + 14.0f;
            }
        }

        final float barW = w - 44.0f;
        final float rowH = Math.min(52.0f, (h - 70.0f) / 4.0f);
        line += 18.0f;
        this.drawBar(canvas, "HP", f.hp(), f.maxHp(), f.hp() * 4 <= f.maxHp() ? this.hpLow : this.hp, ix, line, barW, rowH);
        line += rowH;
        this.drawBar(canvas, "MP", f.mp(), f.maxMp(), this.mp, ix, line, barW, rowH);
        line += rowH;
        this.drawBar(canvas, "SP", f.sp(), f.maxSp(), this.sp, ix, line, barW, rowH);
        line += rowH;

        if(f.addition() != null && line + 30.0f < y + h) {
            final String label = f.addition() + (f.additionLevel() > 0 ? "  Lv " + f.additionLevel() : "");
            canvas.drawText(label, ix, line + 30.0f, this.small);
            // Uses towards the next level, right-aligned
            float right = x + w0 - 20.0f;
            if(f.additionUses() >= 0) {
                final String uses = f.additionUsesNext() > 0
                    ? "Uses " + f.additionUses() + " / " + f.additionUsesNext()
                    : "Uses " + f.additionUses() + " \u00b7 Max";
                final float usesW = this.small.measureText(uses);
                canvas.drawText(uses, right - usesW, line + 30.0f, this.small);
                right -= usesW + 24.0f;
            }
            // One dot per button press of the Addition
            float dx = ix + this.small.measureText(label) + 26.0f;
            for(int i = 0; i < f.additionPresses() && dx < right - 10.0f; i++, dx += 30.0f) {
                canvas.drawCircle(dx, line + 21.0f, 10.0f, this.press);
                canvas.drawCircle(dx, line + 21.0f, 10.0f, this.pressEdge);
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
                         final float x, final float y, final float w, final float h) {
        if(max <= 0) {
            return;
        }
        final float labelW = 56.0f;
        final float valueW = 190.0f;
        final float barH = Math.max(10.0f, h * 0.38f);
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

    private void drawEnemy(final Canvas canvas, final BattleSnapshot.Fighter f, final float x, final float y, final float w, final float h) {
        this.rect.set(x, y, x + w, y + h);
        canvas.drawRoundRect(this.rect, 14.0f, 14.0f, this.card);
        canvas.drawRoundRect(this.rect, 14.0f, 14.0f, f.turn() ? this.cardTurn : this.cardEdge);
        canvas.drawText(f.name(), x + 18.0f, y + 38.0f, this.small);
        this.drawBar(canvas, "HP", f.hp(), f.maxHp(), f.hp() * 4 <= f.maxHp() ? this.hpLow : this.hp, x + 18.0f, y + 46.0f, w - 36.0f, 46.0f);
        float line = y + 96.0f + 24.0f;
        if(f.element() != null) {
            this.elementDot.setColor(f.elementColour());
            canvas.drawCircle(x + 30.0f, line - 9.0f, 10.0f, this.elementDot);
            final String text = f.element() + (f.weakness() != null ? "  \u00b7  weak to " + f.weakness() : "");
            canvas.drawText(text, x + 50.0f, line, this.small);
            line += 34.0f;
        }
        if(f.drops() != null) {
            String text = "Drops " + f.drops();
            // Long drop lists: shorten to the card
            while(text.length() > 8 && this.small.measureText(text) > w - 36.0f) {
                text = text.substring(0, text.length() - 2) + "\u2026";
            }
            canvas.drawText(text, x + 18.0f, line, this.small);
        }
    }
}
