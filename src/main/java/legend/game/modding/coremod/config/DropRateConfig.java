package legend.game.modding.coremod.config;

import legend.game.combat.DropRate;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;
import legend.game.saves.EnumConfigEntry;

public class DropRateConfig extends EnumConfigEntry<DropRate> {
  public DropRateConfig() {
    super(DropRate.class, DropRate.ORIGINAL, ConfigStorageLocation.CAMPAIGN, ConfigCategory.GAMEPLAY);
  }

  @Override
  public boolean hasHelp() {
    return true;
  }
}
