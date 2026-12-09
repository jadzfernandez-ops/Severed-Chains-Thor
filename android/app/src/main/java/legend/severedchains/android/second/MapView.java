package legend.severedchains.android.second;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Draws the latest {@link MapSnapshot} on the second screen. UI thread only. */
final class MapView extends View {
    private static final int BACKGROUND = Color.rgb(12, 14, 20);
    private static final int MAX_LEGEND_LINES = 8;
    private static final float LEGEND_TOP = 48.0f;
    private static final float LEGEND_LINE = 42.0f;

    private final Paint floor = fill(Color.rgb(58, 74, 92));
    private final Paint blocked = fill(Color.rgb(34, 38, 48));
    private final Paint exit = fill(Color.rgb(64, 150, 96));
    private final Paint shop = fill(Color.rgb(160, 120, 60));
    private final Paint edge = stroke(Color.rgb(96, 116, 138), 1.5f);
    private final Paint path = stroke(Color.rgb(200, 170, 90), 5.0f);
    private final Paint place = fill(Color.rgb(240, 220, 150));
    private final Paint label = text(Color.rgb(230, 225, 210), 30.0f);
    private final Paint labelShadow = text(Color.BLACK, 30.0f);
    private final Paint chest = fill(Color.rgb(232, 178, 48));
    private final Paint chestEdge = stroke(Color.rgb(90, 50, 10), 3.0f);
    private final Paint star = fill(Color.rgb(120, 220, 255));
    private final Paint starEdge = stroke(Color.rgb(20, 60, 90), 2.5f);
    private final Paint player = fill(Color.rgb(235, 64, 52));
    private final Paint playerEdge = stroke(Color.WHITE, 4.0f);
    private final Paint legend = text(Color.rgb(225, 228, 235), 30.0f);
    private final Paint legendTitle = text(Color.rgb(150, 160, 175), 26.0f);
    private final Paint legendPanel = fill(Color.argb(235, 22, 26, 36));
    private final Paint badge = fill(Color.rgb(20, 22, 30));
    private final Paint badgeText = text(Color.WHITE, 22.0f);
    private final Path scratch = new Path();

    private MapSnapshot snapshot = MapSnapshot.EMPTY;

    MapView(final Context context) {
        super(context);
        this.setBackgroundColor(BACKGROUND);
    }

    void show(final MapSnapshot snapshot) {
        this.snapshot = snapshot;
        this.invalidate();
    }

