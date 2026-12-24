package legend.severedchains.android.second;

import android.util.Log;
import legend.core.IoHelper;
import legend.core.gpu.Rect4i;
import legend.core.gte.MV;
import legend.core.platform.MapMarkers;
import legend.game.scripting.ScriptFile;
import legend.game.scripting.ScriptState;
import legend.game.submap.CollisionGeometry;
import legend.game.submap.CollisionPrimitiveInfo0c;
import legend.game.submap.RetailSubmap;
import legend.game.submap.SMap;
import legend.game.submap.Submap;
import legend.game.submap.SubmapObject;
import legend.game.submap.SubmapObject210;
import legend.game.tmd.TmdObjTable1c;
import legend.game.wmap.DirectionalPathSegmentData08;
import legend.game.wmap.Location14;
import legend.game.wmap.WMap;
import legend.game.i18n.I18n;
import legend.lodmod.LodMod;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

import static legend.core.GameEngine.REGISTRIES;
import static legend.game.EngineStates.currentEngineState_8004dd04;
import static legend.core.GameEngine.GTE;
import static legend.game.Graphics.GsGetLws;
import static legend.game.Graphics.PopMatrix;
import static legend.game.Graphics.PushMatrix;
import static legend.game.Graphics.worldToScreenMatrix_800c3548;
import static legend.game.Scus94491BpeSegment_800b.gameState_800babc8;
import static legend.game.wmap.WmapStatics.directionalPathSegmentData_800f2248;
import static legend.game.wmap.WmapStatics.locations_800f0e34;
import static legend.game.wmap.WmapStatics.pathDotPosArr_800f591c;
import static legend.game.wmap.WmapStatics.pathSegmentLengths_800f5810;
import static legend.game.wmap.WmapStatics.places_800f0234;
import static legend.game.SItem.worldMapNames_8011c1ec;
import static legend.game.SItem.submapNames_8011c108;
import static legend.game.Scus94491BpeSegment_800b.submapId_800bd808;

/**
 * Reads the field (submap) or world map state on the game thread and turns it into a {@link MapSnapshot}.
 *
 * <p>Pickup markers come from the submap's own scripts, as found in the retail data:
 * <ul>
 *   <li>Chest: a submap object whose script calls {@code scriptGiveChestContents} (function 864) and then sets its
 *   opened bit with {@code scriptSetFlag var[127], bit, 1} (var 127 = {@code chestFlags_1c4}); item and bit may be
 *   fixed or held in stor[] variables set by constant moves. All four discs: 415 of 431 give-chest calls in map objects
 *   (the rest are story items).</li>
 *   <li>Stardust: examine-spot tables of the scripts that count Stardust (rows x, y, z, radius, flag, text). Rows
 *   with flag 451..500 are Stardust, found once {@code scriptFlags2_bc} has the flag. 46 of 50 (4 come from events).</li>
 * </ul>
 */
final class MapSampler {
    private static final int OP_GIVE_CHEST = 0x03600238;   // call 864, 2 params
    private static final int OP_SET_FLAG = 0x00090338;     // call 9, 3 params
    private static final int PARAM_VAR127 = 0x0500007f;     // var[127]
    private static final int PARAM_VAR19 = 0x05000013;      // var[19] = Stardust count
    private static final int STARDUST_FLAG_MIN = 0x1c3;
    private static final int STARDUST_FLAG_MAX = 0x1f4;

    private static final String TAG = "SecondScreenMap";

    private record Chest(int objectIndex, int flag, String contents) { }
    record Stardust(float x, float y, float z, int flag, boolean anywhere) { }
    private static final int WHOLE_MAP_RADIUS = 1000;
    /** Submap objects with at least this many model parts are drawn as characters */
    private static final int PERSON_MIN_PARTS = 8;

    // Field cache, per loaded submap and camera
    private Submap cachedSubmap;
    /** Scripts seen at the last scan: the submap object exists before its scripts finish loading in the background */
    private int cachedScriptCount = -1;
    private CollisionGeometry cachedGeometry;
    private int cachedPrimitiveCount = -1;
    private float cachedRightX = Float.NaN;
    private float cachedRightZ;
    private float[][] fieldPolygons;
    private int[] fieldPrimitiveIndices;
    private float[] fieldBounds;
    private int loggedAreaCut = -1;
    private Submap loggedPeopleSubmap;

    // Ground art: the field's background picture laid onto the floor seen from above
    private static final int GROUND_MAX_DEPTH = 3;
    private static final float GROUND_MAX_EDGE = 24.0f;
    private static final int GROUND_MAX_FLOATS = 200_000;
    private int[] groundSource;
    private android.graphics.Bitmap groundPicture;
    private float[] groundVerts = new float[0];
    private float[] groundTexs = new float[0];
    private CollisionGeometry groundGeometry;
    private int groundPrimitiveCount = -1;
    private final float[] groundKey = new float[6];
    private final MV groundLw = new MV();
    private final MV groundLs = new MV();
    private final Vector3f groundWorld = new Vector3f();
    private float groundOffsetX;
    private float groundOffsetY;
    private float[] meshVerts = new float[1024];
    private float[] meshTexs = new float[1024];
    private int meshCount;
    private List<Chest> chests = List.of();
    private List<Stardust> stardust = List.of();

