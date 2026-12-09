package legend.severedchains.android.second;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * Draws the latest {@link MapSnapshot} on the second screen in a tabletop-map style: a dark sea with a faint chart
 * grid, the walkable floor (field) or road-grown land (world) on top, then markers, the player and a legend.
 * UI thread only.
 */
final class MapView extends View {
    private static final int SEA_CENTRE = Color.rgb(30, 52, 66);
    private static final int SEA_EDGE = Color.rgb(8, 14, 22);
    private static final int MAX_LEGEND_LINES = 8;
    private static final float LEGEND_TOP = 48.0f;
    private static final float LEGEND_LINE = 42.0f;
    private static final float TITLE_SPACE = 70.0f;

    private static final String[] SERVICE_GLYPHS = {"S", "I", "+", "W", "$"};
    private static final String[] SERVICE_NAMES = {"Save", "Inn", "Clinic", "Weapons", "Items"};
    private static final int[] SERVICE_COLOURS = {
        Color.rgb(90, 160, 240), Color.rgb(170, 120, 220), Color.rgb(230, 90, 90), Color.rgb(150, 156, 170), Color.rgb(220, 160, 50),
    };

    private final Paint sea = new Paint();
    private final Paint grid = stroke(Color.argb(28, 180, 210, 230), 1.5f);
    private final Paint vignette = new Paint();

    // Field
    private final Paint floorEdge = stroke(Color.rgb(24, 22, 18), 12.0f);
    private final Paint floorShadow = fill(Color.argb(120, 0, 0, 0));
    private final Paint floor = fill(Color.rgb(214, 198, 160));
    private final Paint floorSeam = stroke(Color.rgb(214, 198, 160), 2.0f);
    private final Paint blocked = fill(Color.rgb(92, 84, 70));
    private final Paint exit = fill(Color.rgb(96, 196, 128));
    private final Paint exitGlow = stroke(Color.argb(110, 96, 220, 140), 10.0f);
    private final Paint shop = fill(Color.rgb(232, 166, 80));
    private final Paint groundPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap groundBitmap;
    private final Paint exitTint = fill(Color.argb(110, 96, 220, 140));
    private final Paint shopTint = fill(Color.argb(100, 240, 170, 70));
    private final Paint blockedTint = fill(Color.argb(150, 20, 18, 16));
    private final Paint exitArrow = fill(Color.rgb(120, 236, 150));
    private final Paint exitArrowEdge = stroke(Color.rgb(16, 60, 30), 3.0f);
    private final Paint exitLabel = text(Color.rgb(200, 250, 210), 26.0f, Typeface.DEFAULT_BOLD);

    // World
    private final Paint landOuter = stroke(Color.argb(60, 104, 132, 82), 120.0f);
    private final Paint landMiddle = stroke(Color.argb(110, 116, 146, 88), 76.0f);
    private final Paint landInner = stroke(Color.argb(170, 138, 162, 100), 40.0f);
    private final Paint roadEdge = stroke(Color.rgb(70, 48, 26), 11.0f);
    private final Paint road = stroke(Color.rgb(236, 214, 160), 5.0f);
    private final Paint town = fill(Color.rgb(242, 214, 130));
    private final Paint townEdge = stroke(Color.rgb(72, 48, 20), 3.0f);
    private final Paint waystone = fill(Color.rgb(190, 200, 214));
    private final Paint banner = fill(Color.argb(215, 18, 20, 28));
    private final Paint bannerEdge = stroke(Color.argb(160, 226, 200, 140), 1.5f);
    private final Paint label = text(Color.rgb(246, 236, 210), 28.0f, Typeface.SERIF);
    private final Paint count = text(Color.rgb(236, 236, 240), 22.0f, Typeface.DEFAULT_BOLD);
    private final Paint glyph = text(Color.WHITE, 18.0f, Typeface.DEFAULT_BOLD);
    private final Paint done = text(Color.rgb(140, 210, 150), 22.0f, Typeface.DEFAULT_BOLD);
    private final Paint layerScratch = fill(Color.TRANSPARENT);

