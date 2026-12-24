package legend.game.modding.coremod.config;

import legend.core.renderer.FieldFrameRate;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;
import legend.game.saves.EnumConfigEntry;

/** Renders everything other than battles and menus at a higher frame rate by blending between ticks, see {@link SmoothBattlesConfigEntry} */
public class FieldFrameRateConfigEntry extends EnumConfigEntry<FieldFrameRate> {
  public FieldFrameRateConfigEntry() {
    super(FieldFrameRate.class, FieldFrameRate.FPS_120, ConfigStorageLocation.GLOBAL, ConfigCategory.GRAPHICS);
  }

  @Override
  public boolean hasHelp() {
    return true;
  }
}
