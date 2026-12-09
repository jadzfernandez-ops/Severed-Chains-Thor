package legend.severedchains.android.second;

import android.util.Log;
import legend.core.IoHelper;
import legend.core.gte.MV;
import legend.core.platform.MapMarkers;
import legend.game.scripting.ScriptFile;
import legend.game.scripting.ScriptState;
import legend.game.submap.CollisionGeometry;
import legend.game.submap.CollisionPrimitiveInfo0c;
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
import static legend.game.Graphics.GsGetLws;
import static legend.game.Graphics.worldToScreenMatrix_800c3548;
import static legend.game.Scus94491BpeSegment_800b.gameState_800babc8;
import static legend.game.wmap.WmapStatics.directionalPathSegmentData_800f2248;
import static legend.game.wmap.WmapStatics.locations_800f0e34;
import static legend.game.wmap.WmapStatics.pathDotPosArr_800f591c;
import static legend.game.wmap.WmapStatics.pathSegmentLengths_800f5810;
import static legend.game.wmap.WmapStatics.places_800f0234;

/**
 * Reads the field (submap) or world map state on the game thread and turns it into a {@link MapSnapshot}.
 *
 * <p>Pickup markers come from the submap's own scripts, as found in the retail data:
 * <ul>
 *   <li>Chest: a submap object whose script calls {@code scriptGiveChestContents} (function 864) and then sets its
 *   opened bit with {@code scriptSetFlag var[127], bit, 1} (var 127 = {@code chestFlags_1c4}).</li>
 *   <li>Stardust: the player script's examine-spot table (rows x, y, z, radius, flag, text; ends with text -1). The
 *   script treats rows with flag 451..500 as Stardust and marks them found in {@code scriptFlags2_bc}.</li>
 * </ul>
 */
final class MapSampler {
    private static final int OP_GIVE_CHEST = 0x03600238;   // call 864, 2 params
    private static final int OP_SET_FLAG = 0x00090338;     // call 9, 3 params
    private static final int PARAM_VAR127 = 0x0500007f;     // var[127]
    private static final int PARAM_VAR19 = 0x05000013;      // var[19] = Stardust count
    private static final int OP_JMP_CMP_GT = (4 << 16) | (3 << 8) | 65;
    private static final int STARDUST_FLAG_MIN = 0x1c3;
    private static final int STARDUST_FLAG_MAX = 0x1f4;

    private static final String TAG = "SecondScreenMap";
    private static final int OP_GIVE_CHEST_ITEM_INLINE = 0x01000000;

