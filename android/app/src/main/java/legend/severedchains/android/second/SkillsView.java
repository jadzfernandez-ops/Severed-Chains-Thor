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

/**
 * Skills page on the second screen: one character at a time (name chips along the top, tap to switch), their Additions
 * (level, presses, uses to the next level, which one is chosen) and Dragoon spells (MP). Things not learned yet show only
 * the level that brings them. UI thread only.
 */
final class SkillsView extends View {
    private final Paint background = new Paint();
    private final Paint card = fill(Color.argb(220, 30, 34, 48));
    private final Paint cardEdge = stroke(Color.rgb(70, 78, 98), 2.0f);
    private final Paint chosenEdge = stroke(Color.rgb(226, 200, 140), 3.0f);
    private final Paint chip = fill(Color.rgb(30, 34, 48));
    private final Paint chipOn = fill(Color.rgb(226, 200, 140));
    private final Paint barBack = fill(Color.rgb(14, 16, 22));
    private final Paint uses = fill(Color.rgb(170, 140, 230));
    private final Paint sp = fill(Color.rgb(236, 170, 60));
    private final Paint name = text(Color.WHITE, 38.0f, true);
    private final Paint header = text(Color.rgb(140, 150, 170), 28.0f, true);
    private final Paint value = text(Color.rgb(230, 232, 240), 27.0f, true);
    private final Paint small = text(Color.rgb(190, 196, 210), 25.0f, false);
    private final Paint dim = text(Color.rgb(110, 118, 136), 25.0f, false);
    private final Paint gold = text(Color.rgb(255, 214, 102), 26.0f, true);
    private final Paint chipText = text(Color.rgb(200, 204, 216), 24.0f, true);
    private final Paint chipTextOn = text(Color.rgb(20, 20, 28), 24.0f, true);
    private final RectF rect = new RectF();

    private SkillsSnapshot snapshot = SkillsSnapshot.EMPTY;
    private String chosenName;
    private float chipsBottom;

    SkillsView(final Context context) {
        super(context);
    }