    // World map cache
    private Object cachedContinent;
    private float cachedWorldRightX = Float.NaN;
    private float cachedWorldRightZ;
    private boolean[] cachedShown;
    private float[][] worldLines;
    private float[] worldPoints;
    private String[] worldNames;
    private int[] worldServices;
    private int[] worldAreas;
    private float[] worldBounds;

    private float rightX;
    private float rightZ;
    private float forwardX;
    private float forwardZ;

    MapSnapshot sample(final MapMarkers markerMode) {
        if(currentEngineState_8004dd04 instanceof final SMap smap) {
            return this.sampleField(smap, markerMode);
        }
        if(currentEngineState_8004dd04 instanceof final WMap wmap) {
            return this.sampleWorld(wmap);
        }
        this.cachedSubmap = null;
        return MapSnapshot.EMPTY;
    }

    /** Camera axes on the ground plane from the world-to-screen matrix (PS1 row 1 = screen right, row 3 = depth) */
    private boolean updateCameraAxes() {
        final MV m = worldToScreenMatrix_800c3548;
        float rx = m.m00;
        float rz = m.m20;
        float fx = m.m02;
        float fz = m.m22;
        final float rl = (float)Math.hypot(rx, rz);
        final float fl = (float)Math.hypot(fx, fz);
        if(rl < 1e-4f || fl < 1e-4f) {
            return false;
        }
        rx /= rl;
        rz /= rl;
        fx /= fl;
        fz /= fl;
        this.rightX = rx;
        this.rightZ = rz;
        this.forwardX = fx;
        this.forwardZ = fz;
        return true;
    }

    private float mapX(final float x, final float z) {
        return x * this.rightX + z * this.rightZ;
    }

    private float mapY(final float x, final float z) {
        return -(x * this.forwardX + z * this.forwardZ);
    }

    private static boolean axesMoved(final float cachedX, final float cachedZ, final float x, final float z) {
        return Float.isNaN(cachedX) || Math.abs(cachedX - x) > 0.02f || Math.abs(cachedZ - z) > 0.02f;
    }

    // ---------------------------------------------------------------- field

