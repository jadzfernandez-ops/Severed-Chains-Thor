package legend.game.modding.coremod.config;

import legend.game.saves.BoolConfigEntry;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;

import static legend.core.GameEngine.PLATFORM;

/** Triple speed during field cutscenes (second screen builds); only shown on platforms with a second display (AYN Thor) */
public class CutsceneTurboConfig extends BoolConfigEntry {
  public CutsceneTurboConfig() {
    super(true, ConfigStorageLocation.GLOBAL, ConfigCategory.USER_INTERFACE);

    if(!PLATFORM.hasSecondScreen()) {
      this.setEditControl(null);
    }
  }

  @Override
  public boolean hasHelp() {
    return true;
  }
}
