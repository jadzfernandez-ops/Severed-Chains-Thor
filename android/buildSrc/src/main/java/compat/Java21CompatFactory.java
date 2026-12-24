package compat;

import com.android.build.api.instrumentation.AsmClassVisitorFactory;
import com.android.build.api.instrumentation.ClassContext;
import com.android.build.api.instrumentation.ClassData;
import com.android.build.api.instrumentation.InstrumentationParameters;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

import java.util.Map;
import java.util.Set;

/**
 * Upstream Severed Chains is written for desktop Java 25. ART on Android 13 (AYN Thor) lacks a number of Java 21+ library
 * methods that D8 doesn't backport. Instead of editing upstream call sites, calls are redirected at build time to static
 * helpers in {@code legend.android.compat.J21}, {@code java.lang.StackWalker} is replaced by a stack-trace based copy and
 * {@code java.util.HexFormat} (Android 14+) by a small copy of the parts in use.
 */
public abstract class Java21CompatFactory implements AsmClassVisitorFactory<InstrumentationParameters.None> {
  static final String J21 = "legend/android/compat/J21";

  private static final Map<String, String> REMAP = Map.of(
    "java/lang/StackWalker", "legend/android/compat/StackWalker",
    "java/lang/StackWalker$Option", "legend/android/compat/StackWalker$Option",
    "java/lang/StackWalker$StackFrame", "legend/android/compat/StackWalker$StackFrame",
    "java/util/HexFormat", "legend/android/compat/HexFormat"
  );

  /** Collections that already had these methods before Java 21 (Deque API) */
  private static final Set<String> RANDOM_OWNERS = Set.of("java/util/Random", "legend/core/Random", "java/security/SecureRandom");
  private static final Set<String> RANDOM_BOUNDED = Set.of(
    "nextFloat(F)F", "nextFloat(FF)F", "nextDouble(D)D", "nextDouble(DD)D", "nextInt(II)I", "nextLong(J)J", "nextLong(JJ)J"
  );

  private static final Set<String> DEQUES = Set.of(
    "java/util/LinkedList", "java/util/ArrayDeque", "java/util/Deque", "java/util/concurrent/BlockingDeque",
    "java/util/concurrent/LinkedBlockingDeque", "java/util/concurrent/ConcurrentLinkedDeque"
  );

  private static final Map<String, String> SEQUENCED = Map.of(
    "getFirst", "()Ljava/lang/Object;",
    "getLast", "()Ljava/lang/Object;",
    "removeFirst", "()Ljava/lang/Object;",
    "removeLast", "()Ljava/lang/Object;",
    "addFirst", "(Ljava/lang/Object;)V",
    "addLast", "(Ljava/lang/Object;)V"
  );

  @Override
  public ClassVisitor createClassVisitor(final ClassContext classContext, final ClassVisitor next) {
    return new ClassRemapper(new ClassVisitor(Opcodes.ASM9, next) {
      private String className;

      @Override
      public void visit(final int version, final int access, final String name, final String signature, final String superName, final String[] interfaces) {
        this.className = name;
        super.visit(version, access, name, signature, superName, interfaces);
      }

      @Override
      public MethodVisitor visitMethod(final int access, final String name, final String descriptor, final String signature, final String[] exceptions) {
        return new Rewriter(super.visitMethod(access, name, descriptor, signature, exceptions), this.className);
      }
    }, new SimpleRemapper(REMAP));
  }

  @Override
  public boolean isInstrumentable(final ClassData classData) {
    final String name = classData.getClassName();
    return (name.startsWith("legend.") || name.startsWith("seraphim.") || name.startsWith("discord.") || name.startsWith("org.legendofdragoon.") || name.startsWith("org.apache.commons.io.")) && !name.startsWith("legend.android.compat.");
  }

  private static final class Rewriter extends MethodVisitor {
    private final String className;
    private boolean pushedExtra;

    Rewriter(final MethodVisitor mv, final String className) {
      super(Opcodes.ASM9, mv);
      this.className = className;
    }

