package legend.severedchains.android.second;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.IntConsumer;

/** Touch tabs along the top of the second screen. UI thread only. */
final class TabBar extends View {
    static final int AUTO = 0;
    static final int MAP = 1;
    static final int PARTY = 2;
    static final int COLLECTION = 3;
    static final int BESTIARY = 4;
    static final int SKILLS = 5;
    /** Saved choices are indices, so new tabs only go at the end */
    private static final String[] LABELS = {"Auto", "Map", "Party", "Collection", "Bestiary", "Skills"};

    private final Paint back = fill(Color.rgb(10, 11, 18));
    private final Paint tab = fill(Color.rgb(30, 34, 48));
    private final Paint tabOn = fill(Color.rgb(226, 200, 140));
    private final Paint label = text(Color.rgb(200, 204, 216));
    private final Paint labelOn = text(Color.rgb(20, 20, 28));
    private final Paint hint = text(Color.rgb(140, 150, 170));
    private final RectF rect = new RectF();
    private final IntConsumer onPick;

    private int selected;
    /** What Auto shows right now (MAP or PARTY), for the hint under the Auto tab */
    private int autoShows = MAP;

    TabBar(final Context context, final int selected, final IntConsumer onPick) {
        super(context);
        this.selected = selected;
        this.onPick = onPick;
        this.hint.setTextSize(20.0f);
    }

    void setAutoShows(final int page) {
        if(page != this.autoShows) {
            this.autoShows = page;
            this.invalidate();
        }
    }

    private static Paint fill(final int colour) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colour);
        return p;
    }

    private static Paint text(final int colour) {
        final Paint p = fill(colour);
        p.setTextSize(26.0f);
        p.setFakeBoldText(true);
        return p;
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        if(event.getActionMasked() == MotionEvent.ACTION_UP) {
            final int picked = Math.max(0, Math.min(LABELS.length - 1, (int)(event.getX() / (this.getWidth() / (float)LABELS.length))));
            if(picked != this.selected) {
                this.selected = picked;
                this.invalidate();
                this.onPick.accept(picked);
            }
        }
        return true;
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.back);
        final float w = this.getWidth() / (float)LABELS.length;
        for(int i = 0; i < LABELS.length; i++) {
            final boolean on = i == this.selected;
            this.rect.set(i * w + 8.0f, 8.0f, (i + 1) * w - 8.0f, this.getHeight() - 8.0f);
            canvas.drawRoundRect(this.rect, 14.0f, 14.0f, on ? this.tabOn : this.tab);
            final Paint p = on ? this.labelOn : this.label;
            final String text = LABELS[i];
            final boolean withHint = i == AUTO && on;
            final float baseline = withHint ? this.getHeight() / 2.0f + 2.0f : this.getHeight() / 2.0f + 10.0f;
            // Six tabs share the row with the Turbo button: shrink a label that would not fit
            final float size = p.getTextSize();
            if(p.measureText(text) > w - 20.0f) {
                p.setTextSize(size * (w - 20.0f) / p.measureText(text));
            }
            canvas.drawText(text, i * w + (w - p.measureText(text)) / 2.0f, baseline, p);
            p.setTextSize(size);
            if(withHint) {
                final String h = this.autoShows == PARTY ? "party in scenes" : "map";
                this.hint.setColor(Color.rgb(60, 56, 40));
                canvas.drawText(h, i * w + (w - this.hint.measureText(h)) / 2.0f, baseline + 24.0f, this.hint);
            }
        }
    }
}