    void show(final SkillsSnapshot snapshot) {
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

    private int chosenIndex() {
        final var list = this.snapshot.characters;
        for(int i = 0; i < list.size(); i++) {
            if(list.get(i).name().equals(this.chosenName)) {
                return i;
            }
        }
        return 0;
    }

    // Chip layout: up to 5 per row
    private static final int PER_ROW = 5;
    private static final float PAD = 28.0f;
    private static final float CHIP_H = 62.0f;
    private static final float CHIP_GAP = 10.0f;

    private float chipW() {
        return (this.getWidth() - PAD * 2 - CHIP_GAP * (PER_ROW - 1)) / PER_ROW;
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        if(event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            return true;
        }
        if(event.getActionMasked() == MotionEvent.ACTION_UP && event.getY() < this.chipsBottom) {
            final float top = PAD + 44.0f;
            final int row = (int)((event.getY() - top) / (CHIP_H + CHIP_GAP));
            final int col = (int)((event.getX() - PAD) / (this.chipW() + CHIP_GAP));
            final int index = row * PER_ROW + col;
            if(row >= 0 && col >= 0 && col < PER_ROW && index < this.snapshot.characters.size()) {
                this.chosenName = this.snapshot.characters.get(index).name();
                this.invalidate();
            }
            return true;
        }
        return true;
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.background);
        final var list = this.snapshot.characters;
        canvas.drawText("ADDITIONS & DRAGOON", PAD, PAD + 26.0f, this.header);
        if(list.isEmpty()) {
            canvas.drawText("Shows once a game is loaded", PAD, PAD + 90.0f, this.small);
            return;
        }

        // Name chips
        final int chosen = this.chosenIndex();
        final float chipW = this.chipW();
        float y = PAD + 44.0f;
        for(int i = 0; i < list.size(); i++) {
            final float cx = PAD + (i % PER_ROW) * (chipW + CHIP_GAP);
            final float cy = y + (i / PER_ROW) * (CHIP_H + CHIP_GAP);
            this.rect.set(cx, cy, cx + chipW, cy + CHIP_H);
            canvas.drawRoundRect(this.rect, 14.0f, 14.0f, i == chosen ? this.chipOn : this.chip);
            final Paint p = i == chosen ? this.chipTextOn : this.chipText;
            String label = list.get(i).name();
            while(p.measureText(label) > chipW - 16.0f && label.length() > 3) {
                label = label.substring(0, label.length() - 1);
            }
            canvas.drawText(label, cx + (chipW - p.measureText(label)) / 2.0f, cy + CHIP_H / 2.0f + 9.0f, p);
            if(list.get(i).inParty()) {
                canvas.drawCircle(cx + 14.0f, cy + 14.0f, 5.0f, i == chosen ? this.chipTextOn : this.gold);
            }
        }
        y += ((list.size() + PER_ROW - 1) / PER_ROW) * (CHIP_H + CHIP_GAP);
        this.chipsBottom = y;

        final SkillsSnapshot.Character c = list.get(chosen);
        final float w = this.getWidth() - PAD * 2;
        y += 10.0f;

        // Character line
        canvas.drawText(c.name(), PAD, y + 38.0f, this.name);
        float tagX = PAD + this.name.measureText(c.name()) + 18.0f;
        final String level = "Lv " + c.level();
        canvas.drawText(level, tagX, y + 38.0f, this.value);
        tagX += this.value.measureText(level) + 18.0f;
        if(c.hasDragoon()) {
            canvas.drawText("Dragoon Lv " + c.dragoonLevel(), tagX, y + 38.0f, this.gold);
        }
        y += 60.0f;

        // Additions
        canvas.drawText("ADDITIONS", PAD, y + 24.0f, this.header);
        y += 36.0f;
        final float rowH = 74.0f;
        for(final SkillsSnapshot.AdditionRow a : c.additions()) {
            if(y + rowH > this.getHeight() - 10.0f) {
                break;
            }
            this.rect.set(PAD, y, PAD + w, y + rowH - 8.0f);
            canvas.drawRoundRect(this.rect, 14.0f, 14.0f, this.card);
            canvas.drawRoundRect(this.rect, 14.0f, 14.0f, a.selected() ? this.chosenEdge : this.cardEdge);
            final float ty = y + 30.0f;
            if(a.learned()) {
                canvas.drawText(a.name(), PAD + 18.0f, ty, this.value);
                final String right = "Lv " + a.level() + (a.level() >= a.maxLevel() ? " (max)" : "") + "  ·  " + a.presses() + " presses";
                canvas.drawText(right, PAD + w - 18.0f - this.small.measureText(right), ty, this.small);
                // Uses towards the next level
                final float bx = PAD + 18.0f;
                final float bw = w - 36.0f - 180.0f;
                final float by = y + 44.0f;
                this.rect.set(bx, by, bx + bw, by + 12.0f);
                canvas.drawRoundRect(this.rect, 6.0f, 6.0f, this.barBack);
                if(a.usesNext() > 0) {
                    final float f = Math.max(0.0f, Math.min(1.0f, (float)a.uses() / a.usesNext()));
                    if(f > 0.0f) {
                        this.rect.set(bx, by, bx + Math.max(12.0f, bw * f), by + 12.0f);
                        canvas.drawRoundRect(this.rect, 6.0f, 6.0f, this.uses);
                    }
                    final String u = "Uses " + a.uses() + " / " + a.usesNext();
                    canvas.drawText(u, PAD + w - 18.0f - this.small.measureText(u), by + 14.0f, this.small);
                } else {
                    this.rect.set(bx, by, bx + bw, by + 12.0f);
                    canvas.drawRoundRect(this.rect, 6.0f, 6.0f, this.gold);
                    final String u = "Mastered";
                    canvas.drawText(u, PAD + w - 18.0f - this.gold.measureText(u), by + 14.0f, this.gold);
                }
            } else {
                final String when = a.unlockLevel() > 0 ? "Learned at Lv " + a.unlockLevel() :
                    a.unlockLevel() == 0 ? "Learned after mastering the others" : "Not learned yet";
                canvas.drawText("Not learned yet", PAD + 18.0f, ty + 10.0f, this.dim);
                canvas.drawText(when, PAD + w - 18.0f - this.dim.measureText(when), ty + 10.0f, this.dim);
            }
            y += rowH;
        }

        // Dragoon
        if(!c.hasDragoon() || y + 120.0f > this.getHeight()) {
            return;
        }
        y += 10.0f;
        canvas.drawText("DRAGOON", PAD, y + 24.0f, this.header);
        if(c.dxpNext() > 0) {
            final String d = "D-EXP " + c.dxp() + " / " + c.dxpNext();
            canvas.drawText(d, PAD + w - this.small.measureText(d), y + 24.0f, this.small);
        }
        y += 40.0f;
        // SP bar
        this.rect.set(PAD, y, PAD + w - 200.0f, y + 14.0f);
        canvas.drawRoundRect(this.rect, 7.0f, 7.0f, this.barBack);
        if(c.maxSp() > 0) {
            final float f = Math.max(0.0f, Math.min(1.0f, (float)c.sp() / c.maxSp()));
            if(f > 0.0f) {
                this.rect.set(PAD, y, PAD + Math.max(14.0f, (w - 200.0f) * f), y + 14.0f);
                canvas.drawRoundRect(this.rect, 7.0f, 7.0f, this.sp);
            }
            final String s = "SP " + c.sp() + " / " + c.maxSp();
            canvas.drawText(s, PAD + w - this.small.measureText(s), y + 16.0f, this.small);
        }
        y += 34.0f;
        for(final SkillsSnapshot.SpellRow s : c.spells()) {
            if(y + 44.0f > this.getHeight() - 6.0f) {
                break;
            }
            if(s.learned()) {
                canvas.drawText(s.name(), PAD + 18.0f, y + 30.0f, this.value);
                final String mp = s.mp() + " MP";
                canvas.drawText(mp, PAD + w - 18.0f - this.small.measureText(mp), y + 30.0f, this.small);
            } else {
                canvas.drawText("Not learned yet", PAD + 18.0f, y + 30.0f, this.dim);
                final String when = s.unlockDragoonLevel() > 0 ? "at Dragoon Lv " + s.unlockDragoonLevel() : "";
                canvas.drawText(when, PAD + w - 18.0f - this.dim.measureText(when), y + 30.0f, this.dim);
            }
            y += 44.0f;
        }
    }
}