    private MapSnapshot sampleField(final SMap smap, final MapMarkers markerMode) {
        final Submap submap = smap.submap;
        final CollisionGeometry geometry = smap.getCollisionGeometry();
        if(submap == null || geometry == null || geometry.primitiveCount_0c <= 0 || geometry.verts_04 == null || !this.updateCameraAxes()) {
            return MapSnapshot.EMPTY;
        }

        final int scriptCount = scriptCount(submap);
        if(submap != this.cachedSubmap) {
            this.cachedSubmap = submap;
            this.cachedScriptCount = -1;
            this.chests = List.of();
            this.stardust = List.of();
            this.cachedGeometry = null;
        }
        if(scriptCount != this.cachedScriptCount) {
            this.cachedScriptCount = scriptCount;
            if(scriptCount > 0) {
                this.scanScripts(submap);
            }
        }

        if(geometry != this.cachedGeometry || geometry.primitiveCount_0c != this.cachedPrimitiveCount ||
            axesMoved(this.cachedRightX, this.cachedRightZ, this.rightX, this.rightZ)) {
            this.buildFieldGeometry(geometry);
            this.cachedGeometry = geometry;
            this.cachedPrimitiveCount = geometry.primitiveCount_0c;
            this.cachedRightX = this.rightX;
            this.cachedRightZ = this.rightZ;
        }

        // Exits, shops and blockers change while scripts run: classify every sample
        final byte[] types = new byte[this.fieldPolygons.length];
        for(int i = 0; i < types.length; i++) {
            final int primitive = this.fieldPrimitiveIndices[i];
            final int info = geometry.getCollisionAndTransitionInfo(primitive);
            if((info & 0x8) != 0 || !geometry.primitiveInfo_14[primitive].flatEnoughToWalkOn_01) {
                types[i] = MapSnapshot.POLY_BLOCKED;
            } else if((info & 0x10) != 0) {
                types[i] = MapSnapshot.POLY_EXIT;
            } else if((info & 0x20) != 0) {
                types[i] = MapSnapshot.POLY_SHOP;
            } else {
                types[i] = MapSnapshot.POLY_FLOOR;
            }
        }

        float px = 0.0f;
        float py = 0.0f;
        float angle = 0.0f;
        boolean playerVisible = false;
        final ScriptState<SubmapObject210> player = smap.sobjs_800c6880[0];
        if(player != null && player.innerStruct_00 != null) {
            final Vector3f pos = player.innerStruct_00.model_00.coord2_14.coord.transfer;
            px = this.mapX(pos.x, pos.z);
            py = this.mapY(pos.x, pos.z);
            // Facing as SMap uses it for the interaction reach: (-sin r, -cos r)
            final float r = player.innerStruct_00.model_00.coord2_14.transforms.rotate.y;
            final float fx = (float)-Math.sin(r);
            final float fz = (float)-Math.cos(r);
            angle = (float)Math.atan2(this.mapX(fx, fz), -this.mapY(fx, fz));
            playerVisible = !player.innerStruct_00.hidden_128;
        }

        final float[] markerXY = new float[(this.chests.size() + this.stardust.size()) * 2];
        final byte[] markerTypes = new byte[this.chests.size() + this.stardust.size()];
        final String[] markerLabels = new String[markerTypes.length];
        int count = 0;
        if(markerMode != MapMarkers.OFF) {
            for(final Chest chest : this.chests) {
                if(isChestOpened(chest.flag) || chest.objectIndex >= smap.sobjs_800c6880.length) {
                    continue;
                }
                final ScriptState<SubmapObject210> state = smap.sobjs_800c6880[chest.objectIndex];
                if(state == null || state.innerStruct_00 == null) {
                    continue;
                }
                final Vector3f pos = state.innerStruct_00.model_00.coord2_14.coord.transfer;
                markerXY[count * 2] = this.mapX(pos.x, pos.z);
                markerXY[count * 2 + 1] = this.mapY(pos.x, pos.z);
                markerLabels[count] = chest.contents;
                markerTypes[count++] = MapSnapshot.MARKER_CHEST;
            }
            if(markerMode == MapMarkers.EVERYTHING) {
                for(final Stardust star : this.stardust) {
                    if(gameState_800babc8.scriptFlags2_bc.get(star.flag)) {
                        continue;
                    }
                    // A whole-map examine spot has no real position: legend only
                    markerXY[count * 2] = star.anywhere ? Float.NaN : this.mapX(star.x, star.z);
                    markerXY[count * 2 + 1] = star.anywhere ? Float.NaN : this.mapY(star.x, star.z);
                    markerLabels[count] = star.anywhere ? "Stardust (search this map)" : "Stardust";
                    markerTypes[count++] = MapSnapshot.MARKER_STARDUST;
                }
            }
        }

        // Save point and other characters (submap objects with a jointed model: people; chests and props have few parts)
        float[] savePoint = null;
        if(smap.hasSavePoint()) {
            final Vector3f pos = smap.getSavePointPos();
            savePoint = new float[] {this.mapX(pos.x, pos.z), this.mapY(pos.x, pos.z)};
        }
        final float[] peopleXY = new float[smap.sobjs_800c6880.length * 2];
        int peopleCount = 0;
        for(int i = 1; i < smap.sobjs_800c6880.length; i++) {
            final ScriptState<SubmapObject210> state = smap.sobjs_800c6880[i];
            if(state == null || state.innerStruct_00 == null || state.innerStruct_00.hidden_128 || this.isChestObject(i)) {
                continue;
            }
            final SubmapObject210 sobj = state.innerStruct_00;
            if(sobj.model_00 == null || sobj.model_00.partCount_98 < PERSON_MIN_PARTS) {
                continue;
            }
            final Vector3f pos = sobj.model_00.coord2_14.coord.transfer;
            final float x = this.mapX(pos.x, pos.z);
            final float y = this.mapY(pos.x, pos.z);
            // Only those on or near the floor (scripts park unused actors far away)
            if(x < this.fieldBounds[0] - 200 || x > this.fieldBounds[2] + 200 || y < this.fieldBounds[1] - 200 || y > this.fieldBounds[3] + 200) {
                continue;
            }
            peopleXY[peopleCount * 2] = x;
            peopleXY[peopleCount * 2 + 1] = y;
            peopleCount++;
        }

        if(submap != this.loggedPeopleSubmap && scriptCount > 0) {
            this.loggedPeopleSubmap = submap;
            final StringBuilder parts = new StringBuilder();
            for(int i = 1; i < smap.sobjs_800c6880.length; i++) {
                final ScriptState<SubmapObject210> state = smap.sobjs_800c6880[i];
                if(state != null && state.innerStruct_00 != null && state.innerStruct_00.model_00 != null) {
                    parts.append(' ').append(i).append(':').append(state.innerStruct_00.model_00.partCount_98).append(state.innerStruct_00.hidden_128 ? "h" : "");
                }
            }
            Log.i(TAG, "Objects (index:parts):" + parts + "; save point " + smap.hasSavePoint() + ", " + peopleCount + " character(s) shown");
        }

        final float[] markers = java.util.Arrays.copyOf(markerXY, count * 2);
        final byte[] markerKinds = java.util.Arrays.copyOf(markerTypes, count);
        final String[] labels = java.util.Arrays.copyOf(markerLabels, count);

        // Chests often stand beside the walkable floor: keep every marker inside the picture
        final float[] b = this.fieldBounds;
        float minX = b[0];
        float minY = b[1];
        float maxX = b[2];
        float maxY = b[3];
        for(int i = 0; i < count; i++) {
            if(Float.isNaN(markers[i * 2])) {
                continue;
            }
            minX = Math.min(minX, markers[i * 2]);
            maxX = Math.max(maxX, markers[i * 2]);
            minY = Math.min(minY, markers[i * 2 + 1]);
            maxY = Math.max(maxY, markers[i * 2 + 1]);
        }
        final MapSnapshot snapshot = new MapSnapshot(MapSnapshot.Kind.FIELD, this.fieldPolygons, types, new float[0][], new float[0], new String[0],
            px, py, angle, playerVisible, markers, markerKinds, labels, minX, minY, maxX, maxY);
        snapshot.savePoint = savePoint;
        snapshot.people = java.util.Arrays.copyOf(peopleXY, peopleCount * 2);
        if(smap.submap instanceof final RetailSubmap retail) {
            try {
                this.updateGround(retail, geometry);
            } catch(final RuntimeException e) {
                Log.w(TAG, "Ground picture unavailable", e);
                this.groundPicture = null;
                this.groundSource = null;
            }
            if(this.groundPicture != null) {
                snapshot.ground = this.groundPicture;
                snapshot.groundVerts = this.groundVerts;
                snapshot.groundTexs = this.groundTexs;
            }
        }
        // Area names only when the game's area table is confirmed by the field's exits (story scenes are often filed elsewhere)
        int area = -1;
        RetailSubmap retailCut = null;
        if(smap.submap instanceof final RetailSubmap r) {
            retailCut = r;
            area = RetailSubmap.areaOfCut(r.cut);
            final int[] liveExits = new int[types.length];
            int liveCount = 0;
            for(int i = 0; i < types.length; i++) {
                if(types[i] == MapSnapshot.POLY_EXIT) {
                    liveExits[liveCount++] = geometry.getCollisionAndTransitionInfo(this.fieldPrimitiveIndices[i]) >>> 22;
                }
            }
            final boolean confirmed = r.isAreaConfirmed(r.cut, java.util.Arrays.copyOf(liveExits, liveCount));
            if(r.cut != this.loggedAreaCut) {
                this.loggedAreaCut = r.cut;
                Log.i(TAG, "Cut " + r.cut + " area " + area + (area > 0 && area < submapNames_8011c108.length ? " (" + submapNames_8011c108[area] + ")" : "")
                    + (confirmed ? " confirmed" : " unsure, name hidden") + ", exits to " + java.util.Arrays.toString(r.exitCutsOf(r.cut)));
            }
            if(!confirmed) {
                area = -1;
            }
        }
        this.addExits(snapshot, geometry, types, area, retailCut, minX, minY, maxX, maxY);
        snapshot.title = area > 0 && area < submapNames_8011c108.length && !submapNames_8011c108[area].isEmpty() ? submapNames_8011c108[area] : null;
        // (area is -1 when unsure, which hides the title)
        return snapshot;
    }

