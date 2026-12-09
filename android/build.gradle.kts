// AGP comes onto the build classpath through buildSrc (which needs it for the Java 21 compat transform)
plugins {
    id("com.android.application") apply false
    id("com.android.library") apply false
}
