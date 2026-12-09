package legend.android.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Stand-in for {@code java.lang.StackWalker} (Android 14+). References to the real class are remapped to this one at
 * build time (buildSrc/compat/Java21CompatFactory). Built on {@link Throwable#getStackTrace()}; covers what the engine
 * uses: getInstance, walk, getCallerClass and the StackFrame accessors.
 */
public final class StackWalker {
  public enum Option {
    RETAIN_CLASS_REFERENCE,
    SHOW_REFLECT_FRAMES,
    SHOW_HIDDEN_FRAMES,
  }

  public interface StackFrame {
    String getClassName();
    String getMethodName();
    Class<?> getDeclaringClass();
    int getByteCodeIndex();
    String getFileName();
    int getLineNumber();
    boolean isNativeMethod();
    StackTraceElement toStackTraceElement();
  }

  private static final StackWalker INSTANCE = new StackWalker();
  private static final ConcurrentHashMap<String, Class<?>> CLASSES = new ConcurrentHashMap<>();

  private StackWalker() { }

  public static StackWalker getInstance() { return INSTANCE; }
  public static StackWalker getInstance(final Option option) { return INSTANCE; }
  public static StackWalker getInstance(final Set<Option> options) { return INSTANCE; }
  public static StackWalker getInstance(final Set<Option> options, final int estimateDepth) { return INSTANCE; }

  /** Frames starting at the method that called walk/getCallerClass, like the JDK */
  private static List<StackFrame> frames() {
    final StackTraceElement[] trace = new Throwable().getStackTrace();
    final List<StackFrame> frames = new ArrayList<>(trace.length);

    for(final StackTraceElement element : trace) {
      final String cls = element.getClassName();

      // Skip this class and runtime plumbing (reflection, ART's VMStack) as the JDK does without SHOW_REFLECT_FRAMES
      if(cls.equals(StackWalker.class.getName()) || cls.startsWith("java.lang.reflect.") || cls.startsWith("jdk.internal.") || cls.startsWith("dalvik.system.") || cls.equals("java.lang.Throwable")) {
        continue;
      }

      frames.add(new Frame(element));
    }

    return frames;
  }

  public <T> T walk(final Function<? super Stream<StackFrame>, ? extends T> function) {
    return function.apply(frames().stream());
  }

  public Class<?> getCallerClass() {
    final List<StackFrame> frames = frames();

    // [0] = method that called getCallerClass, [1] = its caller
    if(frames.size() < 2) {
      throw new IllegalStateException("no caller frame");
    }

    return frames.get(1).getDeclaringClass();
  }

  public void forEach(final java.util.function.Consumer<? super StackFrame> action) {
    frames().forEach(action);
  }

  private record Frame(StackTraceElement element) implements StackFrame {
    @Override public String getClassName() { return this.element.getClassName(); }
    @Override public String getMethodName() { return this.element.getMethodName(); }
    @Override public int getByteCodeIndex() { return -1; }
    @Override public String getFileName() { return this.element.getFileName(); }
    @Override public int getLineNumber() { return this.element.getLineNumber(); }
    @Override public boolean isNativeMethod() { return this.element.isNativeMethod(); }
    @Override public StackTraceElement toStackTraceElement() { return this.element; }
    @Override public String toString() { return this.element.toString(); }

    @Override
    public Class<?> getDeclaringClass() {
      return CLASSES.computeIfAbsent(this.element.getClassName(), name -> {
        try {
          return Class.forName(name, false, StackWalker.class.getClassLoader());
        } catch(final ClassNotFoundException e) {
          throw new UnsupportedOperationException("Can't load frame class " + name, e);
        }
      });
    }
  }
}