    static boolean isChestOpened(final int flag) {
        if(gameState_800babc8 == null) {
            return false; // title screen: no save loaded yet
        }
        final int[] flags = gameState_800babc8.chestFlags_1c4;
        final int word = flag >>> 5;
        return word < flags.length && (flags[word] & 1 << (flag & 0x1f)) != 0;
    }

    private void buildFieldGeometry(final CollisionGeometry geometry) {
        final MV lw = new MV();
        final MV ls = new MV();
        GsGetLws(geometry.dobj2Ptr_20.coord2_04, lw, ls);

        final List<float[]> polygons = new ArrayList<>();
        final List<Integer> indices = new ArrayList<>();
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        final Vector3f world = new Vector3f();

        for(int i = 0; i < geometry.primitiveCount_0c; i++) {
            final CollisionPrimitiveInfo0c info = geometry.primitiveInfo_14[i];
            final TmdObjTable1c.Primitive primitive = geometry.getPrimitiveForOffset(info.primitiveOffset_04);
            final int packetOffset = info.primitiveOffset_04 - primitive.offset();
            final int packetIndex = packetOffset / (primitive.width() + 4);
            final int remainder = packetOffset % (primitive.width() + 4);
            final byte[] packet = primitive.data()[packetIndex];

            final float[] poly = new float[info.vertexCount_00 * 2];
            for(int v = 0; v < info.vertexCount_00; v++) {
                final Vector3f vertex = geometry.verts_04[IoHelper.readUShort(packet, remainder + 2 + v * 2)];
                vertex.mul(lw, world).add(lw.transfer);
                final float x = this.mapX(world.x, world.z);
                final float y = this.mapY(world.x, world.z);
                poly[v * 2] = x;
                poly[v * 2 + 1] = y;
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
            }

            // Quads are stored in strip order (0, 1, 2, 3): draw as 0, 1, 3, 2
            if(poly.length == 8) {
                final float x3 = poly[6];
                final float y3 = poly[7];
                poly[6] = poly[4];
                poly[7] = poly[5];
                poly[4] = x3;
                poly[5] = y3;
            }

            polygons.add(poly);
            indices.add(i);
        }

        this.fieldPolygons = polygons.toArray(new float[0][]);
        this.fieldPrimitiveIndices = indices.stream().mapToInt(Integer::intValue).toArray();
        this.fieldBounds = new float[] {minX, minY, maxX, maxY};
    }

