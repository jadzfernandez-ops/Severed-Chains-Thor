package legend.core.renderer;

/** Multisample anti-aliasing for the game's render buffers (smooths 3D polygon edges; textures and text are unchanged) */
public enum AntiAliasing {
  OFF(0),
  MSAA_2X(2),
  MSAA_4X(4),
  ;

  public final int samples;

  AntiAliasing(final int samples) {
    this.samples = samples;
  }
}
