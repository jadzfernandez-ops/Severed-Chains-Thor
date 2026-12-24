package legend.game.modding.coremod.config;

import legend.core.renderer.BattleFrameRate;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;
import legend.game.saves.EnumConfigEntry;

/** Renders battles at a higher frame rate by blending between ticks, battle logic always runs at 20 FPS */
public class SmoothBattlesConfigEntry extends EnumConfigEntry<BattleFrameRate> {
  public SmoothBattlesConfigEntry() {
    super(BattleFrameRate.class, BattleFrameRate.FPS_60, ConfigStorageLocation.GLOBAL, ConfigCategory.GRAPHICS);
  }

  @Override
  public boolean hasHelp() {
    return true;
  }
}
