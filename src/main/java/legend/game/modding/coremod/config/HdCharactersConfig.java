package legend.game.modding.coremod.config;

import legend.game.saves.BoolConfigEntry;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;

import static legend.core.GameEngine.PLATFORM;

/** HD party models of the LOD HD Player, from a pack prepared from the owner's copy of its release (Android: hd-characters) */
public class HdCharactersConfig extends BoolConfigEntry {
  public HdCharactersConfig() {
    super(true, ConfigStorageLocation.GLOBAL, ConfigCategory.GRAPHICS);

    if(!PLATFORM.hasHdCharacters()) {
      this.setEditControl(null);
    }
  }

  @Override
  public boolean hasHelp() {
    return true;
  }
}
