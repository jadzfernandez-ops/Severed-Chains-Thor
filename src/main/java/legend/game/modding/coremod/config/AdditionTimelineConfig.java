package legend.game.modding.coremod.config;

import legend.game.saves.BoolConfigEntry;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;

import static legend.core.GameEngine.PLATFORM;

/** Addition time line on the second screen; only shown on platforms with a second display (AYN Thor) */
public class AdditionTimelineConfig extends BoolConfigEntry {
  public AdditionTimelineConfig() {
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
