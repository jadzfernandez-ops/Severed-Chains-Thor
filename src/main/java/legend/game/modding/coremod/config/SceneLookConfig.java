package legend.game.modding.coremod.config;

import legend.core.renderer.SceneLook;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;
import legend.game.saves.EnumConfigEntry;

public class SceneLookConfig extends EnumConfigEntry<SceneLook> {
  public SceneLookConfig() {
    super(SceneLook.class, SceneLook.ORIGINAL, ConfigStorageLocation.GLOBAL, ConfigCategory.GRAPHICS);
  }

  @Override
  public boolean hasHelp() {
    return true;
  }
}
