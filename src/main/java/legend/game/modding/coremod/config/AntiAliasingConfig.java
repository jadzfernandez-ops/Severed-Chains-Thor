package legend.game.modding.coremod.config;

import legend.core.renderer.AntiAliasing;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigCollection;
import legend.game.saves.ConfigStorageLocation;
import legend.game.saves.EnumConfigEntry;

import static legend.core.GameEngine.PLATFORM;

/** Only shown where the platform supports multisampled render buffers (Android) */
public class AntiAliasingConfig extends EnumConfigEntry<AntiAliasing> {
  public AntiAliasingConfig() {
    super(AntiAliasing.class, AntiAliasing.MSAA_4X, ConfigStorageLocation.GLOBAL, ConfigCategory.GRAPHICS);

    if(!PLATFORM.hasAntiAliasing()) {
      this.setEditControl(null);
    }
  }

  @Override
  public boolean hasHelp() {
    return true;
  }

  @Override
  public void onChange(final ConfigCollection configCollection, final AntiAliasing oldValue, final AntiAliasing newValue) {
    PLATFORM.antiAliasingChanged();
  }
}