    /** One arrow per exit destination, at the middle of its exit floor, pointing away from the map's centre */
    private void addExits(final MapSnapshot snapshot, final CollisionGeometry geometry, final byte[] types, final int currentArea,
                          final RetailSubmap retail, final float minX, final float minY, final float maxX, final float maxY) {
        final java.util.Map<Integer, float[]> sums = new java.util.LinkedHashMap<>();
        for(int i = 0; i < types.length; i++) {
            if(types[i] != MapSnapshot.POLY_EXIT) {
                continue;
            }
            final int info = geometry.getCollisionAndTransitionInfo(this.fieldPrimitiveIndices[i]);
            final float[] poly = this.fieldPolygons[i];
            float cx = 0.0f;
            float cy = 0.0f;
            for(int v = 0; v < poly.length; v += 2) {
                cx += poly[v];
                cy += poly[v + 1];
            }
            final float[] sum = sums.computeIfAbsent(info >>> 16, k -> new float[3]);
            sum[0] += cx / (poly.length / 2);
            sum[1] += cy / (poly.length / 2);
            sum[2]++;
        }

        final float centreX = (minX + maxX) / 2.0f;
        final float centreY = (minY + maxY) / 2.0f;
        final float[] exits = new float[sums.size() * 4];
        final String[] names = new String[sums.size()];
        int n = 0;
        for(final java.util.Map.Entry<Integer, float[]> entry : sums.entrySet()) {
            final float x = entry.getValue()[0] / entry.getValue()[2];
            final float y = entry.getValue()[1] / entry.getValue()[2];
            float dx = x - centreX;
            float dy = y - centreY;
            final float length = (float)Math.hypot(dx, dy);
            if(length > 0.001f) {
                dx /= length;
                dy /= length;
            } else {
                dx = 0.0f;
                dy = -1.0f;
            }
            exits[n * 4] = x;
            exits[n * 4 + 1] = y;
            exits[n * 4 + 2] = dx;
            exits[n * 4 + 3] = dy;

            // Bits 22-31 = destination cut; name it only when it leads to another area and that area is certain
            final int destination = entry.getKey() >>> 6;
            final int area = RetailSubmap.areaOfCut(destination);
            if(destination < 2) { // cuts 0 and 1 leave to the world map (SMap.mapTransition)
                names[n++] = "World map";
                continue;
            }
            names[n] = retail != null && currentArea > 0 && retail.isAreaConfirmed(destination) && area > 0 && area < submapNames_8011c108.length && area != currentArea && !submapNames_8011c108[area].isEmpty()
                ? submapNames_8011c108[area] : null;
            n++;
        }
        snapshot.exits = exits;
        snapshot.exitNames = names;
    }

    /**
     * Lays the background picture onto the floor: every walkable triangle is projected the way the game projects its
     * triangle indicators (GTE with the collision model's local-to-screen matrix), and the picture's offset is taken
     * off, which gives the picture pixel under each floor point. Big triangles are split so the picture doesn't warp.
     */
    private void updateGround(final RetailSubmap retail, final CollisionGeometry geometry) {
        final int[] picture = retail.getMapPicture();
        final Rect4i rect = retail.getBackgroundRect();
        if(picture == null || rect == null || rect.w <= 0 || rect.h <= 0 || picture.length < rect.w * rect.h) {
            this.groundPicture = null;
            this.groundSource = null;
            return;
        }
        if(picture != this.groundSource) {
            this.groundSource = picture;
            this.groundPicture = android.graphics.Bitmap.createBitmap(picture, rect.w, rect.h, android.graphics.Bitmap.Config.ARGB_8888);
            this.groundGeometry = null;
        }

        GsGetLws(geometry.dobj2Ptr_20.coord2_04, this.groundLw, this.groundLs);
        this.groundOffsetX = retail.getBackgroundScreenX();
        this.groundOffsetY = retail.getBackgroundScreenY();

        PushMatrix();
        try {
            GTE.setTransforms(this.groundLs);

            // Rebuild only when the picture moved against the floor (scrolling, camera change) or the floor changed
            GTE.perspectiveTransform(0.0f, 0.0f, 0.0f);
            final float ax = GTE.getScreenX(2) - this.groundOffsetX;
            final float ay = GTE.getScreenY(2) - this.groundOffsetY;
            GTE.perspectiveTransform(1000.0f, 0.0f, 1000.0f);
            final float bx = GTE.getScreenX(2) - this.groundOffsetX;
            final float by = GTE.getScreenY(2) - this.groundOffsetY;
            final float[] key = {ax, ay, bx, by, rect.w, rect.h};
            boolean same = geometry == this.groundGeometry && geometry.primitiveCount_0c == this.groundPrimitiveCount;
            for(int i = 0; same && i < key.length; i++) {
                same = Math.abs(key[i] - this.groundKey[i]) < 0.25f;
            }
            if(same) {
                return;
            }
            System.arraycopy(key, 0, this.groundKey, 0, key.length);
            this.groundGeometry = geometry;
            this.groundPrimitiveCount = geometry.primitiveCount_0c;

            this.meshCount = 0;
            final Vector3f[] v = new Vector3f[4];
            for(int i = 0; i < geometry.primitiveCount_0c; i++) {
                final CollisionPrimitiveInfo0c info = geometry.primitiveInfo_14[i];
                if(!info.flatEnoughToWalkOn_01 || info.vertexCount_00 < 3) {
                    continue;
                }
                final TmdObjTable1c.Primitive primitive = geometry.getPrimitiveForOffset(info.primitiveOffset_04);
                final int packetOffset = info.primitiveOffset_04 - primitive.offset();
                final int packetIndex = packetOffset / (primitive.width() + 4);
                final int remainder = packetOffset % (primitive.width() + 4);
                final byte[] packet = primitive.data()[packetIndex];
                final int count = Math.min(4, info.vertexCount_00);
                for(int k = 0; k < count; k++) {
                    v[k] = geometry.verts_04[IoHelper.readUShort(packet, remainder + 2 + k * 2)];
                }
                this.groundTriangle(v[0], v[1], v[2], 0);
                if(count == 4) {
                    this.groundTriangle(v[1], v[3], v[2], 0); // strip order
                }
            }
        } finally {
            PopMatrix();
        }

        this.groundVerts = java.util.Arrays.copyOf(this.meshVerts, this.meshCount);
        this.groundTexs = java.util.Arrays.copyOf(this.meshTexs, this.meshCount);
        Log.i(TAG, "Ground picture " + rect.w + "x" + rect.h + ", " + this.meshCount / 6 + " triangles");
    }

