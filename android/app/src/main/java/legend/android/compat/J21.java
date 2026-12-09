package legend.android.compat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.SortedSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Java 21+ library methods missing from ART on Android 13 and not backported by D8. Call sites in the shared engine are
 * redirected here at build time by buildSrc/compat/Java21CompatFactory; don't call these directly.
 */
@SuppressWarnings("unused")
public final class J21 {
  private J21() { }

  // ---- SequencedCollection ----

  public static Object getFirst(final Collection<?> c) {
    if(c instanceof final List<?> list) {
      if(list.isEmpty()) throw new NoSuchElementException();
      return list.get(0);
    }
    if(c instanceof final Deque<?> deque) return deque.getFirst();
    if(c instanceof final SortedSet<?> set) return set.first();
    final Iterator<?> it = c.iterator();
    if(!it.hasNext()) throw new NoSuchElementException();
    return it.next();
  }

  public static Object getLast(final Collection<?> c) {
    if(c instanceof final List<?> list) {
      if(list.isEmpty()) throw new NoSuchElementException();
      return list.get(list.size() - 1);
    }
    if(c instanceof final Deque<?> deque) return deque.getLast();
    if(c instanceof final SortedSet<?> set) return set.last();
    Object last = null;
    boolean any = false;
    for(final Object o : c) { last = o; any = true; }
    if(!any) throw new NoSuchElementException();
    return last;
  }

  public static Object removeFirst(final Collection<?> c) {
    if(c instanceof final List<?> list) {
      if(list.isEmpty()) throw new NoSuchElementException();
      return list.remove(0);
    }
    if(c instanceof final Deque<?> deque) return deque.removeFirst();
    final Iterator<?> it = c.iterator();
    if(!it.hasNext()) throw new NoSuchElementException();
    final Object o = it.next();
    it.remove();
    return o;
  }

