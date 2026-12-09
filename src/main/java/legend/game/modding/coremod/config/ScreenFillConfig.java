package legend.game.modding.coremod.config;

import legend.core.renderer.ScreenFill;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigCollection;
import legend.game.saves.ConfigStorageLocation;
import legend.game.saves.EnumConfigEntry;

import static legend.core.GameEngine.PLATFORM;

/** Only shown on platforms with a fixed screen (Android); desktop windows size themselves. */
public class ScreenFillConfig extends EnumConfigEntry<ScreenFill> {
  public ScreenFillConfig() {
    super(ScreenFill.class, ScreenFill.WIDESCREEN, ConfigStorageLocation.GLOBAL, ConfigCategory.GRAPHICS);

    if(!PLATFORM.hasScreenFillModes()) {
      this.setEditControl(null);
    }
  }

  @Override
  public boolean hasHelp() {
    return true;
  }

  @Override
  public void onChange(final ConfigCollection configCollection, final ScreenFill oldValue, final ScreenFill newValue) {
    PLATFORM.screenFillChanged();
  }
}
