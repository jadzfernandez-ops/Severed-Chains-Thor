package legend.game.modding.coremod.config;

import legend.game.saves.BoolConfigEntry;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;

import static legend.core.GameEngine.PLATFORM;

/** Upscaled field backgrounds from a pack the owner made from their own discs (Android: files/hd-backgrounds) */
public class HdBackgroundsConfig extends BoolConfigEntry {
  public HdBackgroundsConfig() {
    super(true, ConfigStorageLocation.GLOBAL, ConfigCategory.GRAPHICS);

    if(!PLATFORM.hasHdBackgrounds()) {
      this.setEditControl(null);
    }
  }

  @Override
  public boolean hasHelp() {
    return true;
  }
}