  public static Object removeLast(final Collection<?> c) {
    if(c instanceof final List<?> list) {
      if(list.isEmpty()) throw new NoSuchElementException();
      return list.remove(list.size() - 1);
    }
    if(c instanceof final Deque<?> deque) return deque.removeLast();
    if(c instanceof final SortedSet<?> set) {
      final Object last = set.last();
      set.remove(last);
      return last;
    }
    throw new UnsupportedOperationException("removeLast on " + c.getClass());
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  public static void addFirst(final Collection c, final Object o) {
    if(c instanceof final List list) { list.add(0, o); return; }
    if(c instanceof final Deque deque) { deque.addFirst(o); return; }
    throw new UnsupportedOperationException("addFirst on " + c.getClass());
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  public static void addLast(final Collection c, final Object o) {
    if(c instanceof final List list) { list.add(o); return; }
    if(c instanceof final Deque deque) { deque.addLast(o); return; }
    throw new UnsupportedOperationException("addLast on " + c.getClass());
  }

  // ---- Math ----

  public static int clamp(final long value, final int min, final int max) {
    if(min > max) throw new IllegalArgumentException(min + " > " + max);
    return (int)Math.min(max, Math.max(value, min));
  }

  public static long clamp(final long value, final long min, final long max) {
    if(min > max) throw new IllegalArgumentException(min + " > " + max);
    return Math.min(max, Math.max(value, min));
  }

  public static double clamp(final double value, final double min, final double max) {
    if(!(min < max)) {
      if(Double.isNaN(min)) throw new IllegalArgumentException("min is NaN");
      if(Double.isNaN(max)) throw new IllegalArgumentException("max is NaN");
      if(Double.compare(min, max) > 0) throw new IllegalArgumentException(min + " > " + max);
    }
    return Math.min(max, Math.max(value, min));
  }

  // --- RandomGenerator bounded methods (Java 17), same algorithms as jdk.internal.util.random.RandomSupport ---

  public static float nextFloat(final java.util.Random rng, final float bound) {
    if(!(0.0f < bound && bound < Float.POSITIVE_INFINITY)) throw new IllegalArgumentException("bound must be finite and positive");
    float r = rng.nextFloat() * bound;
    if(r >= bound) r = Math.nextDown(bound);
    return r;
  }

  public static float nextFloat(final java.util.Random rng, final float origin, final float bound) {
    if(!(Float.NEGATIVE_INFINITY < origin && origin < bound && bound < Float.POSITIVE_INFINITY)) throw new IllegalArgumentException("bound must be greater than origin");
    float r = rng.nextFloat();
    r = r * (bound - origin) + origin;
    if(r >= bound) r = Math.nextDown(bound);
    return r;
  }

  public static double nextDouble(final java.util.Random rng, final double bound) {
    if(!(0.0 < bound && bound < Double.POSITIVE_INFINITY)) throw new IllegalArgumentException("bound must be finite and positive");
    double r = rng.nextDouble() * bound;
    if(r >= bound) r = Math.nextDown(bound);
    return r;
  }

  public static double nextDouble(final java.util.Random rng, final double origin, final double bound) {
    if(!(Double.NEGATIVE_INFINITY < origin && origin < bound && bound < Double.POSITIVE_INFINITY)) throw new IllegalArgumentException("bound must be greater than origin");
    double r = rng.nextDouble();
    r = r * (bound - origin) + origin;
    if(r >= bound) r = Math.nextDown(bound);
    return r;
  }

  public static int nextInt(final java.util.Random rng, final int origin, final int bound) {
    if(origin >= bound) throw new IllegalArgumentException("bound must be greater than origin");
    int r = rng.nextInt();
    final int n = bound - origin;
    final int m = n - 1;
    if((n & m) == 0) {
      r = (r & m) + origin;
    } else if(n > 0) {
      for(int u = r >>> 1; u + m - (r = u % n) < 0; u = rng.nextInt() >>> 1) { }
      r += origin;
    } else {
      while(r < origin || r >= bound) r = rng.nextInt();
    }
    return r;
  }

  public static long nextLong(final java.util.Random rng, final long bound) {
    if(bound <= 0) throw new IllegalArgumentException("bound must be positive");
    return nextLong(rng, 0L, bound);
  }

  public static long nextLong(final java.util.Random rng, final long origin, final long bound) {
    if(origin >= bound) throw new IllegalArgumentException("bound must be greater than origin");
    long r = rng.nextLong();
    final long n = bound - origin;
    final long m = n - 1;
    if((n & m) == 0L) {
      r = (r & m) + origin;
    } else if(n > 0L) {
      for(long u = r >>> 1; u + m - (r = u % n) < 0L; u = rng.nextLong() >>> 1) { }
      r += origin;
    } else {
      while(r < origin || r >= bound) r = rng.nextLong();
    }
    return r;
  }

  public static float clamp(final float value, final float min, final float max) {
    if(!(min < max)) {
      if(Float.isNaN(min)) throw new IllegalArgumentException("min is NaN");
      if(Float.isNaN(max)) throw new IllegalArgumentException("max is NaN");
      if(Float.compare(min, max) > 0) throw new IllegalArgumentException(min + " > " + max);
    }
    return Math.min(max, Math.max(value, min));
  }

  public static int ceilDiv(final int x, final int y) { return -Math.floorDiv(-x, y); }
  public static long ceilDiv(final long x, final int y) { return -Math.floorDiv(-x, (long)y); }
  public static long ceilDiv(final long x, final long y) { return -Math.floorDiv(-x, y); }
  public static int ceilMod(final int x, final int y) { return x - ceilDiv(x, y) * y; }
  public static int ceilMod(final long x, final int y) { return (int)(x - ceilDiv(x, y) * y); }
  public static long ceilMod(final long x, final long y) { return x - ceilDiv(x, y) * y; }

  // ---- Strings ----

  public static String formatted(final String format, final Object[] args) {
    return String.format(format, args);
  }

  public static StringBuilder repeat(final StringBuilder sb, final CharSequence cs, final int count) {
    if(count < 0) throw new IllegalArgumentException("count is negative: " + count);
    for(int i = 0; i < count; i++) sb.append(cs);
    return sb;
  }

  public static StringBuilder repeat(final StringBuilder sb, final int codePoint, final int count) {
    if(count < 0) throw new IllegalArgumentException("count is negative: " + count);
    for(int i = 0; i < count; i++) sb.appendCodePoint(codePoint);
    return sb;
  }

  // ---- Streams ----

  @SuppressWarnings("unchecked")
  public static List<Object> toList(final Stream<?> stream) {
    return Collections.unmodifiableList(new ArrayList<>((List<Object>)stream.collect(Collectors.toList())));
  }

  // ---- Files ----

  public static String readString(final Path path) throws IOException {
    return readString(path, StandardCharsets.UTF_8);
  }

  public static String readString(final Path path, final Charset charset) throws IOException {
    return new String(Files.readAllBytes(path), charset);
  }

  public static Path writeString(final Path path, final CharSequence text, final OpenOption[] options) throws IOException {
    return writeString(path, text, StandardCharsets.UTF_8, options);
  }

  public static Path writeString(final Path path, final CharSequence text, final Charset charset, final OpenOption[] options) throws IOException {
    return Files.write(path, text.toString().getBytes(charset), options);
  }

  // ---- Absolute bulk buffer get/put (Java 13) ----

  public static ByteBuffer get(final ByteBuffer buffer, final int index, final byte[] dst, final int offset, final int length) {
    final ByteBuffer view = buffer.duplicate();
    view.position(index);
    view.get(dst, offset, length);
    return buffer;
  }

  public static ByteBuffer get(final ByteBuffer buffer, final int index, final byte[] dst) {
    return get(buffer, index, dst, 0, dst.length);
  }

  public static ByteBuffer put(final ByteBuffer buffer, final int index, final byte[] src, final int offset, final int length) {
    final ByteBuffer view = buffer.duplicate();
    view.position(index);
    view.put(src, offset, length);
    return buffer;
  }

  public static ByteBuffer put(final ByteBuffer buffer, final int index, final byte[] src) {
    return put(buffer, index, src, 0, src.length);
  }

  public static ShortBuffer get(final ShortBuffer buffer, final int index, final short[] dst, final int offset, final int length) {
    final ShortBuffer view = buffer.duplicate();
    view.position(index);
    view.get(dst, offset, length);
    return buffer;
  }

  public static ShortBuffer get(final ShortBuffer buffer, final int index, final short[] dst) {
    return get(buffer, index, dst, 0, dst.length);
  }

  public static ShortBuffer put(final ShortBuffer buffer, final int index, final short[] src, final int offset, final int length) {
    final ShortBuffer view = buffer.duplicate();
    view.position(index);
    view.put(src, offset, length);
    return buffer;
  }

  public static ShortBuffer put(final ShortBuffer buffer, final int index, final short[] src) {
    return put(buffer, index, src, 0, src.length);
  }

  public static IntBuffer get(final IntBuffer buffer, final int index, final int[] dst, final int offset, final int length) {
    final IntBuffer view = buffer.duplicate();
    view.position(index);
    view.get(dst, offset, length);
    return buffer;
  }

  public static IntBuffer get(final IntBuffer buffer, final int index, final int[] dst) {
    return get(buffer, index, dst, 0, dst.length);
  }

  public static IntBuffer put(final IntBuffer buffer, final int index, final int[] src, final int offset, final int length) {
    final IntBuffer view = buffer.duplicate();
    view.position(index);
    view.put(src, offset, length);
    return buffer;
  }

  public static IntBuffer put(final IntBuffer buffer, final int index, final int[] src) {
    return put(buffer, index, src, 0, src.length);
  }

  public static LongBuffer get(final LongBuffer buffer, final int index, final long[] dst, final int offset, final int length) {
    final LongBuffer view = buffer.duplicate();
    view.position(index);
    view.get(dst, offset, length);
    return buffer;
  }

  public static LongBuffer get(final LongBuffer buffer, final int index, final long[] dst) {
    return get(buffer, index, dst, 0, dst.length);
  }

  public static LongBuffer put(final LongBuffer buffer, final int index, final long[] src, final int offset, final int length) {
    final LongBuffer view = buffer.duplicate();
    view.position(index);
    view.put(src, offset, length);
    return buffer;
  }

  public static LongBuffer put(final LongBuffer buffer, final int index, final long[] src) {
    return put(buffer, index, src, 0, src.length);
  }

  public static FloatBuffer get(final FloatBuffer buffer, final int index, final float[] dst, final int offset, final int length) {
    final FloatBuffer view = buffer.duplicate();
    view.position(index);
    view.get(dst, offset, length);
    return buffer;
  }

  public static FloatBuffer get(final FloatBuffer buffer, final int index, final float[] dst) {
    return get(buffer, index, dst, 0, dst.length);
  }

  public static FloatBuffer put(final FloatBuffer buffer, final int index, final float[] src, final int offset, final int length) {
    final FloatBuffer view = buffer.duplicate();
    view.position(index);
    view.put(src, offset, length);
    return buffer;
  }

  public static FloatBuffer put(final FloatBuffer buffer, final int index, final float[] src) {
    return put(buffer, index, src, 0, src.length);
  }

  public static DoubleBuffer get(final DoubleBuffer buffer, final int index, final double[] dst, final int offset, final int length) {
    final DoubleBuffer view = buffer.duplicate();
    view.position(index);
    view.get(dst, offset, length);
    return buffer;
  }

  public static DoubleBuffer get(final DoubleBuffer buffer, final int index, final double[] dst) {
    return get(buffer, index, dst, 0, dst.length);
  }

  public static DoubleBuffer put(final DoubleBuffer buffer, final int index, final double[] src, final int offset, final int length) {
    final DoubleBuffer view = buffer.duplicate();
    view.position(index);
    view.put(src, offset, length);
    return buffer;
  }

  public static DoubleBuffer put(final DoubleBuffer buffer, final int index, final double[] src) {
    return put(buffer, index, src, 0, src.length);
  }

  public static CharBuffer get(final CharBuffer buffer, final int index, final char[] dst, final int offset, final int length) {
    final CharBuffer view = buffer.duplicate();
    view.position(index);
    view.get(dst, offset, length);
    return buffer;
  }

  public static CharBuffer get(final CharBuffer buffer, final int index, final char[] dst) {
    return get(buffer, index, dst, 0, dst.length);
  }

  public static CharBuffer put(final CharBuffer buffer, final int index, final char[] src, final int offset, final int length) {
    final CharBuffer view = buffer.duplicate();
    view.position(index);
    view.put(src, offset, length);
    return buffer;
  }

  public static CharBuffer put(final CharBuffer buffer, final int index, final char[] src) {
    return put(buffer, index, src, 0, src.length);
  }
}
