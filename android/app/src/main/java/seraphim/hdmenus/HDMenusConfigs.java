package seraphim.hdmenus;

import legend.core.GameEngine;
import legend.game.saves.*;
import org.legendofdragoon.modloader.registries.Registrar;
import org.legendofdragoon.modloader.registries.RegistryDelegate;

import static legend.core.GameEngine.CONFIG;

/** Options shown on the Graphics page. Global, because the load screen is shown before a save is chosen. */
final class HDMenusConfigs {
    private HDMenusConfigs() {}

    /** HD Portraits option (CoreMod; the app registers it, not the mod) */
    static boolean hdPortraits() {
        return legend.game.modding.coremod.CoreMod.HD_PORTRAITS_CONFIG.isValid() && !Boolean.FALSE.equals(CONFIG.getConfig(legend.game.modding.coremod.CoreMod.HD_PORTRAITS_CONFIG.get()));
    }
}
