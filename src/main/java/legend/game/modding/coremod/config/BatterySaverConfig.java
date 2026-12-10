package legend.game.modding.coremod.config;

import legend.game.saves.BoolConfigEntry;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigCollection;
import legend.game.saves.ConfigStorageLocation;

import static legend.core.GameEngine.PLATFORM;

/** Lighter drawing for long sessions away from a charger: 720p, no anti-aliasing, original look (Android) */
public class BatterySaverConfig extends BoolConfigEntry {
  public BatterySaverConfig() {
    super(false, ConfigStorageLocation.GLOBAL, ConfigCategory.GRAPHICS);

    if(!PLATFORM.hasAntiAliasing()) {
      this.setEditControl(null);
    }
  }

  @Override
  public boolean hasHelp() {
    return true;
  }

  @Override
  public void onChange(final ConfigCollection configCollection, final Boolean oldValue, final Boolean newValue) {
    PLATFORM.antiAliasingChanged();
  }
}