    private final float[] groundProjected = new float[9];

    /** @return false when a point lies behind the camera */
    private boolean projectGround(final Vector3f a, final Vector3f b, final Vector3f c, final float[] out) {
        final Vector3f[] points = {a, b, c};
        for(int k = 0; k < 3; k++) {
            GTE.perspectiveTransform(points[k]);
            if(GTE.getScreenZ(3) <= 0.0f) {
                return false;
            }
            out[k * 3] = GTE.getScreenX(2) - this.groundOffsetX;
            out[k * 3 + 1] = GTE.getScreenY(2) - this.groundOffsetY;
        }
        return true;
    }

    private void groundTriangle(final Vector3f a, final Vector3f b, final Vector3f c, final int depth) {
        final float[] p = this.groundProjected;
        if(!this.projectGround(a, b, c, p)) {
            return;
        }
        final float edge = (float)Math.max(Math.max(Math.hypot(p[0] - p[3], p[1] - p[4]), Math.hypot(p[3] - p[6], p[4] - p[7])),
            Math.hypot(p[6] - p[0], p[7] - p[1]));
        if(depth < GROUND_MAX_DEPTH && edge > GROUND_MAX_EDGE) {
            final Vector3f ab = new Vector3f(a).add(b).mul(0.5f);
            final Vector3f bc = new Vector3f(b).add(c).mul(0.5f);
            final Vector3f ca = new Vector3f(c).add(a).mul(0.5f);
            this.groundTriangle(a, ab, ca, depth + 1);
            this.groundTriangle(ab, b, bc, depth + 1);
            this.groundTriangle(ca, bc, c, depth + 1);
            this.groundTriangle(ab, bc, ca, depth + 1);
            return;
        }
        if(this.meshCount + 6 > GROUND_MAX_FLOATS) {
            return;
        }
        if(this.meshCount + 6 > this.meshVerts.length) {
            this.meshVerts = java.util.Arrays.copyOf(this.meshVerts, this.meshVerts.length * 2);
            this.meshTexs = java.util.Arrays.copyOf(this.meshTexs, this.meshTexs.length * 2);
        }
        final Vector3f[] points = {a, b, c};
        for(int k = 0; k < 3; k++) {
            points[k].mul(this.groundLw, this.groundWorld).add(this.groundLw.transfer);
            this.meshVerts[this.meshCount] = this.mapX(this.groundWorld.x, this.groundWorld.z);
            this.meshVerts[this.meshCount + 1] = this.mapY(this.groundWorld.x, this.groundWorld.z);
            this.meshTexs[this.meshCount] = p[k * 3];
            this.meshTexs[this.meshCount + 1] = p[k * 3 + 1];
            this.meshCount += 2;
        }
    }

    private boolean isChestObject(final int objectIndex) {
        for(final Chest chest : this.chests) {
            if(chest.objectIndex == objectIndex) {
                return true;
            }
        }
        return false;
    }

    private void scanScripts(final Submap submap) {
        final List<Chest> foundChests = new ArrayList<>();
        final java.util.Map<Integer, Stardust> foundStardust = new java.util.LinkedHashMap<>();
        for(int i = 0; i < submap.objects.size(); i++) {
            final SubmapObject object = submap.objects.get(i);
            if(object.script == null) {
                continue;
            }
            final int[] words = words(object.script);
            final int[] chest = chestInfo(words);
            if(chest != null) {
                foundChests.add(new Chest(i, chest[1], contentsName(chest[0])));
            }
            readStardustTable(words, foundStardust);
        }
        if(submap.script != null) {
            readStardustTable(words(submap.script), foundStardust);
        }
        this.chests = foundChests;
        this.stardust = List.copyOf(foundStardust.values());

        // One line per map: lets a device log explain a missing marker
        final StringBuilder log = new StringBuilder("Map markers: ").append(foundChests.size()).append(" chest(s)");
        for(final Chest chest : foundChests) {
            log.append(" [object ").append(chest.objectIndex).append(", flag ").append(chest.flag).append(isChestOpened(chest.flag) ? " opened" : " closed")
                .append(", ").append(chest.contents).append(']');
        }
        log.append(", ").append(foundStardust.size()).append(" Stardust");
        for(final Stardust star : foundStardust.values()) {
            log.append(" [flag ").append(star.flag).append(gameState_800babc8.scriptFlags2_bc.get(star.flag) ? " found" : " open").append(']');
        }
        Log.i(TAG, log.toString());
    }

    /** Name of what scriptGiveChestContents gives for this ID */
    static String contentsName(final int id) {
        try {
            return switch(id) {
                case 0xfb -> "20 Gold";
                case 0xfc -> "50 Gold";
                case 0xfd -> "100 Gold";
                case 0xfe -> "200 Gold";
                default -> {
                    if(id >= 0 && id < 0xc0 && id < LodMod.EQUIPMENT_IDS.length) {
                        yield I18n.translate(REGISTRIES.equipment.getEntry(LodMod.id(LodMod.EQUIPMENT_IDS[id])));
                    }
                    if(id >= 0xc0 && id - 0xc0 < LodMod.ITEM_IDS.length) {
                        yield I18n.translate(REGISTRIES.items.getEntry(LodMod.id(LodMod.ITEM_IDS[id - 0xc0])));
                    }
                    yield "Treasure";
                }
            };
        } catch(final RuntimeException e) {
            return "Treasure";
        }
    }