    private record Chest(int objectIndex, int flag, String contents) { }
    private record Stardust(float x, float y, float z, int flag) { }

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
                    markerXY[count * 2] = this.mapX(star.x, star.z);
                    markerXY[count * 2 + 1] = this.mapY(star.x, star.z);
                    markerLabels[count] = "Stardust";
                    markerTypes[count++] = MapSnapshot.MARKER_STARDUST;
                }
            }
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
            minX = Math.min(minX, markers[i * 2]);
            maxX = Math.max(maxX, markers[i * 2]);
            minY = Math.min(minY, markers[i * 2 + 1]);
            maxY = Math.max(maxY, markers[i * 2 + 1]);
        }
        return new MapSnapshot(MapSnapshot.Kind.FIELD, this.fieldPolygons, types, new float[0][], new float[0], new String[0],
            px, py, angle, playerVisible, markers, markerKinds, labels, minX, minY, maxX, maxY);
    }

    private static boolean isChestOpened(final int flag) {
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

    private void scanScripts(final Submap submap) {
        final List<Chest> foundChests = new ArrayList<>();
        final List<Stardust> foundStardust = new ArrayList<>();
        for(int i = 0; i < submap.objects.size(); i++) {
            final SubmapObject object = submap.objects.get(i);
            if(object.script == null) {
                continue;
            }
            final int[] words = words(object.script);
            final int flag = chestFlag(words);
            if(flag >= 0) {
                foundChests.add(new Chest(i, flag, contentsName(chestItem(words))));
            }
            readStardustTable(words, foundStardust);
        }
        if(submap.script != null) {
            readStardustTable(words(submap.script), foundStardust);
        }
        this.chests = foundChests;
        this.stardust = foundStardust;

        // One line per map: lets a device log explain a missing marker
        final StringBuilder log = new StringBuilder("Map markers: ").append(foundChests.size()).append(" chest(s)");
        for(final Chest chest : foundChests) {
            log.append(" [object ").append(chest.objectIndex).append(", flag ").append(chest.flag).append(isChestOpened(chest.flag) ? " opened" : " closed")
                .append(", ").append(chest.contents).append(']');
        }
        log.append(", ").append(foundStardust.size()).append(" Stardust");
        for(final Stardust star : foundStardust) {
            log.append(" [flag ").append(star.flag).append(gameState_800babc8.scriptFlags2_bc.get(star.flag) ? " found" : " open").append(']');
        }
        Log.i(TAG, log.toString());
    }

    /** The item ID given right after the give-chest call: immediate, or inline in the next word */
    private static int chestItem(final int[] words) {
        for(int i = 0; i < words.length - 2; i++) {
            if(words[i] == OP_GIVE_CHEST) {
                final int param = words[i + 1];
                if(param >>> 24 == 0) {
                    return param & 0xffffff;
                }
                if((param & 0xff000000) == OP_GIVE_CHEST_ITEM_INLINE) {
                    return words[i + 2];
                }
                return -1;
            }
        }
        return -1;
    }

    /** Name of what scriptGiveChestContents gives for this ID */
    private static String contentsName(final int id) {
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
        final byte[] data = script.data;
        final int[] words = new int[data.length / 4];
        for(int i = 0; i < words.length; i++) {
            words[i] = data[i * 4] & 0xff | (data[i * 4 + 1] & 0xff) << 8 | (data[i * 4 + 2] & 0xff) << 16 | (data[i * 4 + 3] & 0xff) << 24;
        }
        return words;
    }

    private static int immediate(final int param) {
        return param >>> 24 == 0 ? param & 0xffffff : -1;
    }

    /** The chest-opened bit set right after giving the chest contents, or -1 if this is no treasure chest */
    private static int chestFlag(final int[] words) {
        for(int i = 0; i < words.length; i++) {
            if(words[i] != OP_GIVE_CHEST) {
                continue;
            }
            for(int j = i; j < Math.min(i + 24, words.length - 2); j++) {
                if(words[j] == OP_SET_FLAG && words[j + 1] == PARAM_VAR127) {
                    final int flag = immediate(words[j + 2]);
                    if(flag >= 0) {
                        return flag;
                    }
                }
            }
        }
        return -1;
    }

    private static void readStardustTable(final int[] words, final List<Stardust> out) {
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

        for(int i = 0; i < words.length - 3; i++) {
            if(words[i] != OP_JMP_CMP_GT) {
                continue;
            }
            final int tableParam;
            if(words[i + 1] == STARDUST_FLAG_MIN) {
                tableParam = words[i + 2];
            } else if(words[i + 1] >>> 24 == 1 && words[i + 2] == STARDUST_FLAG_MIN) {
                tableParam = words[i + 3];
            } else {
                continue;
            }
            if(tableParam >>> 24 != 0xa) {
                continue;
            }

            // INLINE_2: op start + signed 16-bit word offset (+ a storage index the loop advances by 6 per row)
            int row = i + (short)tableParam;
            for(int n = 0; n < 200 && row >= 0 && row + 6 <= words.length && words[row + 5] != -1; n++, row += 6) {
                final int flag = words[row + 4];
                if(flag >= STARDUST_FLAG_MIN && flag <= STARDUST_FLAG_MAX) {
                    out.add(new Stardust(words[row], words[row + 1], words[row + 2], flag));
                }
            }
            return;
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
        return new MapSnapshot(MapSnapshot.Kind.WORLD, new float[0][], new byte[0], this.worldLines, this.worldPoints, this.worldNames,
            px, py, 0.0f, true, new float[0], new byte[0], new String[0],
            Math.min(b[0], px), Math.min(b[1], py), Math.max(b[2], px), Math.max(b[3], py));
    }

    private void buildWorld(final boolean[] shown) {
        final List<float[]> lines = new ArrayList<>();
        final List<Float> points = new ArrayList<>();
        final List<String> names = new ArrayList<>();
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
            names.add(place >= 0 && place < places_800f0234.length ? places_800f0234[place].name_00 : null);
        }

        this.worldLines = lines.toArray(new float[0][]);
        this.worldPoints = new float[points.size()];
        for(int i = 0; i < this.worldPoints.length; i++) {
            this.worldPoints[i] = points.get(i);
        }
        this.worldNames = names.toArray(new String[0]);
        this.worldBounds = minX <= maxX ? new float[] {minX, minY, maxX, maxY} : new float[] {-1, -1, 1, 1};
    }
}
