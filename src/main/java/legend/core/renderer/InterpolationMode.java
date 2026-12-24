package legend.core.renderer;

/** How a group of queued models is blended when frames are rendered more often than the game ticks */
public enum InterpolationMode {
  /** Always drawn exactly as queued */
  NONE,
  /** Each model is blended, or snapped if it jumped, on its own (e.g. particles) */
  INDIVIDUAL,
  /** All models belong to one body. If the body jumps, they all snap so that it never gets pulled apart. */
  RIGID,
  /**
   * Like {@link #INDIVIDUAL}, but attached to a scrolling 2D background (see {@link RenderEngine#interpolateScroll}). Models that jump or have
   * just appeared still scroll along with it, otherwise they'd be out of place until the next tick.
   */
  SCROLLING,
}
