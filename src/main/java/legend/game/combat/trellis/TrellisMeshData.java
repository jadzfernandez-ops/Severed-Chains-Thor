package legend.game.combat.trellis;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/** Strict reader for the losslessly prepared approved master. No graphics context required. */
public record TrellisMeshData(float[] vertices, int[] indices, float minY, float maxY) {
  /** Existing bundled Assimp importer, following the Legend of Tides loading pattern.
   * Restricted to the audited identity-node, single-material approved master.
   */
  public static TrellisMeshData importApprovedGlb(final Path file) throws IOException {
    return importGlb(file, 210730, 291528);
  }

  /** Counts must come from a separately hash-verified derivative manifest. Desktop only (LWJGL Assimp): called by name,
   * so builds without Assimp (Android) compile this class. */
  static TrellisMeshData importGlb(final Path file, final int expectedVertices, final int expectedFaces) throws IOException {
    try {
      return (TrellisMeshData)Class.forName("legend.game.combat.trellis.TrellisGlbImport")
        .getMethod("importGlb", Path.class, int.class, int.class).invoke(null, file, expectedVertices, expectedFaces);
    } catch(final java.lang.reflect.InvocationTargetException e) {
      if(e.getCause() instanceof final IOException io) throw io;
      if(e.getCause() instanceof final RuntimeException re) throw re;
      throw new IOException(e.getCause());
    } catch(final ReflectiveOperationException | LinkageError e) {
      throw new IOException("GLB import is not available in this build", e);
    }
  }

  public static TrellisMeshData read(final Path file) throws IOException {
    return decode(Files.readAllBytes(file));
  }

  public static TrellisMeshData decode(final byte[] bytes) throws IOException {
    final ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    if(bytes.length < 16 || b.getInt() != 0x534c5254 || b.getInt() != 1) {
      throw new IOException("Invalid TRLS header");
    }
    final int count = b.getInt();
    final int indexCount = b.getInt();
    if(count <= 0 || count > 2_000_000 || indexCount <= 0 || indexCount % 3 != 0
      || 16L + count * 32L + indexCount * 4L != bytes.length) {
      throw new IOException("Invalid TRLS counts/length");
    }
    final float[] vertices = new float[count * 16];
    float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
    for(int i = 0; i < count; i++) {
      for(int c = 0; c < 3; c++) vertices[i * 16 + c] = finite(b.getFloat());
      minY = Math.min(minY, vertices[i * 16 + 1]);
      maxY = Math.max(maxY, vertices[i * 16 + 1]);
    }
    for(int i = 0; i < count; i++) {
      for(int c = 0; c < 3; c++) vertices[i * 16 + 4 + c] = finite(b.getFloat());
    }
    for(int i = 0; i < count; i++) {
      vertices[i * 16 + 7] = finite(b.getFloat());
      vertices[i * 16 + 8] = finite(b.getFloat());
      vertices[i * 16 + 9] = 3 << 7; // Existing direct RGB texture path, not VRAM/CLUT.
      for(int c = 11; c < 15; c++) vertices[i * 16 + c] = 1.0f;
      vertices[i * 16 + 15] = 2; // Textured, unlit color diagnostic. No false PBR claim.
    }
    if(maxY <= minY) throw new IOException("Zero-height mesh");
    final int[] indices = new int[indexCount];
    for(int i = 0; i < indexCount; i++) {
      indices[i] = b.getInt();
      if(indices[i] < 0 || indices[i] >= count) throw new IOException("Index outside vertex array");
    }
    return new TrellisMeshData(vertices, indices, minY, maxY);
  }

  static float finite(final float f) throws IOException {
    if(!Float.isFinite(f)) throw new IOException("Nonfinite mesh component");
    return f;
  }
}
