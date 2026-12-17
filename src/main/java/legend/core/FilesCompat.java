package legend.core;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;

/**
 * Files.readString / Files.writeString (Java 11) for code that also builds for Android, whose android.jar does not have
 * them. The LOD HD Player sources are switched to this class by android/tools/hd-player-files-compat.py.
 */
public final class FilesCompat {
  private FilesCompat() { }

  public static String readString(final Path path) throws IOException {
    return readString(path, StandardCharsets.UTF_8);
  }

  public static String readString(final Path path, final Charset charset) throws IOException {
    return new String(Files.readAllBytes(path), charset);
  }

  public static Path writeString(final Path path, final CharSequence text, final OpenOption... options) throws IOException {
    return writeString(path, text, StandardCharsets.UTF_8, options);
  }

  public static Path writeString(final Path path, final CharSequence text, final Charset charset, final OpenOption... options) throws IOException {
    return Files.write(path, text.toString().getBytes(charset), options);
  }
}
