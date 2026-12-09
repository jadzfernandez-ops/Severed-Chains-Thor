package legend.game.combat;

/** How often enemies drop their item (option; the original chance comes from the game's enemy table) */
public enum DropRate {
  ORIGINAL,
  INCREASED_50,
  GUARANTEED,
  ;

  /** The chance in percent to roll against */
  public int apply(final int chance) {
    if(chance <= 0) {
      return chance;
    }

    return switch(this) {
      case ORIGINAL -> chance;
      case INCREASED_50 -> Math.min(100, chance * 3 / 2);
      case GUARANTEED -> 100;
    };
  }
}