    // Shared
    private final Paint title = text(Color.rgb(240, 222, 170), 40.0f, Typeface.create(Typeface.SERIF, Typeface.BOLD));
    private final Paint titleRule = stroke(Color.argb(150, 226, 200, 140), 2.0f);
    private final Paint chest = fill(Color.rgb(232, 178, 48));
    private final Paint chestEdge = stroke(Color.rgb(90, 50, 10), 3.0f);
    private final Paint star = fill(Color.rgb(130, 226, 255));
    private final Paint starEdge = stroke(Color.rgb(20, 60, 90), 2.5f);
    private final Paint markerShadow = fill(Color.argb(110, 0, 0, 0));
    private final Paint person = fill(Color.rgb(250, 236, 210));
    private final Paint personEdge = fill(Color.rgb(70, 50, 40));
    private final Paint saveGlow = fill(Color.argb(90, 120, 220, 255));
    private final Paint saveRing = stroke(Color.rgb(140, 230, 255), 5.0f);
    private final Paint saveCore = fill(Color.WHITE);
    private final Paint player = fill(Color.rgb(235, 64, 52));
    private final Paint playerEdge = stroke(Color.WHITE, 4.0f);
    private final Paint playerRing = stroke(Color.argb(150, 255, 120, 100), 4.0f);
    private final Paint legend = text(Color.rgb(225, 228, 235), 30.0f, Typeface.DEFAULT_BOLD);
    private final Paint legendTitle = text(Color.rgb(150, 160, 175), 26.0f, Typeface.DEFAULT_BOLD);
    private final Paint legendPanel = fill(Color.argb(235, 16, 20, 30));
    private final Paint badge = fill(Color.rgb(20, 22, 30));
    private final Paint badgeEdge = stroke(Color.rgb(200, 190, 160), 2.0f);
    private final Paint badgeText = text(Color.WHITE, 22.0f, Typeface.DEFAULT_BOLD);
    private final Path scratch = new Path();
    private final RectF rect = new RectF();

    private MapSnapshot snapshot = MapSnapshot.EMPTY;

    MapView(final Context context) {
        super(context);
        this.road.setPathEffect(new DashPathEffect(new float[] {18.0f, 10.0f}, 0.0f));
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

    private static Paint text(final int colour, final float size, final Typeface face) {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colour);
        p.setTextSize(size);
        p.setTypeface(face);
        return p;
    }

