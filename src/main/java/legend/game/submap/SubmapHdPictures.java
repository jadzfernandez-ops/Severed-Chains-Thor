package legend.game.submap;

/**
 * Larger copies of a field map's background and cut-outs, supplied by the platform (Android reads a pack the owner
 * made from their own discs). Keys are the map's environment folder, e.g. {@code DRGN21-123}. Pictures are RGBA ints
 * (0xAABBGGRR, like the game's own textures), a whole multiple of the original size.
 */
public interface SubmapHdPictures {
  record Picture(int width, int height, int[] rgba) { }

  /** The background, or null when the pack has none for this map */
  Picture background(String key, int width, int height);

  /** Cut-out {@code index} (cropped to its own size), or null */
  Picture foreground(String key, int index, int width, int height);
}
