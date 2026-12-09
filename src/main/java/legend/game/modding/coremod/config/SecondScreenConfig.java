package legend.game.modding.coremod.config;

import legend.core.platform.SecondScreenMode;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;
import legend.game.saves.EnumConfigEntry;

import static legend.core.GameEngine.PLATFORM;

/** Only shown on platforms with a second display (Android handhelds such as the AYN Thor) */
public class SecondScreenConfig extends EnumConfigEntry<SecondScreenMode> {
  public SecondScreenConfig() {
    super(SecondScreenMode.class, SecondScreenMode.MAP_AND_MENUS, ConfigStorageLocation.GLOBAL, ConfigCategory.USER_INTERFACE);

    if(!PLATFORM.hasSecondScreen()) {
      this.setEditControl(null);
    }
  }

  @Override
  public boolean hasHelp() {
    return true;
  }
}
