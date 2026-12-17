package legend.game.debugger;

import javafx.application.Application;
import javafx.application.Platform;
import org.apache.logging.log4j.LogManager;

/** Desktop half of {@link legend.game.submap.fieldparty.PoseEditorLauncher}: opens the HD Pose Editor with the engine's JavaFX debugger toolkit. */
public final class PoseEditorDesktopLauncher {
  private static boolean opened;

  private PoseEditorDesktopLauncher() { }

  public static synchronized void openOnce() {
    if(opened || !Boolean.getBoolean("fieldparty.poseEditor")) {
      return;
    }
    opened = true;
    final Thread thread = new Thread(() -> {
      try {
        boolean launchedHere = false;
        if(!Debugger.isRunning()) {
          launchedHere = true;
          Platform.setImplicitExit(false);
          new Thread(() -> Application.launch(Debugger.class), "Pose editor toolkit").start();
          for(int i = 0; i < 200 && !Debugger.isRunning(); i++) {
            Thread.sleep(50);
          }
        }
        if(launchedHere && Debugger.getStage() != null) {
          Platform.runLater(() -> Debugger.getStage().hide()); // the toolkit comes from the debugger application; do not leave its window up
        }
        PoseEditor.show();
      } catch(final Exception e) {
        LogManager.getLogger(PoseEditorDesktopLauncher.class).warn("HD Pose Editor failed to open", e);
      }
    }, "Pose editor launcher");
    thread.setDaemon(true);
    thread.start();
  }
}
