// Host tool: turns the desktop GLSL in ../../gfx/shaders into GLSL ES 3.20 for the Android renderer
// (shaderc -> SPIR-V -> SPIRV-Cross), using the same transpiler as the upstream LWJGL GLES backend.
import org.gradle.internal.os.OperatingSystem

plugins {
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

val lwjglVersion = "3.4.3"
val os = OperatingSystem.current()
val natives = when {
    os.isWindows -> "natives-windows"
    os.isMacOsX -> if (System.getProperty("os.arch") == "aarch64") "natives-macos-arm64" else "natives-macos"
    else -> "natives-linux"
}

sourceSets {
    main {
        java {
            setSrcDirs(listOf("../../src/main/java"))
            include("legend/core/renderer/opengles/GlesShaderPrecompiler.java")
            include("legend/core/renderer/opengles/ShaderTranspiler.java")
            include("legend/core/renderer/ShaderStage.java")
            include("legend/core/memory/types/IntRef.java")
        }
    }
}

dependencies {
    implementation(platform("org.lwjgl:lwjgl-bom:$lwjglVersion"))
    implementation("org.lwjgl:lwjgl")
    implementation("org.lwjgl:lwjgl-shaderc")
    implementation("org.lwjgl:lwjgl-spvc")
    runtimeOnly("org.lwjgl:lwjgl::$natives")
    runtimeOnly("org.lwjgl:lwjgl-shaderc::$natives")
    runtimeOnly("org.lwjgl:lwjgl-spvc::$natives")
}

application {
    mainClass.set("legend.core.renderer.opengles.GlesShaderPrecompiler")
}

val outDir = layout.buildDirectory.dir("gles-shaders")
tasks.register<JavaExec>("precompileShaders") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("legend.core.renderer.opengles.GlesShaderPrecompiler")
    inputs.dir("../../gfx/shaders")
    outputs.dir(outDir)
    args(file("../../gfx/shaders").absolutePath, outDir.get().asFile.absolutePath)
}