    private static int scriptCount(final Submap submap) {
        int count = submap.script != null ? 1 : 0;
        final List<SubmapObject> objects = submap.objects;
        for(int i = 0; i < objects.size(); i++) {
            if(objects.get(i).script != null) {
                count++;
            }
        }
        return count;
    }

    private static int[] words(final ScriptFile script) {
        return words(script.data);
    }

    static int[] words(final byte[] data) {
        final int[] words = new int[data.length / 4];
        for(int i = 0; i < words.length; i++) {
            words[i] = data[i * 4] & 0xff | (data[i * 4 + 1] & 0xff) << 8 | (data[i * 4 + 2] & 0xff) << 16 | (data[i * 4 + 3] & 0xff) << 24;
        }
        return words;
    }

    private static final int OP_MOV = 0x208;

    /**
     * Value of a script parameter where it is fixed: immediate, inline word, or a {@code stor[N]} the script filled with
     * a constant {@code mov} earlier (shared chest scripts keep item and flag in stor[21] / stor[20]). -1 if unknown.
     */
    private static int resolve(final int[] words, final int op, final int param) {
        if(param >= words.length) {
            return -1;
        }
        final int value = words[param];
        switch(value >>> 24) {
            case 0:
                return value & 0xffffff;
            case 1:
                return param + 1 < words.length ? words[param + 1] : -1;
            case 2:
                for(int m = op - 1; m >= 0 && m > op - 400; m--) {
                    if(words[m] != OP_MOV || m + 3 >= words.length) {
                        continue;
                    }
                    if(words[m + 1] >>> 24 == 0 && words[m + 2] == value) {
                        return words[m + 1] & 0xffffff;
                    }
                    if(words[m + 1] == 0x01000000 && words[m + 3] == value) {
                        return words[m + 2];
                    }
                }
                return -1;
            default:
                return -1;
        }
    }

    /** Item and chest-opened bit of a treasure chest script ({item, flag}), or null if this is no treasure chest */
    static int[] chestInfo(final int[] words) {
        for(int i = 0; i < words.length - 1; i++) {
            if(words[i] != OP_GIVE_CHEST) {
                continue;
            }
            final int item = resolve(words, i, i + 1);
            for(int j = i; j < Math.min(i + 64, words.length - 2); j++) {
                if(words[j] == OP_SET_FLAG && words[j + 1] == PARAM_VAR127) {
                    final int flag = resolve(words, j, j + 2);
                    if(flag >= 0 && item >= 0) {
                        return new int[] {item, flag};
                    }
                    break;
                }
            }
        }
        return null;
    }

    /**
     * Examine-spot tables of a script that counts Stardust. Retail maps read these tables in several ways (straight
     * into a compare, or through a temporary), so every INLINE_2 table the script points at is tried, and kept only if
     * its rows look like examine spots: x, y, z, radius, flag (or -1), text; the table ends with -1 in the first or last
     * column. Rows with a Stardust flag become markers; a whole-map radius means "somewhere on this map".
     * Checked on all four discs: 46 of the 50 Stardust (the other 4 are given by events).
     */
    static void readStardustTable(final int[] words, final java.util.Map<Integer, Stardust> out) {
        boolean usesStardust = false;
        for(final int word : words) {
            if(word == PARAM_VAR19) {
                usesStardust = true;
                break;
            }
        }
        if(!usesStardust) {
            return;
        }

        final java.util.Set<Integer> bases = new java.util.TreeSet<>();
        for(int k = 0; k < words.length; k++) {
            if(words[k] >>> 24 != 0xa) {
                continue;
            }
            final int offset = (short)words[k];
            for(int j = 1; j <= 3; j++) {
                final int op = k - j;
                if(op < 0) {
                    continue;
                }
                final int opWord = words[op];
                final int paramCount = opWord >>> 8 & 0xff;
                // An op word: small opcode, a sane parameter count, and this parameter inside it
                if((opWord & 0xff) >= 0x80 || paramCount < 1 || paramCount > 10 || j > paramCount + 1) {
                    continue;
                }
                bases.add(op + offset);
            }
        }

        for(final int base : bases) {
            final List<Stardust> rows = new ArrayList<>();
            boolean valid = false;
            for(int row = base, n = 0; row >= 0 && row + 6 <= words.length && n < 200; row += 6, n++) {
                if(words[row] == -1 || words[row + 5] == -1) {
                    valid = n > 0;
                    break;
                }
                final int x = words[row];
                final int y = words[row + 1];
                final int z = words[row + 2];
                final int radius = words[row + 3];
                final int flag = words[row + 4];
                if(Math.abs(x) >= 20000 || Math.abs(y) >= 20000 || Math.abs(z) >= 20000 || radius < 0 || radius > 20000 || flag < -1 || flag >= 0x10000) {
                    break;
                }
                if(flag >= STARDUST_FLAG_MIN && flag <= STARDUST_FLAG_MAX) {
                    rows.add(new Stardust(x, y, z, flag, radius >= WHOLE_MAP_RADIUS));
                }
            }
            if(valid) {
                for(final Stardust star : rows) {
                    out.putIfAbsent(star.flag, star);
                }
            }
        }
    }

    // ---------------------------------------------------------------- world map