    private static Paint fill(final int colour) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(colour);
        return p;
    }

    private static Paint stroke(final int colour, final float width) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(colour);
        return p;
    }

    private static Paint text(final int colour, final float size) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colour);
        p.setTextSize(size);
        p.setFakeBoldText(true);
        return p;
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        final MapSnapshot s = this.snapshot;
        if(s.kind == MapSnapshot.Kind.NONE) {
            return;
        }

        final int legendLines = s.kind == MapSnapshot.Kind.FIELD ? Math.min(s.markerTypes.length, MAX_LEGEND_LINES) : 0;
        final boolean legendMore = s.kind == MapSnapshot.Kind.FIELD && s.markerTypes.length > MAX_LEGEND_LINES;
        final float legendSpace = legendLines > 0 ? LEGEND_TOP + (legendLines + (legendMore ? 1 : 0)) * LEGEND_LINE + 24.0f : 0.0f;
        final float pad = 48.0f;
        final float w = this.getWidth() - pad * 2;
        final float h = this.getHeight() - pad * 2 - legendSpace;
        final float spanX = Math.max(1.0f, s.maxX - s.minX);
        final float spanY = Math.max(1.0f, s.maxY - s.minY);
        final float scale = Math.min(w / spanX, h / spanY);
        final float ox = pad + (w - spanX * scale) / 2.0f - s.minX * scale;
        final float oy = pad + (h - spanY * scale) / 2.0f - s.minY * scale;

        if(s.kind == MapSnapshot.Kind.FIELD) {
            for(int i = 0; i < s.polygons.length; i++) {
                final float[] poly = s.polygons[i];
                if(poly.length < 6) {
                    continue;
                }
                this.scratch.reset();
                this.scratch.moveTo(ox + poly[0] * scale, oy + poly[1] * scale);
                for(int v = 2; v < poly.length; v += 2) {
                    this.scratch.lineTo(ox + poly[v] * scale, oy + poly[v + 1] * scale);
                }
                this.scratch.close();
                final Paint paint = switch(s.polygonTypes[i]) {
                    case MapSnapshot.POLY_BLOCKED -> this.blocked;
                    case MapSnapshot.POLY_EXIT -> this.exit;
                    case MapSnapshot.POLY_SHOP -> this.shop;
                    default -> this.floor;
                };
                canvas.drawPath(this.scratch, paint);
                if(paint != this.blocked) {
                    canvas.drawPath(this.scratch, this.edge);
                }
            }
        } else {
            for(final float[] line : s.lines) {
                this.scratch.reset();
                for(int d = 0; d < line.length; d += 2) {
                    final float x = ox + line[d] * scale;
                    final float y = oy + line[d + 1] * scale;
                    if(d == 0) {
                        this.scratch.moveTo(x, y);
                    } else {
                        this.scratch.lineTo(x, y);
                    }
                }
                canvas.drawPath(this.scratch, this.path);
            }
            for(int i = 0; i < s.points.length / 2; i++) {
                final float x = ox + s.points[i * 2] * scale;
                final float y = oy + s.points[i * 2 + 1] * scale;
                canvas.drawCircle(x, y, 10.0f, this.place);
                final String name = s.pointNames[i];
                if(name != null && !name.isEmpty()) {
                    final float tx = Math.min(Math.max(8.0f, x + 14.0f), this.getWidth() - this.label.measureText(name) - 8.0f);
                    canvas.drawText(name, tx + 2.0f, y + 12.0f, this.labelShadow);
                    canvas.drawText(name, tx, y + 10.0f, this.label);
                }
            }
        }

        for(int i = 0; i < s.markerTypes.length; i++) {
            if(Float.isNaN(s.markers[i * 2])) {
                continue; // no position on the map (listed in the legend)
            }
            final float x = ox + s.markers[i * 2] * scale;
            final float y = oy + s.markers[i * 2 + 1] * scale;
            if(s.markerTypes[i] == MapSnapshot.MARKER_CHEST) {
                this.drawChest(canvas, x, y);
            } else {
                this.drawStar(canvas, x, y, 18.0f);
            }
            if(legendLines > 0) {
                this.drawBadge(canvas, x + 18.0f, y - 18.0f, i + 1);
            }
        }

        if(s.playerVisible) {
            this.drawPlayer(canvas, ox + s.playerX * scale, oy + s.playerY * scale, s.kind == MapSnapshot.Kind.FIELD ? s.playerAngle : Float.NaN);
        }

        if(legendSpace > 0.0f) {
            // Still to collect on this map; collected ones drop out of the list
            final float top = this.getHeight() - legendSpace;
            canvas.drawRect(0.0f, top, this.getWidth(), this.getHeight(), this.legendPanel);
            canvas.drawText("Still to collect here", pad, top + 36.0f, this.legendTitle);
            for(int i = 0; i < legendLines; i++) {
                final float y = top + LEGEND_TOP + i * LEGEND_LINE + 21.0f;
                this.drawBadge(canvas, pad + 14.0f, y, i + 1);
                if(s.markerTypes[i] == MapSnapshot.MARKER_CHEST) {
                    this.drawChest(canvas, pad + 62.0f, y);
                } else {
                    this.drawStar(canvas, pad + 62.0f, y, 16.0f);
                }
                final String label = s.markerLabels[i] != null ? s.markerLabels[i] : "";
                final String kind = s.markerTypes[i] == MapSnapshot.MARKER_CHEST ? "Chest: " : "";
                canvas.drawText(kind + label, pad + 96.0f, y + 11.0f, this.legend);
            }
            if(legendMore) {
                canvas.drawText("+ " + (s.markerTypes.length - MAX_LEGEND_LINES) + " more", pad + 96.0f,
                    top + LEGEND_TOP + legendLines * LEGEND_LINE + 32.0f, this.legendTitle);
            }
        }
    }

    private void drawBadge(final Canvas canvas, final float x, final float y, final int number) {
        canvas.drawCircle(x, y, 15.0f, this.badge);
        canvas.drawCircle(x, y, 15.0f, this.edge);
        final String text = Integer.toString(number);
        canvas.drawText(text, x - this.badgeText.measureText(text) / 2.0f, y + 8.0f, this.badgeText);
    }

    private void drawChest(final Canvas canvas, final float x, final float y) {
        canvas.drawRoundRect(x - 16.0f, y - 12.0f, x + 16.0f, y + 12.0f, 5.0f, 5.0f, this.chest);
        canvas.drawRoundRect(x - 16.0f, y - 12.0f, x + 16.0f, y + 12.0f, 5.0f, 5.0f, this.chestEdge);
        canvas.drawLine(x - 16.0f, y - 2.0f, x + 16.0f, y - 2.0f, this.chestEdge);
    }

    private void drawStar(final Canvas canvas, final float x, final float y, final float r) {
        this.scratch.reset();
        for(int k = 0; k < 10; k++) {
            final double a = Math.PI / 5.0 * k - Math.PI / 2.0;
            final float rr = k % 2 == 0 ? r : r * 0.45f;
            final float px = x + (float)Math.cos(a) * rr;
            final float py = y + (float)Math.sin(a) * rr;
            if(k == 0) {
                this.scratch.moveTo(px, py);
            } else {
                this.scratch.lineTo(px, py);
            }
        }
        this.scratch.close();
        canvas.drawPath(this.scratch, this.star);
        canvas.drawPath(this.scratch, this.starEdge);
    }

    private void drawPlayer(final Canvas canvas, final float x, final float y, final float angle) {
        if(Float.isNaN(angle)) {
            canvas.drawCircle(x, y, 16.0f, this.player);
            canvas.drawCircle(x, y, 16.0f, this.playerEdge);
            return;
        }
        canvas.save();
        canvas.rotate((float)Math.toDegrees(angle), x, y);
        this.scratch.reset();
        this.scratch.moveTo(x, y - 26.0f);
        this.scratch.lineTo(x + 17.0f, y + 16.0f);
        this.scratch.lineTo(x, y + 8.0f);
        this.scratch.lineTo(x - 17.0f, y + 16.0f);
        this.scratch.close();
        canvas.drawPath(this.scratch, this.player);
        canvas.drawPath(this.scratch, this.playerEdge);
        canvas.restore();
    }
}
