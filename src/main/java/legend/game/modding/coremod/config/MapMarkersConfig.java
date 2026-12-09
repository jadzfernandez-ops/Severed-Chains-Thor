package legend.game.modding.coremod.config;

import legend.core.platform.MapMarkers;
import legend.game.saves.ConfigCategory;
import legend.game.saves.ConfigStorageLocation;
import legend.game.saves.EnumConfigEntry;

import static legend.core.GameEngine.PLATFORM;

/** Only shown on platforms with a second display (Android handhelds such as the AYN Thor) */
public class MapMarkersConfig extends EnumConfigEntry<MapMarkers> {
  public MapMarkersConfig() {
    super(MapMarkers.class, MapMarkers.EVERYTHING, ConfigStorageLocation.GLOBAL, ConfigCategory.USER_INTERFACE);

    if(!PLATFORM.hasSecondScreen()) {
      this.setEditControl(null);
    }
  }

  @Override
  public boolean hasHelp() {
    return true;
  }
}
