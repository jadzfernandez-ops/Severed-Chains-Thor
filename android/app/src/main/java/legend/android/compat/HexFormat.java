package legend.android.compat;

/**
 * Stand-in for {@code java.util.HexFormat} (Android 14+; the AYN Thor runs Android 13). References to the real class are
 * remapped to this one at build time (buildSrc/compat/Java21CompatFactory). Covers what the engine uses: of() with
 * lower-case formatHex and parseHex.
 */
public final class HexFormat {
  private static final HexFormat LOWER = new HexFormat();
  private static final char[] DIGITS = "0123456789abcdef".toCharArray();

  private HexFormat() { }

  public static HexFormat of() {
    return LOWER;
  }

  public String formatHex(final byte[] bytes) {
    return this.formatHex(bytes, 0, bytes.length);
  }

  public String formatHex(final byte[] bytes, final int fromIndex, final int toIndex) {
    if(fromIndex < 0 || toIndex > bytes.length || fromIndex > toIndex) {
      throw new IndexOutOfBoundsException("Range [" + fromIndex + ", " + toIndex + ") out of bounds for length " + bytes.length);
    }

    final char[] out = new char[(toIndex - fromIndex) * 2];
    for(int i = fromIndex, o = 0; i < toIndex; i++) {
      out[o++] = DIGITS[bytes[i] >> 4 & 0xf];
      out[o++] = DIGITS[bytes[i] & 0xf];
    }
    return new String(out);
  }

  public byte[] parseHex(final CharSequence string) {
    if(string.length() % 2 != 0) {
      throw new IllegalArgumentException("string length not even: " + string.length());
    }

    final byte[] out = new byte[string.length() / 2];
    for(int i = 0; i < out.length; i++) {
      final int hi = Character.digit(string.charAt(i * 2), 16);
      final int lo = Character.digit(string.charAt(i * 2 + 1), 16);
      if(hi < 0 || lo < 0) {
        throw new IllegalArgumentException("not a hexadecimal digit at " + i * 2);
      }
      out[i] = (byte)(hi << 4 | lo);
    }
    return out;
  }

  public static boolean isHexDigit(final int ch) {
    return Character.digit(ch, 16) >= 0;
  }
}
