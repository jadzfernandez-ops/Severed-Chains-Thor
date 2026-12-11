package legend.core.gpu;

import legend.core.MathHelper;
import legend.core.renderer.Texture;
import legend.core.renderer.TextureDataFormat;
import legend.core.renderer.TextureDataType;
import legend.core.renderer.TextureInternalFormat;
import legend.game.tim.Tim;
import legend.game.unpacker.FileData;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Sharper stand-ins for scenery textures in VRAM (battle arenas, world map ground): HD copies the owner made from their
 * own discs with an upscaler, keyed by a fingerprint of the original image and palette. The 3D shaders read the copy
 * instead of the PS1 texel where an image registered here still sits unchanged in VRAM; everything else, and any part
 * the game later writes over, stays original.
 *
 * <p>Registration runs on loading threads, {@link #upload} and {@link #bind} on the render thread.</p>
 */
public final class HdVram {
  private static final Logger LOGGER = LogManager.getFormatterLogger(HdVram.class);

  /** A picture from the pack, or one to put in a dump; RGBA as {@code 0xAABBGGRR} ints like the game's textures */
  public record Picture(int width, int height, int[] rgba) { }

  /** Where pictures come from and go to (Android: app storage). Null: the feature is off on this platform. */
  public interface Pictures {
    /** The HD copy for this key if one exists and its size is a whole multiple of {@code width x height} */
    Picture find(String key, int width, int height);
    /** Whether HD copies should be used now (option) */
    boolean enabled();
    /** Whether the pack holds a picture for this key, without reading it */
    default boolean has(final String key) {
      return true;
    }
  }

  public static volatile Pictures pictures;

  public static final int CELL = 16;
  private static final int CELLS_X = 1024 / CELL;
  private static final int CELLS_Y = 512 / CELL;
  private static final int MAX_IMAGES = 64;
  private static final int MAX_ENTRIES = 448;
  private static final int TABLE_W = 8;
  private static final int ATLAS = 4096;
  /** Images with more palettes than this load a palette's picture only once something is built to draw with it */
  private static final int LAZY_PALETTES = 16;
  /** The shaders look at this many palettes per image */
  private static final int MAX_IMAGE_ENTRIES = 32;

  private record Entry(int clutX, int clutY, int[] clut, int x, int y, int w, int h) { }
  /** An image with many palettes (the battle HUD sheet: 93), whose pictures are loaded per palette on demand */
  private record Lazy(int vx, int vy, int vw, int vh, int bpp, int pixelW, List<Palette> palettes, List<String> keys, boolean[] loaded) { }
  private static final List<Lazy> lazy = new ArrayList<>();
  private static volatile int lazyCount;
  /** Palette positions (y * 1024 + x) that some mesh or GPU command was built to draw with */
  private static final boolean[] wanted = new boolean[1024 * 512];
  private record Image(int vx, int vy, int vw, int vh, int bpp, int pixelW, int pixelH, List<Entry> entries, List<Pending> parts) { }
  private record Pending(Entry entry, Picture picture) { }

  private static final Object LOCK = new Object();
  /** Index into {@link #images} + 1 per 16x16 VRAM cell, 0 = original */
  private static final int[] cells = new int[CELLS_X * CELLS_Y];
  private static final List<Image> images = new ArrayList<>();
  private static final List<Pending> pending = new ArrayList<>();
  private static int entryCount;
  private static int shelfX;
  private static int shelfY;
  private static int shelfH;
  private static boolean dirty;
  private static volatile boolean any;

  private static Texture cellTexture;
  private static Texture tableTexture;
  private static Texture clutTexture;
  private static Texture atlasTexture;

  private HdVram() { }

  /** Whether HD pictures are in VRAM and on the GPU; draws check this before they turn the lookup on */
  public static boolean ready() {
    return any && atlasTexture != null && cellTexture != null;
  }

  /** The game wrote this VRAM area: HD copies of what was there no longer apply to it */
  public static void written(final int x, final int y, final int w, final int h) {
    if(!any || w <= 0 || h <= 0) {
      return;
    }
    synchronized(LOCK) {
      final int cx0 = Math.max(0, x / CELL);
      final int cy0 = Math.max(0, y / CELL);
      final int cx1 = Math.min(CELLS_X - 1, (x + w - 1) / CELL);
      final int cy1 = Math.min(CELLS_Y - 1, (y + h - 1) / CELL);
      for(int cy = cy0; cy <= cy1; cy++) {
        for(int cx = cx0; cx <= cx1; cx++) {
          final int owner = cells[cy * CELLS_X + cx];
          if(owner == 0) {
            continue;
          }
          // Only when the write touches the image itself (a palette row in the same cell leaves it alone)
          final Image image = images.get(owner - 1);
          if(x < image.vx + image.vw && x + w > image.vx && y < image.vy + image.vh && y + h > image.vy) {
            cells[cy * CELLS_X + cx] = 0;
            dirty = true;
          }
        }
      }
    }
  }

  /** The fingerprint name of an image with one of its palettes, as the dump and pack files are named */
  public static String key(final long imageHash, final long paletteHash, final Bpp bpp) {
    return "%016x-%016x-%d".formatted(imageHash, paletteHash, bpp == Bpp.BITS_4 ? 4 : bpp == Bpp.BITS_8 ? 8 : 16);
  }

  /** FNV-1a 64 over the 16-bit words */
  public static long hash(final int[] words) {
    long h = 0xcbf29ce484222325L;
    for(final int word : words) {
      h ^= word & 0xff;
      h *= 0x100000001b3L;
      h ^= word >>> 8 & 0xff;
      h *= 0x100000001b3L;
    }
    return h;
  }

  public static int[] words(final FileData data, final int count) {
    final int[] out = new int[count];
    for(int i = 0; i < count && i * 2 + 1 < data.size(); i++) {
      out[i] = data.readUShort(i * 2);
    }
    return out;
  }

  /** One palette of a TIM: where it sits in VRAM and its 16 or 256 colours */
  public record Palette(int x, int y, int[] colours) { }

  /** The palettes of a TIM laid out at {@code clutRect}: rows of 16 (4-bit) or 256 (8-bit) colours */
  public static List<Palette> palettes(final Bpp bpp, final Rect4i clutRect, final int[] clutWords) {
    final List<Palette> out = new ArrayList<>();
    if(bpp != Bpp.BITS_4 && bpp != Bpp.BITS_8) {
      return out;
    }
    final int size = bpp == Bpp.BITS_4 ? 16 : 256;
    for(int row = 0; row < clutRect.h; row++) {
      for(int col = 0; col + size <= clutRect.w; col += size) {
        final int start = row * clutRect.w + col;
        if(start + size > clutWords.length) {
          continue;
        }
        out.add(new Palette(clutRect.x + col, clutRect.y + row, Arrays.copyOfRange(clutWords, start, start + size)));
      }
    }
    return out;
  }

  /** The image decoded with one palette (or none for 15-bit), RGBA with colour 0 transparent like the game draws it */
  public static int[] decode(final Bpp bpp, final int vramWidth, final int height, final int[] imageWords, final int[] palette) {
    final int perWord = bpp.widthDivisor;
    final int width = vramWidth * perWord;
    final int[] out = new int[width * height];
    for(int y = 0; y < height; y++) {
      for(int x = 0; x < width; x++) {
        final int word = imageWords[y * vramWidth + x / perWord];
        final int colour;
        if(bpp == Bpp.BITS_15) {
          colour = word;
        } else {
          final int index = word >>> ((x & bpp.widthMask) << bpp.indexShift) & bpp.indexMask;
          colour = palette[index];
        }
        out[y * width + x] = colour == 0 ? 0 : 0xff00_0000 | MathHelper.colour15To24(colour) & 0xff_ffff;
      }
    }
    return out;
  }

  /** The pack name of a battle sky (MCQ): FNV-1a 64 of its image data */
  public static String skyKey(final legend.game.types.McqHeader mcq) {
    return "%016x-sky".formatted(hash(words(mcq.imageData, mcq.vramWidth_08 * mcq.vramHeight_0a)));
  }

  /**
   * A battle sky (MCQ) as one picture, screenWidth x screenHeight, decoded from the file the way McqBuilder lays out its 16x16
   * tiles (4-bit, one palette row per tile). RGBA with colour 0 transparent. The MCQ is uploaded at a multiple of 64, so the
   * texture page arithmetic works the same with the file's own coordinates. Null if it does not fit.
   */
  public static int[] decodeSky(final legend.game.types.McqHeader mcq) {
    final int vw = mcq.vramWidth_08;
    final int vh = mcq.vramHeight_0a;
    final int width = mcq.screenWidth_14;
    final int height = mcq.screenHeight_16;
    if(vw <= 0 || vh <= 0 || width < 16 || height < 16) {
      return null;
    }
    final int[] vram = words(mcq.imageData, vw * vh);
    final int[] out = new int[width * height];

    int clutX = mcq.clutX_0c;
    int clutY = mcq.clutY_0e;
    int u = mcq.u_10;
    int v = mcq.v_12;
    int vramX = u & 0x3c0;
    final int vramY = v & 0x100;
    u = u * 4 & 0xfc;

    for(int chunkX = 0; chunkX < width; chunkX += 16) {
      for(int chunkY = 0; chunkY < height; chunkY += 16) {
        for(int py = 0; py < 16 && chunkY + py < height; py++) {
          final int ty = vramY + (v + py & 0xff);
          for(int px = 0; px < 16 && chunkX + px < width; px++) {
            final int tu = u + px;
            final int tx = vramX + (tu >> 2);
            if(tx >= vw || ty >= vh) {
              return null;
            }
            final int index = vram[ty * vw + tx] >>> ((tu & 3) << 2) & 0xf;
            final int cx = clutX + index;
            if(cx >= vw || clutY >= vh) {
              return null;
            }
            final int colour = vram[clutY * vw + cx];
            out[(chunkY + py) * width + chunkX + px] = colour == 0 ? 0 : 0xff00_0000 | MathHelper.colour15To24(colour) & 0xff_ffff;
          }
        }

        v = v + 16 & 0xf0;
        if(v == 0) {
          u = u + 16 & 0xfc;
          if(u == 0) {
            vramX += 64;
          }
        }
        clutY = clutY + 1 & 0xff;
        if(clutY == 0) {
          clutX += 16;
        }
        clutY |= vramY;
      }
    }
    return out;
  }

  /** The HD copy of a battle sky as a texture, or null when the pack has none (or HD is off) */
  public static Texture skyTexture(final legend.game.types.McqHeader mcq) {
    final Pictures source = pictures;
    if(source == null || !source.enabled()) {
      return null;
    }
    try {
      final Picture picture = source.find(skyKey(mcq), mcq.screenWidth_14, mcq.screenHeight_16);
      if(picture == null) {
        return null;
      }
      final Texture texture = Texture.create("Battle sky (HD)", builder -> {
        builder.data(legend.core.DirectBuffers.ints(picture.width() * picture.height()), picture.width(), picture.height());
        builder.internalFormat(TextureInternalFormat.RGBA_8);
        builder.dataFormat(TextureDataFormat.RGBA);
        builder.dataType(TextureDataType.UBYTE);
      });
      texture.data(0, 0, picture.width(), picture.height(), TextureDataType.UBYTE, picture.rgba());
      LOGGER.info("HD battle sky %s (%dx%d)", skyKey(mcq), picture.width(), picture.height());
      return texture;
    } catch(final RuntimeException e) {
      LOGGER.warn("HD battle sky failed", e);
      return null;
    }
  }

  /** A TIM the game just put in VRAM at its own place: use HD copies of it where the pack has them */
  public static void registerTim(final Tim tim) {
    registerTim(tim, 0);
  }

  /** As {@link #registerTim(Tim)} for a TIM uploaded {@code dx} halfwords away from its own place (image and palette) */
  public static void registerTim(final Tim tim, final int dx) {
    final Pictures source = pictures;
    if(source == null || !source.enabled()) {
      return;
    }
    final Bpp bpp = tim.getBpp();
    if(bpp == Bpp.BITS_24) {
      return;
    }
    final Rect4i rect = tim.getImageRect();
    if(rect.w <= 0 || rect.h <= 0) {
      return;
    }
    final int[] image = words(tim.getImageData(), rect.w * rect.h);
    rect.x += dx;
    final Rect4i clutRect = tim.hasClut() ? tim.getClutRect() : null;
    if(clutRect != null) {
      clutRect.x += dx;
    }
    final List<Palette> palettes = bpp == Bpp.BITS_15 ? List.of(new Palette(-1, -1, new int[0])) :
      clutRect != null ? palettes(bpp, clutRect, words(tim.getClutData(), clutRect.w * clutRect.h)) : List.of();
    registerImage(bpp, rect, image, palettes);
  }

  /**
   * An image the game put in VRAM at {@code rect} (halfwords), drawn with these palettes (wherever they sit in VRAM; one
   * empty palette for 15-bit). For images whose palettes come from other files, like the battle HUD sheet.
   */
  public static void registerImage(final Bpp bpp, final Rect4i rect, final int[] image, final List<Palette> palettes) {
    final Pictures source = pictures;
    if(source == null || !source.enabled() || bpp == Bpp.BITS_24) {
      return;
    }
    if(rect.w <= 0 || rect.h <= 0 || rect.x < 0 || rect.y < 0 || rect.x + rect.w > 1024 || rect.y + rect.h > 512) {
      return;
    }
    final long imageHash = hash(image);
    final int pixelW = rect.w * bpp.widthDivisor;
    // Many palettes, or pictures that together would take over a quarter of the atlas (4x: 16 pixels per texel)
    if(bpp != Bpp.BITS_15 && (palettes.size() > LAZY_PALETTES || palettes.size() > 1 && (long)pixelW * rect.h * 16 * palettes.size() > (long)ATLAS * ATLAS / 4)) {
      registerLazy(source, bpp, rect, imageHash, pixelW, palettes);
      return;
    }
    final List<Entry> entries = new ArrayList<>();
    final List<Pending> uploads = new ArrayList<>();

    for(final Palette palette : palettes) {
      final String key = key(imageHash, bpp == Bpp.BITS_15 ? 0 : hash(palette.colours()), bpp);
      final Picture picture;
      try {
        picture = source.find(key, pixelW, rect.h);
      } catch(final RuntimeException e) {
        LOGGER.warn("HD texture %s unreadable", key, e);
        continue;
      }
      if(picture == null) {
        continue;
      }
      final Entry entry = new Entry(palette.x(), palette.y(), palette.colours(), 0, 0, picture.width(), picture.height());
      entries.add(entry);
      uploads.add(new Pending(entry, picture));
    }

    if(entries.isEmpty()) {
      return;
    }

    synchronized(LOCK) {
      final boolean full = images.size() >= MAX_IMAGES || entryCount + entries.size() > MAX_ENTRIES;
      if(full || !place(uploads)) {
        if(!compact(uploads, entries.size())) {
          LOGGER.warn("HD texture at %d,%d does not fit the atlas", rect.x, rect.y);
          return;
        }
        LOGGER.info("HD textures: atlas full, re-packed with %d images still in VRAM", images.size());
      }

      final List<Entry> placed = new ArrayList<>();
      for(final Pending p : uploads) {
        placed.add(p.entry());
      }
      // Drop older images that this one covers, then claim its cells
      final Image created = new Image(rect.x, rect.y, rect.w, rect.h, bpp.ordinal(), pixelW, rect.h, placed, new ArrayList<>(uploads));
      images.add(created);
      entryCount += placed.size();
      final int index = images.size();
      for(int cy = rect.y / CELL; cy <= (rect.y + rect.h - 1) / CELL && cy < CELLS_Y; cy++) {
        for(int cx = rect.x / CELL; cx <= (rect.x + rect.w - 1) / CELL && cx < CELLS_X; cx++) {
          cells[cy * CELLS_X + cx] = index;
        }
      }
      pending.addAll(uploads);
      dirty = true;
      any = true;
    }
    LOGGER.info("HD texture at %d,%d (%dx%d, %s): %d of %d palettes", rect.x, rect.y, pixelW, rect.h, bpp, entries.size(), palettes.size());
  }

  /**
   * An image with many palettes: claim its cells now, but load a palette's picture only when a mesh or GPU command is
   * built to draw with that palette ({@link #wantClut}). All of the HUD sheet's 93 pictures would need over five atlases.
   */
  private static void registerLazy(final Pictures source, final Bpp bpp, final Rect4i rect, final long imageHash, final int pixelW, final List<Palette> palettes) {
    final List<Palette> available = new ArrayList<>();
    final List<String> keys = new ArrayList<>();
    for(final Palette palette : palettes) {
      final String key = key(imageHash, hash(palette.colours()), bpp);
      if(source.has(key)) {
        available.add(palette);
        keys.add(key);
      }
    }
    if(available.isEmpty()) {
      return;
    }

    final Lazy record = new Lazy(rect.x, rect.y, rect.w, rect.h, bpp.ordinal(), pixelW, available, keys, new boolean[available.size()]);
    synchronized(LOCK) {
      if(images.size() >= MAX_IMAGES && !compact(new ArrayList<>(), 0)) {
        LOGGER.warn("HD texture at %d,%d does not fit the atlas", rect.x, rect.y);
        return;
      }
      images.add(new Image(rect.x, rect.y, rect.w, rect.h, bpp.ordinal(), pixelW, rect.h, new ArrayList<>(), new ArrayList<>()));
      final int index = images.size();
      for(int cy = rect.y / CELL; cy <= (rect.y + rect.h - 1) / CELL && cy < CELLS_Y; cy++) {
        for(int cx = rect.x / CELL; cx <= (rect.x + rect.w - 1) / CELL && cx < CELLS_X; cx++) {
          cells[cy * CELLS_X + cx] = index;
        }
      }
      lazy.removeIf(l -> l.vx() == record.vx() && l.vy() == record.vy());
      lazy.add(record);
      lazyCount = lazy.size();
      dirty = true;
      any = true;
    }
    LOGGER.info("HD texture at %d,%d (%dx%d, %s): %d of %d palettes, loaded when drawn", rect.x, rect.y, pixelW, rect.h, bpp, available.size(), palettes.size());

    for(int i = 0; i < available.size(); i++) {
      final Palette palette = available.get(i);
      if(palette.x() >= 0 && palette.y() >= 0 && palette.x() < 1024 && palette.y() < 512 && wanted[palette.y() * 1024 + palette.x()]) {
        loadLazy(record, i);
      }
    }
  }

  /** A mesh or GPU command was built to draw with the palette at {@code x, y}: load lazy pictures that use it */
  public static void wantClut(final int x, final int y) {
    if(x < 0 || y < 0 || x >= 1024 || y >= 512) {
      return;
    }
    final int at = y * 1024 + x;
    if(wanted[at]) {
      return;
    }
    wanted[at] = true;
    if(lazyCount == 0) {
      return;
    }
    final List<Lazy> records;
    synchronized(LOCK) {
      records = new ArrayList<>(lazy);
    }
    for(final Lazy record : records) {
      for(int i = 0; i < record.palettes().size(); i++) {
        final Palette palette = record.palettes().get(i);
        if(palette.x() == x && palette.y() == y) {
          loadLazy(record, i);
        }
      }
    }
  }

  /** Reads one palette's picture of a lazy image and adds it to the atlas */
  private static void loadLazy(final Lazy record, final int index) {
    final Pictures source = pictures;
    if(source == null || record.loaded()[index]) {
      return;
    }
    record.loaded()[index] = true;
    final Picture picture;
    try {
      picture = source.find(record.keys().get(index), record.pixelW(), record.vh());
    } catch(final RuntimeException e) {
      LOGGER.warn("HD texture %s unreadable", record.keys().get(index), e);
      return;
    }
    if(picture == null) {
      return;
    }
    final Palette palette = record.palettes().get(index);
    synchronized(LOCK) {
      Image image = lazyImage(record);
      if(image == null || image.entries().size() >= MAX_IMAGE_ENTRIES) {
        return;
      }
      final List<Pending> one = new ArrayList<>();
      one.add(new Pending(new Entry(palette.x(), palette.y(), palette.colours(), 0, 0, picture.width(), picture.height()), picture));
      if(entryCount + 1 > MAX_ENTRIES || !place(one)) {
        if(!compact(one, 1)) {
          LOGGER.warn("HD texture at %d,%d palette %d,%d does not fit the atlas", record.vx(), record.vy(), palette.x(), palette.y());
          return;
        }
        image = lazyImage(record);
        if(image == null) {
          return;
        }
      }
      image.entries().add(one.get(0).entry());
      image.parts().add(one.get(0));
      entryCount++;
      pending.add(one.get(0));
      dirty = true;
    }
    LOGGER.info("HD texture at %d,%d: palette %d,%d loaded", record.vx(), record.vy(), palette.x(), palette.y());
  }

  /** The image of a lazy record while it still owns its VRAM cells, else null. Caller holds the lock. */
  private static Image lazyImage(final Lazy record) {
    for(int i = 0; i < images.size(); i++) {
      final Image image = images.get(i);
      if(image.vx() == record.vx() && image.vy() == record.vy() && image.vw() == record.vw() && image.vh() == record.vh() && image.bpp() == record.bpp()
        && cells[(record.vy() / CELL) * CELLS_X + record.vx() / CELL] == i + 1) {
        return image;
      }
    }
    return null;
  }

  /** Shelf packing in the atlas; entries get their final place. Caller holds the lock. */
  private static boolean place(final List<Pending> uploads) {
    final int[][] spots = new int[uploads.size()][];
    int x = shelfX;
    int y = shelfY;
    int h = shelfH;
    for(int i = 0; i < uploads.size(); i++) {
      final Picture p = uploads.get(i).picture();
      // One pixel of room around each picture keeps filtering from reading the neighbour
      final int w = p.width() + 2;
      final int ph = p.height() + 2;
      if(w > ATLAS || ph > ATLAS) {
        return false;
      }
      if(x + w > ATLAS) {
        x = 0;
        y += h;
        h = 0;
      }
      if(y + ph > ATLAS) {
        return false;
      }
      spots[i] = new int[] {x + 1, y + 1};
      x += w;
      h = Math.max(h, ph);
    }
    shelfX = x;
    shelfY = y;
    shelfH = h;
    for(int i = 0; i < uploads.size(); i++) {
      final Pending p = uploads.get(i);
      final Entry e = p.entry();
      uploads.set(i, new Pending(new Entry(e.clutX(), e.clutY(), e.clut(), spots[i][0], spots[i][1], e.w(), e.h()), p.picture()));
    }
    return true;
  }

  /**
   * The atlas or the tables are full: start the atlas over with only the images that still own VRAM cells, oldest dropped
   * first until they fit together with {@code uploads} (which get their places). Battles load effects while the arena
   * stays, so the arena must survive this. False (and everything forgotten) if even the new picture alone does not fit.
   * Caller holds the lock.
   */
  private static boolean compact(final List<Pending> uploads, final int newEntries) {
    final List<Integer> live = new ArrayList<>();
    for(int i = 0; i < images.size(); i++) {
      for(final int owner : cells) {
        if(owner == i + 1) {
          live.add(i);
          break;
        }
      }
    }

    while(true) {
      shelfX = 0;
      shelfY = 0;
      shelfH = 0;
      final List<Image> kept = new ArrayList<>();
      final int[] remap = new int[images.size() + 1];
      int keptEntries = 0;
      boolean fits = true;
      for(final int i : live) {
        final Image old = images.get(i);
        final List<Pending> parts = new ArrayList<>(old.parts());
        if(!place(parts)) {
          fits = false;
          break;
        }
        final List<Entry> entries = new ArrayList<>();
        for(final Pending part : parts) {
          entries.add(part.entry());
        }
        kept.add(new Image(old.vx(), old.vy(), old.vw(), old.vh(), old.bpp(), old.pixelW(), old.pixelH(), entries, parts));
        remap[i + 1] = kept.size();
        keptEntries += entries.size();
      }

      if(fits && kept.size() < MAX_IMAGES && keptEntries + newEntries <= MAX_ENTRIES && place(uploads)) {
        for(int c = 0; c < cells.length; c++) {
          cells[c] = remap[cells[c]];
        }
        images.clear();
        images.addAll(kept);
        entryCount = keptEntries;
        pending.clear();
        for(final Image image : kept) {
          pending.addAll(image.parts());
        }
        any = !kept.isEmpty();
        dirty = true;
        return true;
      }

      if(live.isEmpty()) {
        clear();
        return false;
      }
      live.remove(0);
    }
  }

  /** Forgets every registered picture. Caller holds the lock. */
  private static void clear() {
    Arrays.fill(cells, 0);
    images.clear();
    pending.clear();
    lazy.clear();
    lazyCount = 0;
    entryCount = 0;
    shelfX = 0;
    shelfY = 0;
    shelfH = 0;
    any = false;
    dirty = true;
  }

  /** Render thread, once per frame: sends new pictures and the lookup tables to the GPU */
  public static void upload() {
    if(!dirty) {
      return;
    }
    synchronized(LOCK) {
      if(cellTexture == null) {
        cellTexture = uintTexture("HD cells", CELLS_X, CELLS_Y);
        tableTexture = uintTexture("HD table", TABLE_W, MAX_IMAGES + MAX_ENTRIES);
        clutTexture = uintTexture("HD palettes", 256, MAX_ENTRIES);
      }
      if(atlasTexture == null && !pending.isEmpty()) {
        atlasTexture = Texture.create("HD atlas", builder -> {
          builder.size(ATLAS, ATLAS);
          builder.internalFormat(TextureInternalFormat.RGBA_8);
          builder.dataFormat(TextureDataFormat.RGBA);
          builder.dataType(TextureDataType.UBYTE);
          builder.minFilter(true);
          builder.magFilter(true);
        });
        atlasTexture.persistent = true;
      }

      for(final Pending p : pending) {
        final Picture pic = p.picture();
        final Entry e = p.entry();
        atlasTexture.data(e.x(), e.y(), pic.width(), pic.height(), TextureDataType.UBYTE, pic.rgba());
        // Repeat the outer rows and columns into the spare pixel so filtering at the edge stays inside
        atlasTexture.data(e.x(), e.y() - 1, pic.width(), 1, TextureDataType.UBYTE, Arrays.copyOfRange(pic.rgba(), 0, pic.width()));
        atlasTexture.data(e.x(), e.y() + pic.height(), pic.width(), 1, TextureDataType.UBYTE, Arrays.copyOfRange(pic.rgba(), (pic.height() - 1) * pic.width(), pic.height() * pic.width()));
        final int[] left = new int[pic.height()];
        final int[] right = new int[pic.height()];
        for(int y = 0; y < pic.height(); y++) {
          left[y] = pic.rgba()[y * pic.width()];
          right[y] = pic.rgba()[y * pic.width() + pic.width() - 1];
        }
        atlasTexture.data(e.x() - 1, e.y(), 1, pic.height(), TextureDataType.UBYTE, left);
        atlasTexture.data(e.x() + pic.width(), e.y(), 1, pic.height(), TextureDataType.UBYTE, right);
      }
      pending.clear();

      // Tables: image rows first, then entry rows; palettes per entry
      final int[] table = new int[TABLE_W * (MAX_IMAGES + MAX_ENTRIES)];
      final int[] cluts = new int[256 * MAX_ENTRIES];
      int entry = 0;
      for(int i = 0; i < images.size(); i++) {
        final Image image = images.get(i);
        final int row = i * TABLE_W;
        table[row] = image.vx;
        table[row + 1] = image.vy;
        table[row + 2] = image.vw;
        table[row + 3] = image.vh;
        table[row + 4] = image.bpp;
        table[row + 5] = MAX_IMAGES + entry;
        table[row + 6] = image.entries.size();
        for(final Entry e : image.entries) {
          final int er = (MAX_IMAGES + entry) * TABLE_W;
          table[er] = e.clutX() & 0xffff;
          table[er + 1] = e.clutY() & 0xffff;
          table[er + 2] = e.x();
          table[er + 3] = e.y();
          table[er + 4] = e.w();
          table[er + 5] = e.h();
          table[er + 6] = image.pixelW;
          table[er + 7] = image.pixelH;
          System.arraycopy(e.clut(), 0, cluts, entry * 256, e.clut().length);
          entry++;
        }
      }
      cellTexture.data(0, 0, CELLS_X, CELLS_Y, TextureDataType.UINT, cells.clone());
      tableTexture.data(0, 0, TABLE_W, MAX_IMAGES + MAX_ENTRIES, TextureDataType.UINT, table);
      clutTexture.data(0, 0, 256, MAX_ENTRIES, TextureDataType.UINT, cluts);
      dirty = false;
    }
  }

  private static Texture uintTexture(final String name, final int w, final int h) {
    final Texture texture = Texture.create(name, builder -> {
      builder.size(w, h);
      builder.internalFormat(TextureInternalFormat.R_32_UINT);
      builder.dataFormat(TextureDataFormat.RED_INT);
      builder.dataType(TextureDataType.UINT);
    });
    texture.persistent = true;
    return texture;
  }

  /** Render thread: puts the lookup on texture units 2-5 for the 3D shaders */
  public static void bind() {
    if(cellTexture == null || atlasTexture == null) {
      return;
    }
    cellTexture.use(2);
    tableTexture.use(3);
    atlasTexture.use(4);
    clutTexture.use(5);
  }
}
