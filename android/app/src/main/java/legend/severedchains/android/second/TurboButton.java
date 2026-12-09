package legend.severedchains.android.second;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.Consumer;

/**
 * Turbo switch in the top right corner of the second screen: tap to run the game at triple speed, tap again for normal
 * speed. Also lights up (with "scene") while Cutscene Turbo speeds up a cutscene. UI thread only.
 */
final class TurboButton extends View {
    private final Paint back = fill(Color.rgb(10, 11, 18));
    private final Paint pill = fill(Color.rgb(30, 34, 48));
    private final Paint pillOn = fill(Color.rgb(240, 150, 60));
    private final Paint pillScene = fill(Color.rgb(120, 86, 50));
    private final Paint label = text(Color.rgb(200, 204, 216), 28.0f);
    private final Paint labelOn = text(Color.rgb(20, 20, 28), 28.0f);
    private final Paint hint = text(Color.rgb(230, 210, 180), 20.0f);
    private final RectF rect = new RectF();
    private final Path arrows = new Path();
    private final Consumer<Boolean> onToggle;

    private boolean on;
    private boolean sceneTurbo;
    private boolean backed = true;

    TurboButton(final Context context, final Consumer<Boolean> onToggle) {
        super(context);
        this.onToggle = onToggle;
    }

    /** Whether Cutscene Turbo is speeding up the game right now (the button itself is off) */
    void setSceneTurbo(final boolean scene) {
        if(scene != this.sceneTurbo) {
            this.sceneTurbo = scene;
            this.invalidate();
        }
    }

    /** Draw the tab bar's dark strip behind the button (off over the battle panel, which has its own background) */
    void setBacked(final boolean backed) {
        if(backed != this.backed) {
            this.backed = backed;
            this.invalidate();
        }
    }

    private static Paint fill(final int colour) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colour);
        return p;
    }

    private static Paint text(final int colour, final float size) {
        final Paint p = fill(colour);
        p.setTextSize(size);
        p.setFakeBoldText(true);
        return p;
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        if(event.getActionMasked() == MotionEvent.ACTION_UP) {
            this.on = !this.on;
            this.invalidate();
            this.onToggle.accept(this.on);
        }
        return true;
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        if(this.backed) {
            canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.back);
        }
        this.rect.set(8.0f, 8.0f, this.getWidth() - 8.0f, this.getHeight() - 8.0f);
        canvas.drawRoundRect(this.rect, 14.0f, 14.0f, this.on ? this.pillOn : this.sceneTurbo ? this.pillScene : this.pill);

        final Paint p = this.on ? this.labelOn : this.label;
        final String text = "Turbo";
        final float arrowsW = 34.0f;
        final float total = arrowsW + 10.0f + p.measureText(text);
        final float x0 = (this.getWidth() - total) / 2.0f;
        final float cy = this.sceneTurbo && !this.on ? this.getHeight() / 2.0f - 8.0f : this.getHeight() / 2.0f;

        // Fast-forward sign: two small triangles
        p.setStyle(Paint.Style.FILL);
        this.arrows.reset();
        for(int k = 0; k < 2; k++) {
            final float ax = x0 + k * 17.0f;
            this.arrows.moveTo(ax, cy - 11.0f);
            this.arrows.lineTo(ax + 17.0f, cy);
            this.arrows.lineTo(ax, cy + 11.0f);
            this.arrows.close();
        }
        canvas.drawPath(this.arrows, p);
        canvas.drawText(text, x0 + arrowsW + 10.0f, cy + 10.0f, p);

        if(this.sceneTurbo && !this.on) {
            final String h = "scene";
            canvas.drawText(h, (this.getWidth() - this.hint.measureText(h)) / 2.0f, cy + 34.0f, this.hint);
        }
    }
}