    @Override
    protected void onSizeChanged(final int w, final int h, final int oldw, final int oldh) {
        this.sea.setShader(new RadialGradient(w / 2.0f, h / 2.0f, Math.max(w, h) * 0.75f, SEA_CENTRE, SEA_EDGE, Shader.TileMode.CLAMP));
        this.vignette.setShader(new LinearGradient(0, 0, 0, h, new int[] {Color.argb(90, 0, 0, 0), Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(110, 0, 0, 0)},
            new float[] {0.0f, 0.18f, 0.82f, 1.0f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        final MapSnapshot s = this.snapshot;
        canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.sea);
        for(float gx = 40.0f; gx < this.getWidth(); gx += 80.0f) {
            canvas.drawLine(gx, 0, gx, this.getHeight(), this.grid);
        }
        for(float gy = 40.0f; gy < this.getHeight(); gy += 80.0f) {
            canvas.drawLine(0, gy, this.getWidth(), gy, this.grid);
        }
        if(s.kind == MapSnapshot.Kind.NONE) {
            canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.vignette);
            return;
        }

        final int legendLines = s.kind == MapSnapshot.Kind.FIELD ? Math.min(s.markerTypes.length, MAX_LEGEND_LINES) : 0;
        final boolean legendMore = s.kind == MapSnapshot.Kind.FIELD && s.markerTypes.length > MAX_LEGEND_LINES;
        final float legendSpace = s.kind == MapSnapshot.Kind.WORLD ? 64.0f :
            legendLines > 0 ? LEGEND_TOP + (legendLines + (legendMore ? 1 : 0)) * LEGEND_LINE + 24.0f : 0.0f;
        final float titleSpace = s.title != null ? TITLE_SPACE : 0.0f;

        // World labels hang to the right of their dots: leave room for them
        final float pad = s.kind == MapSnapshot.Kind.WORLD ? 70.0f : 56.0f;
        final float rightPad = s.kind == MapSnapshot.Kind.WORLD ? 260.0f : pad;
        final float w = this.getWidth() - pad - rightPad;
        final float h = this.getHeight() - pad * 2 - legendSpace - titleSpace;
        final float spanX = Math.max(1.0f, s.maxX - s.minX);
        final float spanY = Math.max(1.0f, s.maxY - s.minY);
        final float scale = Math.min(w / spanX, h / spanY);
        final float ox = pad + (w - spanX * scale) / 2.0f - s.minX * scale;
        final float oy = pad + titleSpace + (h - spanY * scale) / 2.0f - s.minY * scale;

        if(s.kind == MapSnapshot.Kind.FIELD) {
            this.drawField(canvas, s, ox, oy, scale);
        } else {
            this.drawWorld(canvas, s, ox, oy, scale);
        }

        if(s.kind == MapSnapshot.Kind.FIELD) {
            for(int i = 0; i + 1 < s.people.length; i += 2) {
                this.drawPerson(canvas, ox + s.people[i] * scale, oy + s.people[i + 1] * scale);
            }
            if(s.savePoint != null) {
                this.drawSavePoint(canvas, ox + s.savePoint[0] * scale, oy + s.savePoint[1] * scale);
            }
        }

        for(int i = 0; i < s.markerTypes.length; i++) {
            if(Float.isNaN(s.markers[i * 2])) {
                continue; // no position on the map (listed in the legend)
            }
            final float x = ox + s.markers[i * 2] * scale;
            final float y = oy + s.markers[i * 2 + 1] * scale;
            canvas.drawOval(x - 18.0f, y + 8.0f, x + 18.0f, y + 18.0f, this.markerShadow);
            if(s.markerTypes[i] == MapSnapshot.MARKER_CHEST) {
                this.drawChest(canvas, x, y, 1.0f);
            } else {
                this.drawStar(canvas, x, y, 18.0f);
            }
            if(legendLines > 0) {
                this.drawBadge(canvas, x + 20.0f, y - 20.0f, i + 1);
            }
        }

        if(s.playerVisible) {
            this.drawPlayer(canvas, ox + s.playerX * scale, oy + s.playerY * scale, s.kind == MapSnapshot.Kind.FIELD ? s.playerAngle : Float.NaN);
        }

        canvas.drawRect(0, 0, this.getWidth(), this.getHeight(), this.vignette);

        if(s.title != null) {
            this.drawTitle(canvas, s.title);
        }

        if(s.kind == MapSnapshot.Kind.WORLD) {
            this.drawWorldKey(canvas);
        } else if(legendSpace > 0.0f) {
            this.drawFieldLegend(canvas, s, legendSpace, legendLines, legendMore);
        }
    }

    // ---------------------------------------------------------------- field

    private void tracePolygon(final float[] poly, final float ox, final float oy, final float scale, final float dx, final float dy) {
        this.scratch.reset();
        this.scratch.moveTo(ox + poly[0] * scale + dx, oy + poly[1] * scale + dy);
        for(int v = 2; v < poly.length; v += 2) {
            this.scratch.lineTo(ox + poly[v] * scale + dx, oy + poly[v + 1] * scale + dy);
        }
        this.scratch.close();
    }

    private void drawField(final Canvas canvas, final MapSnapshot s, final float ox, final float oy, final float scale) {
        // Drop shadow, then a thick outline under everything: after the fill only the outer edge of the floor shows
        for(int pass = 0; pass < 2; pass++) {
            for(int i = 0; i < s.polygons.length; i++) {
                if(s.polygons[i].length < 6 || s.polygonTypes[i] == MapSnapshot.POLY_BLOCKED) {
                    continue;
                }
                if(pass == 0) {
                    this.tracePolygon(s.polygons[i], ox, oy, scale, 8.0f, 12.0f);
                    canvas.drawPath(this.scratch, this.floorShadow);
                } else {
                    this.tracePolygon(s.polygons[i], ox, oy, scale, 0.0f, 0.0f);
                    canvas.drawPath(this.scratch, this.floorEdge);
                }
            }
        }

        final boolean ground = s.ground != null && s.groundVerts.length >= 6;
        for(int i = 0; i < s.polygons.length; i++) {
            if(s.polygons[i].length < 6) {
                continue;
            }
            this.tracePolygon(s.polygons[i], ox, oy, scale, 0.0f, 0.0f);
            switch(s.polygonTypes[i]) {
                case MapSnapshot.POLY_BLOCKED -> canvas.drawPath(this.scratch, this.blocked);
                case MapSnapshot.POLY_EXIT -> {
                    canvas.drawPath(this.scratch, this.exitGlow);
                    canvas.drawPath(this.scratch, ground ? this.floor : this.exit);
                }
                case MapSnapshot.POLY_SHOP -> canvas.drawPath(this.scratch, ground ? this.floor : this.shop);
                default -> {
                    canvas.drawPath(this.scratch, this.floor);
                    canvas.drawPath(this.scratch, this.floorSeam); // hides hairline cracks between triangles
                }
            }
        }

        if(!ground) {
            this.drawExits(canvas, s, ox, oy, scale);
            return;
        }

        // The field's own background picture, laid onto the floor as seen from above
        if(s.ground != this.groundBitmap) {
            this.groundBitmap = s.ground;
            this.groundPaint.setShader(new BitmapShader(s.ground, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        }
        canvas.save();
        canvas.translate(ox, oy);
        canvas.scale(scale, scale);
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, s.groundVerts.length, s.groundVerts, 0, s.groundTexs, 0,
            null, 0, null, 0, 0, this.groundPaint);
        canvas.restore();

        // Exits, shops and blocked floor as tints over the picture
        for(int i = 0; i < s.polygons.length; i++) {
            if(s.polygons[i].length < 6) {
                continue;
            }
            final Paint tint = switch(s.polygonTypes[i]) {
                case MapSnapshot.POLY_EXIT -> this.exitTint;
                case MapSnapshot.POLY_SHOP -> this.shopTint;
                case MapSnapshot.POLY_BLOCKED -> this.blockedTint;
                default -> null;
            };
            if(tint != null) {
                this.tracePolygon(s.polygons[i], ox, oy, scale, 0.0f, 0.0f);
                canvas.drawPath(this.scratch, tint);
            }
        }
        this.drawExits(canvas, s, ox, oy, scale);
    }

    /** Arrow at each exit pointing out of the map, with the area it leads to when that's another area */
    private void drawExits(final Canvas canvas, final MapSnapshot s, final float ox, final float oy, final float scale) {
        for(int i = 0; i < s.exitNames.length; i++) {
            final float x = ox + s.exits[i * 4] * scale;
            final float y = oy + s.exits[i * 4 + 1] * scale;
            final float dx = s.exits[i * 4 + 2];
            final float dy = s.exits[i * 4 + 3];

            this.scratch.reset();
            this.scratch.moveTo(x + dx * 24.0f, y + dy * 24.0f);
            this.scratch.lineTo(x - dy * 16.0f - dx * 8.0f, y + dx * 16.0f - dy * 8.0f);
            this.scratch.lineTo(x - dx * 2.0f, y - dy * 2.0f);
            this.scratch.lineTo(x + dy * 16.0f - dx * 8.0f, y - dx * 16.0f - dy * 8.0f);
            this.scratch.close();
            canvas.drawPath(this.scratch, this.exitArrow);
            canvas.drawPath(this.scratch, this.exitArrowEdge);

            final String name = s.exitNames[i];
            if(name == null) {
                continue;
            }
            final float tw = this.exitLabel.measureText(name);
            float lx = x + dx * 44.0f - (dx < -0.3f ? tw + 20.0f : dx > 0.3f ? 0.0f : tw / 2.0f + 10.0f);
            float ly = y + dy * 44.0f - 20.0f;
            lx = Math.max(8.0f, Math.min(this.getWidth() - tw - 28.0f, lx));
            ly = Math.max(8.0f, Math.min(this.getHeight() - 48.0f, ly));
            this.rect.set(lx, ly, lx + tw + 20.0f, ly + 38.0f);
            canvas.drawRoundRect(this.rect, 10.0f, 10.0f, this.banner);
            canvas.drawRoundRect(this.rect, 10.0f, 10.0f, this.bannerEdge);
            canvas.drawText(name, lx + 10.0f, ly + 28.0f, this.exitLabel);
        }
    }

    /** Another character in the field: a small pin */
    private void drawPerson(final Canvas canvas, final float x, final float y) {
        canvas.drawOval(x - 12.0f, y + 6.0f, x + 12.0f, y + 14.0f, this.markerShadow);
        canvas.drawCircle(x, y, 11.0f, this.personEdge);
        canvas.drawCircle(x, y, 8.0f, this.person);
    }

    /** The save point: a glowing ring with a tag */
    private void drawSavePoint(final Canvas canvas, final float x, final float y) {
        canvas.drawCircle(x, y, 30.0f, this.saveGlow);
        canvas.drawCircle(x, y, 18.0f, this.saveRing);
        canvas.drawCircle(x, y, 7.0f, this.saveCore);
        final float tw = this.exitLabel.measureText("Save");
        this.rect.set(x - tw / 2.0f - 10.0f, y + 26.0f, x + tw / 2.0f + 10.0f, y + 62.0f);
        canvas.drawRoundRect(this.rect, 10.0f, 10.0f, this.banner);
        canvas.drawRoundRect(this.rect, 10.0f, 10.0f, this.bannerEdge);
        canvas.drawText("Save", x - tw / 2.0f, y + 53.0f, this.exitLabel);
    }

    private void drawFieldLegend(final Canvas canvas, final MapSnapshot s, final float legendSpace, final int lines, final boolean more) {
        final float pad = 40.0f;
        final float top = this.getHeight() - legendSpace;
        canvas.drawRect(0.0f, top, this.getWidth(), this.getHeight(), this.legendPanel);
        canvas.drawLine(0.0f, top, this.getWidth(), top, this.titleRule);
        canvas.drawText("Still to collect here", pad, top + 36.0f, this.legendTitle);
        for(int i = 0; i < lines; i++) {
            final float y = top + LEGEND_TOP + i * LEGEND_LINE + 21.0f;
            this.drawBadge(canvas, pad + 14.0f, y, i + 1);
            if(s.markerTypes[i] == MapSnapshot.MARKER_CHEST) {
                this.drawChest(canvas, pad + 62.0f, y, 1.0f);
            } else {
                this.drawStar(canvas, pad + 62.0f, y, 16.0f);
            }
            final String text = s.markerLabels[i] != null ? s.markerLabels[i] : "";
            final String kind = s.markerTypes[i] == MapSnapshot.MARKER_CHEST ? "Chest: " : "";
            canvas.drawText(kind + text, pad + 96.0f, y + 11.0f, this.legend);
        }
        if(more) {
            canvas.drawText("+ " + (s.markerTypes.length - MAX_LEGEND_LINES) + " more", pad + 96.0f, top + LEGEND_TOP + lines * LEGEND_LINE + 32.0f, this.legendTitle);
        }
    }

    // ---------------------------------------------------------------- world map

    private void traceLine(final float[] line, final float ox, final float oy, final float scale) {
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
    }

    private void drawWorld(final Canvas canvas, final MapSnapshot s, final float ox, final float oy, final float scale) {
        // Land grows around the roads and places in soft layers, then the roads on top
        for(final Paint layer : new Paint[] {this.landOuter, this.landMiddle, this.landInner}) {
            for(final float[] line : s.lines) {
                this.traceLine(line, ox, oy, scale);
                canvas.drawPath(this.scratch, layer);
            }
            this.layerScratch.setColor(layer.getColor());
            for(int i = 0; i < s.points.length / 2; i++) {
                canvas.drawCircle(ox + s.points[i * 2] * scale, oy + s.points[i * 2 + 1] * scale, layer.getStrokeWidth() / 2.0f, this.layerScratch);
            }
        }
        for(final float[] line : s.lines) {
            this.traceLine(line, ox, oy, scale);
            canvas.drawPath(this.scratch, this.roadEdge);
            canvas.drawPath(this.scratch, this.road);
        }

        for(int i = 0; i < s.points.length / 2; i++) {
            final float x = ox + s.points[i * 2] * scale;
            final float y = oy + s.points[i * 2 + 1] * scale;
            final int services = i < s.pointServices.length ? s.pointServices[i] : 0;
            if((services & 0x1e) != 0) {
                this.drawTown(canvas, x, y);
            } else {
                this.drawWaystone(canvas, x, y);
            }
            this.drawPlaceLabel(canvas, s, i, x, y, services);
        }
    }

    private void drawTown(final Canvas canvas, final float x, final float y) {
        // A little house: walls, roof and a door
        this.scratch.reset();
        this.scratch.moveTo(x - 15.0f, y + 12.0f);
        this.scratch.lineTo(x - 15.0f, y - 4.0f);
        this.scratch.lineTo(x, y - 18.0f);
        this.scratch.lineTo(x + 15.0f, y - 4.0f);
        this.scratch.lineTo(x + 15.0f, y + 12.0f);
        this.scratch.close();
        canvas.drawOval(x - 18.0f, y + 8.0f, x + 18.0f, y + 18.0f, this.markerShadow);
        canvas.drawPath(this.scratch, this.town);
        canvas.drawPath(this.scratch, this.townEdge);
        canvas.drawRect(x - 4.0f, y + 2.0f, x + 4.0f, y + 12.0f, this.townEdge);
    }

    private void drawWaystone(final Canvas canvas, final float x, final float y) {
        this.scratch.reset();
        this.scratch.moveTo(x, y - 14.0f);
        this.scratch.lineTo(x + 11.0f, y);
        this.scratch.lineTo(x, y + 14.0f);
        this.scratch.lineTo(x - 11.0f, y);
        this.scratch.close();
        canvas.drawPath(this.scratch, this.waystone);
        canvas.drawPath(this.scratch, this.townEdge);
    }

    private void drawPlaceLabel(final Canvas canvas, final MapSnapshot s, final int i, final float x, final float y, final int services) {
        final String name = s.pointNames[i];
        if(name == null || name.isEmpty()) {
            return;
        }

        int serviceCount = 0;
        for(int b = 0; b < SERVICE_GLYPHS.length; b++) {
            if((services & 1 << b) != 0) {
                serviceCount++;
            }
        }
        final int chests = i < s.pointChests.length ? s.pointChests[i] : -1;
        final int stars = i < s.pointStardust.length ? s.pointStardust[i] : -1;
        final boolean treasureKnown = chests >= 0 && stars >= 0;
        final boolean hasSecondLine = serviceCount > 0 || treasureKnown;

        final float nameW = this.label.measureText(name);
        final float secondW = serviceCount * 28.0f + (treasureKnown ? (chests + stars == 0 ? 40.0f : 120.0f) : 0.0f);
        final float bw = Math.max(nameW, secondW) + 24.0f;
        final float bh = hasSecondLine ? 74.0f : 42.0f;
        float bx = x + 22.0f;
        if(bx + bw > this.getWidth() - 8.0f) {
            bx = x - 22.0f - bw; // flip to the left near the edge
        }
        final float by = y - 21.0f;
        this.rect.set(bx, by, bx + bw, by + bh);
        canvas.drawRoundRect(this.rect, 10.0f, 10.0f, this.banner);
        canvas.drawRoundRect(this.rect, 10.0f, 10.0f, this.bannerEdge);
        canvas.drawText(name, bx + 12.0f, by + 30.0f, this.label);

        if(!hasSecondLine) {
            return;
        }
        float cx = bx + 24.0f;
        final float cy = by + 54.0f;
        for(int b = 0; b < SERVICE_GLYPHS.length; b++) {
            if((services & 1 << b) == 0) {
                continue;
            }
            this.glyphCircle(canvas, cx, cy, b);
            cx += 28.0f;
        }
        if(treasureKnown) {
            if(chests + stars == 0) {
                canvas.drawText("✓", cx - 6.0f, cy + 8.0f, this.done);
                return;
            }
            if(chests > 0) {
                this.drawChest(canvas, cx + 4.0f, cy, 0.65f);
                canvas.drawText(Integer.toString(chests), cx + 20.0f, cy + 8.0f, this.count);
                cx += 56.0f;
            }
            if(stars > 0) {
                this.drawStar(canvas, cx + 2.0f, cy, 12.0f);
                canvas.drawText(Integer.toString(stars), cx + 18.0f, cy + 8.0f, this.count);
            }
        }
    }

    private void glyphCircle(final Canvas canvas, final float x, final float y, final int service) {
        this.layerScratch.setColor(SERVICE_COLOURS[service]);
        canvas.drawCircle(x, y, 12.0f, this.layerScratch);
        final String g = SERVICE_GLYPHS[service];
        canvas.drawText(g, x - this.glyph.measureText(g) / 2.0f, y + 6.5f, this.glyph);
    }

    private void drawWorldKey(final Canvas canvas) {
        final float top = this.getHeight() - 64.0f;
        canvas.drawRect(0.0f, top, this.getWidth(), this.getHeight(), this.legendPanel);
        canvas.drawLine(0.0f, top, this.getWidth(), top, this.titleRule);
        float x = 40.0f;
        final float y = top + 32.0f;
        for(int b = 0; b < SERVICE_GLYPHS.length; b++) {
            this.glyphCircle(canvas, x, y, b);
            canvas.drawText(SERVICE_NAMES[b], x + 20.0f, y + 8.0f, this.count);
            x += 40.0f + this.count.measureText(SERVICE_NAMES[b]);
        }
        this.drawChest(canvas, x + 4.0f, y, 0.65f);
        this.drawStar(canvas, x + 34.0f, y, 12.0f);
        canvas.drawText("left to find", x + 56.0f, y + 8.0f, this.count);
    }

    // ---------------------------------------------------------------- shared

    private void drawTitle(final Canvas canvas, final String text) {
        final float tw = this.title.measureText(text);
        final float cx = this.getWidth() / 2.0f;
        final float y = 52.0f;
        canvas.drawText(text, cx - tw / 2.0f, y, this.title);
        canvas.drawLine(cx - tw / 2.0f - 120.0f, y - 13.0f, cx - tw / 2.0f - 20.0f, y - 13.0f, this.titleRule);
        canvas.drawLine(cx + tw / 2.0f + 20.0f, y - 13.0f, cx + tw / 2.0f + 120.0f, y - 13.0f, this.titleRule);
    }

    private void drawBadge(final Canvas canvas, final float x, final float y, final int number) {
        canvas.drawCircle(x, y, 15.0f, this.badge);
        canvas.drawCircle(x, y, 15.0f, this.badgeEdge);
        final String text = Integer.toString(number);
        canvas.drawText(text, x - this.badgeText.measureText(text) / 2.0f, y + 8.0f, this.badgeText);
    }

    private void drawChest(final Canvas canvas, final float x, final float y, final float size) {
        final float hw = 16.0f * size;
        final float hh = 12.0f * size;
        canvas.drawRoundRect(x - hw, y - hh, x + hw, y + hh, 5.0f * size, 5.0f * size, this.chest);
        canvas.drawRoundRect(x - hw, y - hh, x + hw, y + hh, 5.0f * size, 5.0f * size, this.chestEdge);
        canvas.drawLine(x - hw, y - 2.0f * size, x + hw, y - 2.0f * size, this.chestEdge);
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
        canvas.drawCircle(x, y, 30.0f, this.playerRing);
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
