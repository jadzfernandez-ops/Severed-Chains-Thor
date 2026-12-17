package legend.game.submap.fieldparty;

import org.apache.logging.log4j.LogManager;

/**
 * Opens the HD Pose Editor panel once per run when -Dfieldparty.poseEditor=true. The JavaFX half lives in
 * legend.game.debugger.PoseEditorDesktopLauncher and is called by name, so builds without JavaFX (Android) compile this class.
 */
public final class PoseEditorLauncher {
  private static boolean opened;

  private PoseEditorLauncher() { }

  public static synchronized void openOnce() {
    if(opened || !Boolean.getBoolean("fieldparty.poseEditor")) {
      return;
    }
    opened = true;
    try {
      Class.forName("legend.game.debugger.PoseEditorDesktopLauncher").getMethod("openOnce").invoke(null);
    } catch(final ReflectiveOperationException | LinkageError e) {
      LogManager.getLogger(PoseEditorLauncher.class).warn("HD Pose Editor is not available in this build", e);
    }
  }
}
