package legend.core.platform;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class Action {
  private static final Logger LOGGER = LogManager.getFormatterLogger(Action.class);

  private final Runnable action;
  private int expectedFps;
  private int nanosPerTick;
  /** How many ticks we can be behind by before giving up on catching up */
  private int maxLateTicks = 2;
  private long nextRunTime;
  /** True if we've just given up on catching up */
  private boolean gaveUp;

  public Action(final Runnable action, final int expectedFps) {
    this.action = action;
    this.setExpectedFps(expectedFps);
    this.nextRunTime = System.nanoTime();
    this.updateTimer();
  }

  public void setExpectedFps(final int expectedFps) {
    this.expectedFps = expectedFps;
    this.nanosPerTick = 1_000_000_000 / this.expectedFps;
  }

  public void setMaxLateTicks(final int maxLateTicks) {
    this.maxLateTicks = maxLateTicks;
  }

  public int getExpectedFps() {
    return this.expectedFps;
  }

  public void tick() {
    if(this.isReady()) {
      this.run();
    }
  }

  public long nanosUntilNextRun() {
    return this.nextRunTime - System.nanoTime();
  }

  public boolean isReady() {
    return this.nanosUntilNextRun() <= 0;
  }

  /**
   * To be called while the action is running. If the next tick is already due, the current one takes its place and this returns true. The
   * timing of the ticks after that isn't affected.
   */
  public boolean skipLateTick() {
    if(this.gaveUp) {
      // The timer has started over, but if we didn't have the time for the last ticks we don't have it for optional ones now either
      return true;
    }

    if(!this.isReady()) {
      return false;
    }

    this.nextRunTime += this.nanosPerTick;
    return true;
  }

  private void run() {
    this.updateTimer();
    this.action.run();
  }

  private void updateTimer() {
    this.nextRunTime += this.nanosPerTick;

    this.gaveUp = -(this.nextRunTime - System.nanoTime()) > (long)this.nanosPerTick * this.maxLateTicks;
    if(this.gaveUp) {
      LOGGER.debug("Action running behind, skipping ticks to catch up");
      this.nextRunTime = System.nanoTime() + this.nanosPerTick;
    }
  }
}
