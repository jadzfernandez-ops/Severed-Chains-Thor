package legend.core;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

/**
 * Process ids without naming java.lang.ProcessHandle, which Android does not have (the Android build compiles
 * against android.jar). On a desktop JVM it goes through ProcessHandle by reflection; elsewhere it reads /proc.
 */
public final class ProcessIds {
  private ProcessIds() { }

  private static final Class<?> HANDLE = find();

  private static Class<?> find() {
    try {
      return Class.forName("java.lang.ProcessHandle");
    } catch(final ClassNotFoundException | LinkageError e) {
      return null;
    }
  }

  /** This process's id. */
  public static long current() {
    if(HANDLE != null) {
      try {
        return (long)HANDLE.getMethod("pid").invoke(HANDLE.getMethod("current").invoke(null));
      } catch(final ReflectiveOperationException | RuntimeException ignored) {
      }
    }

    try {
      return Long.parseLong(Files.readSymbolicLink(Path.of("/proc/self")).getFileName().toString());
    } catch(final Exception e) {
      return -1;
    }
  }

  /** Whether a process with this id exists. */
  public static boolean exists(final long pid) {
    final Optional<Object> handle = handle(pid);
    if(handle != null) {
      return handle.isPresent();
    }
    return Files.isDirectory(Path.of("/proc", Long.toString(pid)));
  }

  /** When the live process with this id started, if the platform can tell. */
  public static Optional<Instant> startOf(final long pid) {
    final Optional<Object> handle = handle(pid);
    if(handle == null || handle.isEmpty()) {
      return Optional.empty();
    }

    try {
      if(!(boolean)HANDLE.getMethod("isAlive").invoke(handle.get())) {
        return Optional.empty();
      }
      final Object info = HANDLE.getMethod("info").invoke(handle.get());
      // From the public interface: the implementing class is not accessible.
      final Method start = Class.forName("java.lang.ProcessHandle$Info").getMethod("startInstant");
      @SuppressWarnings("unchecked") final Optional<Instant> instant = (Optional<Instant>)start.invoke(info);
      return instant;
    } catch(final ReflectiveOperationException | RuntimeException e) {
      return Optional.empty();
    }
  }

  /** When this process started, if the platform can tell. */
  public static Optional<Instant> currentStart() {
    return startOf(current());
  }

  /** ProcessHandle.of(pid), or null where there is no ProcessHandle. */
  @SuppressWarnings("unchecked")
  private static Optional<Object> handle(final long pid) {
    if(HANDLE == null) {
      return null;
    }
    try {
      return (Optional<Object>)HANDLE.getMethod("of", long.class).invoke(null, pid);
    } catch(final ReflectiveOperationException | RuntimeException e) {
      return null;
    }
  }
}