    @Override
    public void visitMaxs(final int maxStack, final int maxLocals) {
      super.visitMaxs(this.pushedExtra ? maxStack + 1 : maxStack, maxLocals);
    }

    private void callStatic(final String name, final String descriptor) {
      super.visitMethodInsn(Opcodes.INVOKESTATIC, J21, name, descriptor, false);
    }

    /** Instance call -> static helper taking the receiver as first parameter */
    private void callStatic(final String name, final String receiver, final String descriptor) {
      this.callStatic(name, "(L" + receiver + ';' + descriptor.substring(1));
    }

    @Override
    public void visitMethodInsn(final int opcode, final String owner, final String name, final String descriptor, final boolean isInterface) {
      // RandomGenerator (Java 17) bounded defaults, called on java.util.Random or a subclass (legend.core.Random)
      if(opcode == Opcodes.INVOKEVIRTUAL && RANDOM_OWNERS.contains(owner) && RANDOM_BOUNDED.contains(name + descriptor)) {
        this.callStatic(name, "java/util/Random", descriptor);
        return;
      }

      // SequencedCollection (Java 21): List.getFirst() etc., also through ArrayList, fastutil lists, SortedSet...
      if(opcode != Opcodes.INVOKESTATIC && SEQUENCED.containsKey(name) && SEQUENCED.get(name).equals(descriptor) && !DEQUES.contains(owner) &&
        (owner.startsWith("java/util/") || owner.startsWith("it/unimi/dsi/fastutil/"))) {
        this.callStatic(name, "java/util/Collection", descriptor);
        return;
      }

      switch(owner) {
        // log4j's LogManager.getLogger()/getFormatterLogger() find the caller with a stack walk that fails on ART; pass the class
        case "org/apache/logging/log4j/LogManager" -> {
          if((name.equals("getLogger") || name.equals("getFormatterLogger")) && descriptor.equals("()Lorg/apache/logging/log4j/Logger;")) {
            super.visitLdcInsn(org.objectweb.asm.Type.getObjectType(this.className));
            super.visitMethodInsn(Opcodes.INVOKESTATIC, owner, name, "(Ljava/lang/Class;)Lorg/apache/logging/log4j/Logger;", false);
            this.pushedExtra = true;
            return;
          }
        }

        case "java/lang/Math" -> {
          if(name.equals("clamp") || name.equals("ceilDiv") || name.equals("ceilMod")) {
            this.callStatic(name, descriptor);
            return;
          }
        }

        case "java/lang/String" -> {
          if(name.equals("formatted")) {
            this.callStatic(name, "java/lang/String", descriptor);
            return;
          }
        }

        case "java/lang/StringBuilder" -> {
          if(name.equals("repeat")) {
            this.callStatic(name, "java/lang/StringBuilder", descriptor);
            return;
          }
        }

        case "java/util/stream/Stream" -> {
          if(name.equals("toList") && descriptor.equals("()Ljava/util/List;")) {
            this.callStatic(name, "java/util/stream/Stream", descriptor);
            return;
          }
        }

        case "java/nio/file/Files" -> {
          if(name.equals("readString") || name.equals("writeString")) {
            this.callStatic(name, descriptor);
            return;
          }
        }

        case "java/nio/file/Path" -> {
          if(opcode == Opcodes.INVOKESTATIC && name.equals("of")) {
            // Path.of(String, String...) / Path.of(URI) have the same descriptors as Paths.get
            super.visitMethodInsn(Opcodes.INVOKESTATIC, "java/nio/file/Paths", "get", descriptor, false);
            return;
          }
        }

        case "java/nio/ByteBuffer", "java/nio/ShortBuffer", "java/nio/IntBuffer", "java/nio/LongBuffer", "java/nio/FloatBuffer", "java/nio/DoubleBuffer", "java/nio/CharBuffer" -> {
          // Absolute bulk get/put (Java 13): get(int index, T[] dst[, off, len]) / put(int index, T[] src[, off, len])
          if((name.equals("get") || name.equals("put")) && descriptor.startsWith("(I[")) {
            this.callStatic(name, owner, descriptor);
            return;
          }
        }

        default -> { }
      }

      super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
    }
  }
}
