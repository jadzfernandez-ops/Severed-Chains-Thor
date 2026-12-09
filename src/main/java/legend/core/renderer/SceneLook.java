package legend.core.renderer;

/** Colour and light treatment of the game picture (screen shader); menus on their own keep the original look */
public enum SceneLook {
  ORIGINAL,
  /** Warm glow from fires and lamps, gentle colour grading, darker corners */
  SOFT,
  /** A touch sharper, with a little more contrast and colour */
  CRISP,
}