    private MapSnapshot sampleWorld(final WMap wmap) {
        this.cachedSubmap = null;
        if(!this.updateCameraAxes()) {
            return MapSnapshot.EMPTY;
        }

        final int count = Math.min(wmap.mapState_800c6798.locationCount_08, locations_800f0e34.length);
        final boolean[] shown = new boolean[count];
        for(int i = 0; i < count; i++) {
            shown[i] = wmap.isLocationShown(i);
        }

        if(wmap.mapState_800c6798.continent_00 != this.cachedContinent || this.cachedShown == null || !java.util.Arrays.equals(shown, this.cachedShown) ||
            axesMoved(this.cachedWorldRightX, this.cachedWorldRightZ, this.rightX, this.rightZ)) {
            this.buildWorld(shown);
            this.cachedContinent = wmap.mapState_800c6798.continent_00;
            this.cachedShown = shown;
            this.cachedWorldRightX = this.rightX;
            this.cachedWorldRightZ = this.rightZ;
        }

        final Vector3f pos = wmap.getPlayerPosition();
        final float px = this.mapX(pos.x, pos.z);
        final float py = this.mapY(pos.x, pos.z);
        final float[] b = this.worldBounds;

        final int[] chestsLeft = new int[this.worldAreas.length];
        final int[] stardustLeft = new int[this.worldAreas.length];
        for(int i = 0; i < this.worldAreas.length; i++) {
            final int[] left = AreaTreasure.remaining(this.worldAreas[i]);
            chestsLeft[i] = left != null ? left[0] : -1;
            stardustLeft[i] = left != null ? left[1] : -1;
        }
        // The continent is set a moment after the world map starts loading
        final int continent = wmap.mapState_800c6798.continent_00 != null ? wmap.mapState_800c6798.continent_00.continentNum : -1;
        final String title = continent >= 0 && continent < worldMapNames_8011c1ec.length ? worldMapNames_8011c1ec[continent] : null;

        final MapSnapshot snapshot = new MapSnapshot(MapSnapshot.Kind.WORLD, new float[0][], new byte[0], this.worldLines, this.worldPoints, this.worldNames,
            px, py, 0.0f, true, new float[0], new byte[0], new String[0],
            Math.min(b[0], px), Math.min(b[1], py), Math.max(b[2], px), Math.max(b[3], py));
        snapshot.pointServices = this.worldServices;
        snapshot.pointChests = chestsLeft;
        snapshot.pointStardust = stardustLeft;
        snapshot.title = title;
        return snapshot;
    }

    private void buildWorld(final boolean[] shown) {
        final List<float[]> lines = new ArrayList<>();
        final List<Float> points = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        final List<Integer> services = new ArrayList<>();
        final List<Integer> areas = new ArrayList<>();
        final boolean[] pathDone = new boolean[pathDotPosArr_800f591c.length];
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;

        for(int i = 0; i < shown.length; i++) {
            if(!shown[i]) {
                continue;
            }
            final Location14 location = locations_800f0e34[i];
            final DirectionalPathSegmentData08 directional = directionalPathSegmentData_800f2248[location.directionalPathIndex_00];
            final int indexAndDirection = directional.pathSegmentIndexAndDirection_00;
            final int pathIndex = Math.abs(indexAndDirection) - 1;
            if(pathIndex < 0 || pathIndex >= pathDotPosArr_800f591c.length) {
                continue;
            }
            final Vector3f[] dots = pathDotPosArr_800f591c[pathIndex];
            final int dotCount = Math.min(dots.length, Math.max(0, pathSegmentLengths_800f5810[pathIndex]));
            if(dotCount == 0) {
                continue;
            }

            if(!pathDone[pathIndex]) {
                pathDone[pathIndex] = true;
                final float[] line = new float[dotCount * 2];
                for(int d = 0; d < dotCount; d++) {
                    line[d * 2] = this.mapX(dots[d].x, dots[d].z);
                    line[d * 2 + 1] = this.mapY(dots[d].x, dots[d].z);
                    minX = Math.min(minX, line[d * 2]);
                    minY = Math.min(minY, line[d * 2 + 1]);
                    maxX = Math.max(maxX, line[d * 2]);
                    maxY = Math.max(maxY, line[d * 2 + 1]);
                }
                lines.add(line);
            }

            final Vector3f at = indexAndDirection > 0 ? dots[0] : dots[dotCount - 1];
            points.add(this.mapX(at.x, at.z));
            points.add(this.mapY(at.x, at.z));
            final int place = location.placeIndex_02;
            final boolean validPlace = place >= 0 && place < places_800f0234.length;
            names.add(validPlace && places_800f0234[place].name_00 != null ? places_800f0234[place].name_00.replace('\n', ' ').replaceAll(" +", " ").trim() : null);
            services.add(validPlace ? places_800f0234[place].servicesFlag_05 : 0);
            areas.add(RetailSubmap.areaOfCut(location.submapCutTo_08));
        }

        this.worldLines = lines.toArray(new float[0][]);
        this.worldPoints = new float[points.size()];
        for(int i = 0; i < this.worldPoints.length; i++) {
            this.worldPoints[i] = points.get(i);
        }
        this.worldNames = names.toArray(new String[0]);
        this.worldServices = services.stream().mapToInt(Integer::intValue).toArray();
        this.worldAreas = areas.stream().mapToInt(Integer::intValue).toArray();
        this.worldBounds = minX <= maxX ? new float[] {minX, minY, maxX, maxY} : new float[] {-1, -1, 1, 1};
    }
}
