package legend.core.platform;

import legend.core.platform.input.InputClass;
import legend.core.renderer.RenderApi;

import java.nio.file.Path;

public abstract class Window {
  private final WindowEvents events = new WindowEvents(this);

  public abstract RenderApi getRenderApi();

  protected abstract void destroy();
  protected abstract boolean shouldClose();

  public WindowEvents events() {
    return this.events;
  }

  public abstract void show();
  public abstract void close();

  public abstract void updateMonitor();
  public abstract void makeFullscreen();
  public abstract void makeWindowed();
  public abstract void centerWindow();

  public abstract void setTitle(final String title);

  public abstract int getWidth();
  public abstract int getHeight();
  public abstract boolean hasFocus();

  public abstract InputClass getInputClass();
  public abstract void startTextInput();
  public abstract void stopTextInput();

  public abstract void disableCursor();
  public abstract void showCursor();
  public abstract void hideCursor();
  public abstract void useNormalCursor();
  public abstract void usePointerCursor();
  public abstract void setWindowIcon(final Path path);

  public abstract void setFpsLimit(final int limit);
  public abstract int getFpsLimit();

  /**
   * @param framesPerTick how many frames are drawn each time the game ticks. The more there are, the more frames we can be behind by before
   *                      it has to slow down.
   */
  public void setFpsLimit(final int limit, final int framesPerTick) {
    this.setFpsLimit(limit);
  }

  /** To be called while drawing. If the next frame is already due, the current one takes its place and this returns true. */
  public boolean skipLateFrame() {
    return false;
  }

  /** The highest frame rate the screen can show; extra frames between game ticks are never drawn faster than this */
  public int getRefreshRateLimit() {
    return Integer.MAX_VALUE;
  }
}
