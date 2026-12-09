package legend.severedchains.android.second;

/**
 * One picture's worth of map data for the second screen, already in map coordinates: x to the right, y down, with
 * "up" being the direction the game camera looks. Immutable; built on the game thread, drawn on the UI thread.
 */
public final class MapSnapshot {
    public enum Kind { NONE, FIELD, WORLD }

    public static final byte POLY_FLOOR = 0;
    public static final byte POLY_BLOCKED = 1;
    public static final byte POLY_EXIT = 2;
    public static final byte POLY_SHOP = 3;

    public static final byte MARKER_CHEST = 0;
    public static final byte MARKER_STARDUST = 1;

    public static final MapSnapshot EMPTY = new MapSnapshot(Kind.NONE, new float[0][], new byte[0], new float[0][], new float[0], new String[0],
        0, 0, 0, false, new float[0], new byte[0], new String[0], 0, 0, 1, 1);

    public final Kind kind;
    /** Field: walk-mesh polygons as x0, y0, x1, y1, ... */
    public final float[][] polygons;
    public final byte[] polygonTypes;
    /** World map: paths as polylines x0, y0, x1, y1, ... */
    public final float[][] lines;
    /** World map: location dots x, y pairs and their names (may be null) */
    public final float[] points;
    public final String[] pointNames;
    public final float playerX;
    public final float playerY;
    /** Facing in radians, 0 = up, clockwise */
    public final float playerAngle;
    public final boolean playerVisible;
    public final float[] markers;
    public final byte[] markerTypes;
    /** What each marker gives (item name, or "Stardust"); the legend lists them with the marker's number */
    public final String[] markerLabels;
    /** World map, per point: services bits (save point, inn, clinic, weapon shop, item shop), chests and Stardust left (-1 = unknown yet) */
    public int[] pointServices = new int[0];
    public int[] pointChests = new int[0];
    public int[] pointStardust = new int[0];
    /** World map: the continent's name */
    public String title;
    /** Field only: the background picture and a mesh of the walkable floor (map coords + picture pixel coords), or null */
    public android.graphics.Bitmap ground;
    public float[] groundVerts = new float[0];
    public float[] groundTexs = new float[0];
    /** Field only: one exit per destination (x, y, direction x, direction y) and its area name (null = same area) */
    public float[] exits = new float[0];
    /** Field only: the save point (x, y), or null; other characters standing in the field (x, y pairs) */
    public float[] savePoint;
    public float[] people = new float[0];
    public String[] exitNames = new String[0];
    public final float minX;
    public final float minY;
    public final float maxX;
    public final float maxY;

    public MapSnapshot(final Kind kind, final float[][] polygons, final byte[] polygonTypes, final float[][] lines, final float[] points,
                       final String[] pointNames, final float playerX, final float playerY, final float playerAngle, final boolean playerVisible,
                       final float[] markers, final byte[] markerTypes, final String[] markerLabels, final float minX, final float minY, final float maxX, final float maxY) {
        this.kind = kind;
        this.polygons = polygons;
        this.polygonTypes = polygonTypes;
        this.lines = lines;
        this.points = points;
        this.pointNames = pointNames;
        this.playerX = playerX;
        this.playerY = playerY;
        this.playerAngle = playerAngle;
        this.playerVisible = playerVisible;
        this.markers = markers;
        this.markerTypes = markerTypes;
        this.markerLabels = markerLabels;
        this.minX = minX;
        this.minY = minY;
        this.maxX = maxX;
        this.maxY = maxY;
    }
}
