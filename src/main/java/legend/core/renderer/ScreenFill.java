package legend.core.renderer;

/** How a platform with a fixed screen (Android) fits the game picture to its display. */
public enum ScreenFill {
  /** Render at the display's own aspect ratio; the engine's widescreen handling fills the sides */
  WIDESCREEN,
  /** Original 4:3 picture with black bars at the sides */
  FIT_4_3,
  /** 4:3 picture stretched over the whole display */
  STRETCH,
}
