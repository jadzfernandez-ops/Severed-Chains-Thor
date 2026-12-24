package legend.core.renderer;

/** Frame rates that everything other than battles can be rendered at. Game logic isn't affected by this. (From Limitless Dragoon, AGPL-3.0) */
public enum FieldFrameRate {
  /** As many frames as there are ticks */
  ORIGINAL(0),
  FPS_120(120),
  ;

  public final int fps;

  FieldFrameRate(final int fps) {
    this.fps = fps;
  }
}
