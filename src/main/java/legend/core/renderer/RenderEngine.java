package legend.core.renderer;

import legend.core.Config;
import legend.core.DirectBuffers;
import legend.core.LitModel;
import legend.core.MathHelper;
import legend.core.QueuePool;
import legend.core.Version;
import legend.core.gpu.Bpp;
import legend.core.gte.MV;
import legend.core.lang.RawText;
import legend.core.platform.Window;
import legend.core.platform.WindowEvents;
import legend.core.platform.input.InputAction;
import legend.core.platform.input.InputKey;
import legend.core.platform.input.InputMod;
import legend.game.EngineState;
import legend.game.combat.Battle;
import legend.game.modding.coremod.CoreMod;
import legend.game.scripting.FlowControl;
import legend.game.scripting.RunningScript;
import legend.game.scripting.ScriptDescription;
import legend.game.scripting.ScriptParam;
import legend.game.ui.GameOverlay;
import legend.turnorder.TurnOrderMod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Matrix4f;
import org.joml.Vector2f;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import static legend.core.GameEngine.CONFIG;
import static legend.core.GameEngine.EVENTS;
import static legend.core.GameEngine.GTE;
import static legend.core.GameEngine.MODS;
import static legend.core.GameEngine.PLATFORM;
import static legend.core.GameEngine.RENDERER;
import static legend.core.MathHelper.PI;
import static legend.game.EngineStates.currentEngineState_8004dd04;
import static legend.game.Graphics.worldToScreenMatrix_800c3548;
import static legend.game.modding.coremod.CoreMod.DISABLE_MOUSE_INPUT_CONFIG;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_DEBUG_FRAME_ADVANCE;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_DEBUG_FRAME_ADVANCE_HOLD;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_DEBUG_OPEN_DEBUGGER;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_DEBUG_PAUSE;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_DEBUG_RELOAD_SHADERS;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_DEBUG_TOGGLE_WIREFRAME;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_FREECAM_BACKWARD;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_FREECAM_DOWN;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_FREECAM_FORWARD;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_FREECAM_LEFT;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_FREECAM_RIGHT;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_FREECAM_TOGGLE;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_FREECAM_UP;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_GENERAL_SLOW_DOWN;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_GENERAL_SPEED_UP;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_GENERAL_TOGGLE_FULLSCREEN;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_GENERAL_TOGGLE_SPEED;
import static legend.game.modding.coremod.CoreMod.INPUT_ACTION_GENERAL_TURBO;
import static legend.game.modding.coremod.CoreMod.LEGACY_WIDESCREEN_MODE_CONFIG;
import static legend.game.modding.coremod.CoreMod.RESOLUTION_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_ABERRATION_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_BLOOM_INTENSITY_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_BLOOM_RADIUS_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_BLOOM_THRESHOLD_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_BRIGHTNESS_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_DISCOLOUR_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_EDGE_WARP_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_ENABLE_CRT_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_GRILLE_OPACITY_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_NOISE_OPACITY_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_NOISE_SPEED_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_PIXELATE_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_ROLL_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_ROLL_INTENSITY_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_ROLL_SIZE_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_ROLL_SPEED_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_ROLL_VARIATION_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_SCANLINES_OPACITY_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_STATIC_INTENSITY_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_VIGNETTE_INTENSITY_CONFIG;
import static legend.game.modding.coremod.CoreMod.SHADER_VIGNETTE_OPACITY_CONFIG;

public class RenderEngine {
  // The HD Player's JFR frame events (devbridge.qualification.recordFrames) are left out: jdk.jfr is not on Android.
  private static final Logger LOGGER = LogManager.getFormatterLogger(RenderEngine.class);

  public static int legacyMode;

  private final List<RenderBatch> batches = new ArrayList<>();
  private final RenderBatch mainBatch;
  public final ScissorStack scissorStack;
  private RenderApi api;

  private Camera camera2d;
  private Camera camera3d;
  private Window window;
  private ShaderUniformBuffer transformsUniform;
  private ShaderUniformBuffer transforms2Uniform;
  private ShaderUniformBuffer lightUniform;
  private ShaderUniformBuffer projectionUniform;
  ShaderUniformBuffer scissorUniform;
  private ShaderUniformBuffer clutAnimationUniform;
  private final FloatBuffer transformsBuffer = DirectBuffers.floats(4 * 4 * 2);
  private final FloatBuffer transforms2Buffer = DirectBuffers.floats((4 * 4 + 4) * 128);
  private final FloatBuffer lightBuffer = DirectBuffers.floats((4 * 4 + 3 * 4 + 4) * 128); // 3*4 since glsl std140 means mat3's are basically 3 vec4s
  private final FloatBuffer projectionBuffer = DirectBuffers.floats(4);
  final FloatBuffer scissorBuffer = DirectBuffers.floats(4);
  private final FloatBuffer clutAnimationBuffer = DirectBuffers.floats(2 * 2 * 1024); // 2 sets of 2 vectors
  private int clutAnimationBufferIndex;
  /** The last vectors of the CLUT animations are the distances that textures have left to scroll, see battle_tmd.fsh */
  private static final int TEXTURE_SCROLL_SIZE = (1 + FrameInterpolator.MAX_TEXTURE_SCROLLS) * 4;
  private final int textureScrollOffset = this.clutAnimationBuffer.capacity() - TEXTURE_SCROLL_SIZE;
  private boolean frameSkip = true;
  private TurnOrderMod turnOrderMod;
  private boolean turnOrderModSearched;

  public static final ShaderType<SimpleShaderOptions> SIMPLE_SHADER = new ShaderType<>(
    options -> loadShader("Simple", "simple", "simple", options),
    shader -> {
      shader.bindUniformBlock("transforms", ShaderUniformBuffer.TRANSFORM);
      shader.bindUniformBlock("transforms2", ShaderUniformBuffer.TRANSFORM2);
      final ShaderUniformVec2 shiftUv = shader.uniformVec2("shiftUv");
      final ShaderUniformVec4 recolour = shader.uniformVec4("recolour");
      return () -> new SimpleShaderOptions(shiftUv, recolour);
    }
  );

  public static final ShaderType<CopyShaderOptions> COPY_SHADER = new ShaderType<>(
    options -> loadShader("Copy", "copy", "copy", options),
    shader -> {
      final ShaderUniformMat4 projection = shader.uniformMat4("projection");
      return () -> new CopyShaderOptions(projection);
    }
  );

  public static final ShaderType<ShaderOptionsStandard> STANDARD_SHADER = new ShaderType<>(
    options -> loadShader("Standard", "standard", "standard", options),
    shader -> {
      shader.use();
      shader.uniformInt("tex24").set(0);
      shader.uniformInt("tex15").set(1);
      shader.bindUniformBlock("transforms", ShaderUniformBuffer.TRANSFORM);
      shader.bindUniformBlock("transforms2", ShaderUniformBuffer.TRANSFORM2);
      shader.bindUniformBlock("lighting", ShaderUniformBuffer.LIGHTING);
      shader.bindUniformBlock("projectionInfo", ShaderUniformBuffer.PROJECTION_INFO);
      shader.bindUniformBlock("scissor", ShaderUniformBuffer.SCISSOR);
      shader.bindUniformBlock("clutAnimation", ShaderUniformBuffer.CLUT_ANIMATION);
      final ShaderUniformFloat modelIndex = shader.uniformFloat("modelIndex");
      final ShaderUniformVec3 recolour = shader.uniformVec3("recolour");
      final ShaderUniformVec2 uvOffset = shader.uniformVec2("uvOffset");
      final ShaderUniformVec2 clutOverride = shader.uniformVec2("clutOverride");
      final ShaderUniformVec2 tpageOverride = shader.uniformVec2("tpageOverride");
      final ShaderUniformFloat discardTranslucency = shader.uniformFloat("discardTranslucency");
      final ShaderUniformFloat translucency = shader.uniformFloat("translucency");
      final ShaderUniformFloat alpha = shader.uniformFloat("alpha");
      final ShaderUniformFloat useTextureAlpha = shader.uniformFloat("useTextureAlpha");
      shader.uniformInt("hdCells").set(2);
      shader.uniformInt("hdTable").set(3);
      shader.uniformInt("hdAtlas").set(4);
      shader.uniformInt("hdClut").set(5);
      final ShaderUniformInt hdOn = shader.uniformInt("hdOn");
      return () -> {
        final ShaderOptionsStandard options = new ShaderOptionsStandard(modelIndex, recolour, uvOffset, clutOverride, tpageOverride, discardTranslucency, translucency, alpha, useTextureAlpha);
        options.hdUniform(hdOn);
        return options;
      };
    }
  );

  public static final ShaderType<ShaderOptionsTmd> TMD_SHADER = new ShaderType<>(
    options -> loadShader("TMD", "tmd", "tmd", "tmd", options),
    shader -> {
      shader.use();
      shader.uniformInt("tex24").set(0);
      shader.uniformInt("tex15").set(1);
      shader.bindUniformBlock("transforms", ShaderUniformBuffer.TRANSFORM);
      shader.bindUniformBlock("transforms2", ShaderUniformBuffer.TRANSFORM2);
      shader.bindUniformBlock("lighting", ShaderUniformBuffer.LIGHTING);
      shader.bindUniformBlock("projectionInfo", ShaderUniformBuffer.PROJECTION_INFO);
      shader.bindUniformBlock("scissor", ShaderUniformBuffer.SCISSOR);
      shader.bindUniformBlock("clutAnimation", ShaderUniformBuffer.CLUT_ANIMATION);
      final ShaderUniformFloat modelIndex = shader.uniformFloat("modelIndex");
      final ShaderUniformVec3 recolour = shader.uniformVec3("recolour");
      final ShaderUniformVec2 uvOffset = shader.uniformVec2("uvOffset");
      final ShaderUniformVec2 clutOverride = shader.uniformVec2("clutOverride");
      final ShaderUniformVec2 tpageOverride = shader.uniformVec2("tpageOverride");
      final ShaderUniformFloat discardTranslucency = shader.uniformFloat("discardTranslucency");
      final ShaderUniformInt tmdTranslucency = shader.uniformInt("tmdTranslucency");
      final ShaderUniformInt usePs1Depth = shader.uniformInt("usePs1Depth");
      shader.uniformInt("hdCells").set(2);
      shader.uniformInt("hdTable").set(3);
      shader.uniformInt("hdAtlas").set(4);
      shader.uniformInt("hdClut").set(5);
      final ShaderUniformInt hdOn = shader.uniformInt("hdOn");
      return () -> {
        final ShaderOptionsTmd options = new ShaderOptionsTmd(modelIndex, recolour, uvOffset, clutOverride, tpageOverride, discardTranslucency, tmdTranslucency, usePs1Depth);
        options.hdUniform(hdOn);
        return options;
      };
    }
  );

  public static final ShaderType<ShaderOptionsBattleTmd> BATTLE_TMD_SHADER = new ShaderType<>(
    options -> loadShader("Battle TMD", "battle_tmd", "tmd", "battle_tmd", options),
    shader -> {
      shader.use();
      shader.uniformInt("tex24").set(0);
      shader.uniformInt("tex15").set(1);
      shader.bindUniformBlock("transforms", ShaderUniformBuffer.TRANSFORM);
      shader.bindUniformBlock("transforms2", ShaderUniformBuffer.TRANSFORM2);
      shader.bindUniformBlock("lighting", ShaderUniformBuffer.LIGHTING);
      shader.bindUniformBlock("projectionInfo", ShaderUniformBuffer.PROJECTION_INFO);
      shader.bindUniformBlock("scissor", ShaderUniformBuffer.SCISSOR);
      shader.bindUniformBlock("clutAnimation", ShaderUniformBuffer.CLUT_ANIMATION);
      final ShaderUniformFloat modelIndex = shader.uniformFloat("modelIndex");
      final ShaderUniformVec3 recolour = shader.uniformVec3("recolour");
      final ShaderUniformVec2 uvOffset = shader.uniformVec2("uvOffset");
      final ShaderUniformVec2 clutOverride = shader.uniformVec2("clutOverride");
      final ShaderUniformVec2 tpageOverride = shader.uniformVec2("tpageOverride");
      final ShaderUniformFloat discardTranslucency = shader.uniformFloat("discardTranslucency");
      final ShaderUniformInt tmdTranslucency = shader.uniformInt("tmdTranslucency");
      final ShaderUniformInt usePs1Depth = shader.uniformInt("usePs1Depth");
      final ShaderUniformInt ctmdFlags = shader.uniformInt("ctmdFlags");
      final ShaderUniformVec3 battleColour = shader.uniformVec3("battleColour");
      shader.uniformInt("hdCells").set(2);
      shader.uniformInt("hdTable").set(3);
      shader.uniformInt("hdAtlas").set(4);
      shader.uniformInt("hdClut").set(5);
      final ShaderUniformInt hdOn = shader.uniformInt("hdOn");
      return () -> {
        final ShaderOptionsBattleTmd options = new ShaderOptionsBattleTmd(modelIndex, recolour, uvOffset, clutOverride, tpageOverride, discardTranslucency, tmdTranslucency, usePs1Depth, ctmdFlags, battleColour);
        options.hdUniform(hdOn);
        return options;
      };
    }
  );

  public static final ShaderType<ShaderOptionsScreen> SCREEN_SHADER = new ShaderType<>(
    options -> loadShader("Post", "post", "screen", options),
    shader -> {
      final ShaderUniformInt enableCrt = shader.uniformInt("enableCrt");
      final ShaderUniformFloat time = shader.uniformFloat("time");
      final ShaderUniformFloat scanlinesOpacity = shader.uniformFloat("scanlines_opacity");
      final ShaderUniformFloat scanlinesWidth = shader.uniformFloat("scanlines_width");
      final ShaderUniformFloat grilleOpacity = shader.uniformFloat("grille_opacity");
      final ShaderUniformVec2 resolution = shader.uniformVec2("resolution");
      final ShaderUniformInt pixelate = shader.uniformInt("pixelate");
      final ShaderUniformInt roll = shader.uniformInt("roll");
      final ShaderUniformFloat rollSpeed = shader.uniformFloat("roll_speed");
      final ShaderUniformFloat rollSize = shader.uniformFloat("roll_size");
      final ShaderUniformFloat rollVariation = shader.uniformFloat("roll_variation");
      final ShaderUniformFloat distortIntensity = shader.uniformFloat("distort_intensity");
      final ShaderUniformFloat noiseOpacity = shader.uniformFloat("noise_opacity");
      final ShaderUniformFloat noiseSpeed = shader.uniformFloat("noise_speed");
      final ShaderUniformFloat staticNoiseIntensity = shader.uniformFloat("static_noise_intensity");
      final ShaderUniformFloat aberration = shader.uniformFloat("aberration");
      final ShaderUniformFloat brightness = shader.uniformFloat("brightness");
      final ShaderUniformInt discolour = shader.uniformInt("discolor");
      final ShaderUniformFloat warpAmount = shader.uniformFloat("warp_amount");
      final ShaderUniformFloat vignetteIntensity = shader.uniformFloat("vignette_intensity");
      final ShaderUniformFloat vignetteOpacity = shader.uniformFloat("vignette_opacity");
      final ShaderUniformFloat bloomIntensity = shader.uniformFloat("bloom_intensity");
      final ShaderUniformFloat bloomThreshold = shader.uniformFloat("bloom_threshold");
      final ShaderUniformFloat bloomRadius = shader.uniformFloat("bloom_radius");
      final ShaderUniformVec4 turnOrderBounds = shader.uniformVec4("turn_order_bounds");
      final ShaderUniformInt sceneLook = shader.uniformInt("sceneLook");
      final ShaderUniformInt sceneMips = shader.uniformInt("sceneMips");
      return () -> new ShaderOptionsScreen(enableCrt, time, scanlinesOpacity, scanlinesWidth, grilleOpacity, resolution, pixelate, roll, rollSpeed, rollSize, rollVariation, distortIntensity, noiseOpacity, noiseSpeed, staticNoiseIntensity, aberration, brightness, discolour, warpAmount, vignetteIntensity, vignetteOpacity, bloomIntensity, bloomThreshold, bloomRadius, turnOrderBounds, sceneLook, sceneMips);
    }
  );

  private static final int RENDER_BUFFER_COUNT = 2;
  Shader<ShaderOptionsStandard> standardShader;
  ShaderOptionsStandard standardShaderOptions;
  Shader<ShaderOptionsTmd> tmdShader;
  ShaderOptionsTmd tmdShaderOptions;
  Shader<ShaderOptionsBattleTmd> battleTmdShader;
  ShaderOptionsBattleTmd battleTmdShaderOptions;
  private final FrameBuffer[] renderBuffers = new FrameBuffer[RENDER_BUFFER_COUNT];
  private final Texture[] renderTextures = new Texture[RENDER_BUFFER_COUNT];
  private Texture depthTexture;
  private int renderBufferIndex;
  /** Set when resizing the window so that the render buffers will be resized on the next frame */
  private boolean resizeRenderBuffers;

  // Plain quads
  public final Map<Translucency, Obj> plainQuads = new EnumMap<>(Translucency.class);
  public Obj opaqueQuad;
  // Simple quads
  public Obj centredQuadOpaque;
  public Obj centredQuadBPlusF;
  public Obj centredQuadBMinusF;
  // Line box (reticles)
  public Obj lineBox;
  public Obj lineBoxBPlusF;
  // Render buffer
  public Obj renderBufferQuad;

  /** The actual width for rendering (taking into account resolution config) */
  private int renderWidth;
  /** The actual height for rendering (taking into account resolution config) */
  private int renderHeight;
  private float renderAspectRatio;

  private long lastFrame;
  private double vsyncCount;
  private final long[] frameTimes = new long[60];
  private int fpsIndex;
  private float currentFps;

  private Runnable renderCallback = () -> { };

  private static final float MOVE_SPEED = 0.96f;
  private static final float MOUSE_SPEED = 0.00175f;

  private float yaw;
  private float pitch;

  private boolean allowMovement;

  private boolean movingLeft;
  private boolean movingRight;
  private boolean movingForward;
  private boolean movingBackward;
  private boolean movingUp;
  private boolean movingDown;

  private boolean wireframeMode;

  private boolean togglePause;
  private boolean paused;
  private boolean frameAdvanceSingle;
  private boolean frameAdvance;
  private boolean reloadShaders;

  private int frameSkipIndex;

  /** Draws extra frames between game ticks (Battle/Field Frame Rate options), from Limitless Dragoon */
  private final FrameInterpolator interpolator = new FrameInterpolator();
  /** True if the frame being rendered (or the last one that was) only repeats the last tick, i.e. the game didn't run */
  private boolean interpolatedFrame;

  private final Deque<Runnable> tasks = new LinkedList<>();

  public RenderEngine() {
    this.mainBatch = new RenderBatch(this, this.lightBuffer);
    this.scissorStack = new ScissorStack(this, this.mainBatch);
  }

  public RenderApi api() {
    return this.api;
  }

  /**
   * Adds a new render batch. Batches will be rendered in the order that they are
   * added. Depth buffer is cleared between batches, so each batch will be rendered
   * on top of the previous one. Use the returned {@link RenderBatch} to queue
   * models into this batch. Render batches have their own projections, widescreen
   * config, etc. and will need to be configured separately if desired. They start
   * out with a copy of the main render batch's config when they are created.
   */
  public RenderBatch addBatch() {
    final RenderBatch batch = new RenderBatch(this, this.mainBatch, this.lightBuffer);
    this.batches.add(batch);
    return batch;
  }

  private void resetBatches() {
    this.mainBatch.reset();

    for(int i = 0; i < this.batches.size(); i++) {
      this.batches.get(i).reset();
    }
  }

  public float getNativeAspectRatio() {
    return this.mainBatch.aspectRatio;
  }

  public void setRenderMode(final EngineState.RenderMode renderMode) {
    this.mainBatch.setRenderMode(renderMode);
  }

  public EngineState.RenderMode getRenderMode() {
    return this.mainBatch.getRenderMode();
  }

  public float getWidescreenOrthoOffsetX() {
    return this.mainBatch.widescreenOrthoOffsetX;
  }

  public void setProjectionSize(final int width, final int height) {
    this.mainBatch.setProjectionSize(width, height);
    this.updateResolution();
  }

  /** Width the 2D layer (menus) covers: wider than the native width with widescreen 2D modes */
  public float getMenuWidth() {
    return this.mainBatch.getNativeWidth() + 2.0f * Math.max(0.0f, this.mainBatch.widescreenOrthoOffsetX);
  }

  private boolean narrowMenu;

  /** True while a menu is drawn for another, narrower screen: the 2D layer keeps its original 4:3 width, stretched over the render size */
  public boolean isNarrowMenu() {
    return this.narrowMenu;
  }

  public void setNarrowMenu(final boolean narrow) {
    if(this.narrowMenu != narrow) {
      this.narrowMenu = narrow;
      this.mainBatch.updateProjections();
      for(int i = 0; i < this.batches.size(); i++) {
        this.batches.get(i).updateProjections();
      }
    }
  }

  public int getNativeWidth() {
    return this.mainBatch.getNativeWidth();
  }

  public int getNativeHeight() {
    return this.mainBatch.getNativeHeight();
  }

  public int getRenderWidth() {
    return this.renderWidth;
  }

  public int getRenderHeight() {
    return this.renderHeight;
  }

  public float getRenderAspectRatio() {
    return this.renderAspectRatio;
  }

  public void setProjectionDepth(final float depth) {
    this.mainBatch.setProjectionDepth(depth);
  }

  public void updateProjections() {
    this.mainBatch.updateProjections();
  }

  public Matrix4f getPerspectiveProjection() {
    return this.mainBatch.perspectiveProjection;
  }

  public WindowEvents events() {
    return this.window.events();
  }

  public Window window() {
    return this.window;
  }

  public Camera camera() {
    return this.camera3d;
  }

  public int getVsyncCount() {
    return (int)this.vsyncCount;
  }

  public float getCurrentFps() {
    return this.currentFps;
  }

  public Runnable setRenderCallback(final Runnable renderCallback) {
    final Runnable oldCallback = this.renderCallback;
    this.renderCallback = renderCallback;
    return oldCallback;
  }

  /** The batch the game queues into (for the world-map sea, seraphim.world) */
  public RenderBatch getMainBatch() {
    return this.mainBatch;
  }

  /** False if something needs each frame to be exactly what the game drew */
  public boolean canInterpolate() {
    return !this.paused && !this.togglePause && !this.allowMovement && legacyMode == 0;
  }

  /** Pixelation snaps 2D to whole pixels while the game queues it, in between positions would undo that */
  public boolean canInterpolateField() {
    return this.canInterpolate() && !RenderBatch.shouldSnap();
  }

  /**
   * Render this tick as several frames, blending from what was drawn last tick. Has to be called every tick, before anything is queued.
   *
   * @param fps the frame rate that the window has been set to in order to fit this many frames into a tick
   */
  public void interpolateTick(final int frames, final int fps) {
    this.interpolator.request(frames, fps);
  }

  /** Same as {@link #interpolateTick}, but for anything that isn't a battle */
  public void interpolateFieldTick(final int frames, final int fps) {
    this.interpolator.requestField(frames, fps);
  }

  /**
   * Tells interpolation where a scrolling 2D background is this tick, so that everything on top of it stays lined up. If it's a different
   * background than last tick, or if it jumped, nothing is blended.
   */
  public void interpolateScroll(final Object background, final float x, final float y) {
    this.interpolator.scroll(background, x, y);
  }

  /** Smooths out part of a texture being scrolled vertically in VRAM, see {@link FrameInterpolator#scrollTexture} */
  public void interpolateTextureScroll(final int x, final int y, final int w, final int h, final int rows, final int ticks) {
    this.interpolator.scrollTexture(x, y, w, h, rows, ticks);
  }

  /** True if the last frame didn't tick the game, meaning that input hasn't been seen by it yet */
  public boolean isInterpolatedFrame() {
    return this.interpolatedFrame;
  }

  /** Marks everything queued by {@code render} as belonging to {@code owner} so that its motion can be smoothed */
  public void renderInterpolated(final Object owner, final InterpolationMode mode, final Runnable render) {
    if(!this.interpolator.isRequested()) {
      render.run();
      return;
    }

    final int firstModel = this.mainBatch.modelPool.size();
    final int firstOrtho = this.mainBatch.orthoPool.size();

    render.run();

    setInterpolationOwner(this.mainBatch.modelPool, firstModel, owner, mode);
    setInterpolationOwner(this.mainBatch.orthoPool, firstOrtho, owner, mode);
  }

  private static void setInterpolationOwner(final QueuePool<QueuedModel<?, ?>> pool, final int first, final Object owner, final InterpolationMode mode) {
    for(int i = first; i < pool.size(); i++) {
      final QueuedModel<?, ?> model = pool.get(i);
      model.interpolationOwner = owner;
      model.interpolationMode = mode;
    }
  }

  public void delete() {
    ShaderManager.delete();
    Obj.setShouldLog(false);
    Obj.clearObjList(true);
    Obj.setShouldLog(true);
    Texture.setShouldLog(false);
    Texture.clearTextureList(true);
    Texture.setShouldLog(true);
  }

  public static <Options extends ShaderOptions> Shader<Options> loadShader(final String name, final String vsh, final String fsh, final Function<Shader<Options>, Supplier<Options>> options) {
    try {
      return RENDERER.api.makeShader(name, Paths.get("gfx/shaders/" + vsh + ".vsh"), Paths.get("gfx/shaders/" + fsh + ".fsh"), options);
    } catch(final IOException e) {
      throw new RuntimeException(e);
    }
  }

  public static <Options extends ShaderOptions> Shader<Options> loadShader(final String name, final String vsh, final String gsh, final String fsh, final Function<Shader<Options>, Supplier<Options>> options) {
    try {
      return RENDERER.api.makeShader(name, Paths.get("gfx/shaders/" + vsh + ".vsh"), Paths.get("gfx/shaders/" + gsh + ".gsh"), Paths.get("gfx/shaders/" + fsh + ".fsh"), options);
    } catch(final IOException e) {
      throw new RuntimeException(e);
    }
  }

  public Texture getLastFrame() {
    return this.renderTextures[Math.floorMod(this.renderBufferIndex - 1, RENDER_BUFFER_COUNT)];
  }

  /** Submit a task to be run at the start of the next frame */
  public void addTask(final Runnable task) {
    synchronized(this.tasks) {
      this.tasks.push(task);
    }
  }

  public void init() {
    this.camera2d = new BasicCamera(0.0f, 0.0f);
    this.camera3d = new QuaternionCamera(0.0f, 0.0f, 0.0f);
    PLATFORM.setDefaultFullscreen(CONFIG.getConfig(CoreMod.FULLSCREEN_CONFIG.get()));
    this.window = PLATFORM.addWindow("Severed Chains " + Version.FULL_VERSION, Config.windowWidth(), Config.windowHeight());
    this.window.events().onClose(PLATFORM::stop);
    this.window.setFpsLimit(60);
    PLATFORM.setInputTickRate(60);

    this.api = this.window.getRenderApi();
    this.api.init();

    this.window.events().onResize(this::onResize);

    this.window.events().onMouseMove(this::onMouseMove);
    this.window.events().onKeyPress(this::onKeyPress);
    this.window.events().onInputActionPressed(this::onInputActionPressed);
    this.window.events().onInputActionReleased(this::onInputActionReleased);

    ShaderManager.addShader(SIMPLE_SHADER);
    ShaderManager.addShader(COPY_SHADER);
    final Shader<ShaderOptionsScreen> screenShader = ShaderManager.addShader(SCREEN_SHADER);
    final ShaderOptionsScreen screenShaderOptions = screenShader.makeOptions();
    this.standardShader = ShaderManager.addShader(STANDARD_SHADER);
    this.standardShaderOptions = this.standardShader.makeOptions();
    this.tmdShader = ShaderManager.addShader(TMD_SHADER);
    this.tmdShaderOptions = this.tmdShader.makeOptions();
    this.battleTmdShader = ShaderManager.addShader(BATTLE_TMD_SHADER);
    this.battleTmdShaderOptions = this.battleTmdShader.makeOptions();

    this.transformsUniform = this.api.makeUniformBuffer((long)this.transformsBuffer.capacity() * Float.BYTES, ShaderUniformBuffer.TRANSFORM);
    this.transforms2Uniform = ShaderManager.addUniformBuffer("transforms2", this.api.makeUniformBuffer((long)this.transforms2Buffer.capacity() * Float.BYTES, ShaderUniformBuffer.TRANSFORM2));
    this.lightUniform = ShaderManager.addUniformBuffer("lighting", this.api.makeUniformBuffer((long)this.lightBuffer.capacity() * Float.BYTES, ShaderUniformBuffer.LIGHTING));
    this.projectionUniform = ShaderManager.addUniformBuffer("projectionInfo", this.api.makeUniformBuffer((long)this.projectionBuffer.capacity() * Float.BYTES, ShaderUniformBuffer.PROJECTION_INFO));
    this.scissorUniform = ShaderManager.addUniformBuffer("scissor", this.api.makeUniformBuffer((long)this.scissorBuffer.capacity() * Float.BYTES, ShaderUniformBuffer.SCISSOR));
    this.clutAnimationUniform = ShaderManager.addUniformBuffer("clutAnimation", this.api.makeUniformBuffer((long)this.clutAnimationBuffer.capacity() * Float.BYTES, ShaderUniformBuffer.CLUT_ANIMATION));

    final Mesh postQuad = this.api.makeMesh("Screen quad", VertexOrder.TRIANGLES, new float[] {
      -1.0f, -1.0f,  0.0f, 0.0f,
       1.0f, -1.0f,  1.0f, 0.0f,
      -1.0f,  1.0f,  0.0f, 1.0f,
       1.0f,  1.0f,  1.0f, 1.0f,
    }, new int[] {
      0, 3, 2,
      0, 1, 3,
    });

    postQuad.attribute(0, 0L, 2, 4);
    postQuad.attribute(1, 2L, 2, 4);

    // Build fullscreen fade quads
    for(final Translucency translucency : Translucency.FOR_RENDERING) {
      final Obj obj = new QuadBuilder("Plain Quad " + translucency)
        .translucency(translucency)
        .size(1.0f, 1.0f)
        .build();
      obj.persistent = true;

      this.plainQuads.put(translucency, obj);
    }

    this.opaqueQuad = new QuadBuilder("Plain Quad Opaque")
      .monochrome(1.0f)
      .size(1.0f, 1.0f)
      .build();
    this.opaqueQuad.persistent = true;

    this.centredQuadOpaque = new QuadBuilder("Centred Quad Opaque")
      .monochrome(1.0f)
      .pos(-0.5f, -0.5f, 0.0f)
      .size(1.0f, 1.0f)
      .build();
    this.centredQuadOpaque.persistent = true;

    this.centredQuadBPlusF = new QuadBuilder("Centred Quad B+F")
      .translucency(Translucency.B_PLUS_F)
      .monochrome(1.0f)
      .pos(-0.5f, -0.5f, 0.0f)
      .size(1.0f, 1.0f)
      .build();
    this.centredQuadBPlusF.persistent = true;

    this.centredQuadBMinusF = new QuadBuilder("Centred Quad B-F")
      .translucency(Translucency.B_MINUS_F)
      .monochrome(1.0f)
      .pos(-0.5f, -0.5f, 0.0f)
      .size(1.0f, 1.0f)
      .build();
    this.centredQuadBMinusF.persistent = true;

    this.lineBox = new LineBuilder("Line Box")
      .pos(-0.5f, -0.5f, 0.0f)
      .pos( 0.5f, -0.5f, 0.0f)
      .pos( 0.5f,  0.5f, 0.0f)
      .pos(-0.5f,  0.5f, 0.0f)
      .closed()
      .build();
    this.lineBox.persistent = true;

    this.lineBoxBPlusF = new LineBuilder("Line Box (B+F)")
      .translucency(Translucency.B_PLUS_F)
      .pos(-0.5f, -0.5f, 0.0f)
      .pos( 0.5f, -0.5f, 0.0f)
      .pos( 0.5f,  0.5f, 0.0f)
      .pos(-0.5f,  0.5f, 0.0f)
      .closed()
      .build();
    this.lineBoxBPlusF.persistent = true;

    this.renderBufferQuad = new QuadBuilder("Render buffer")
      .bpp(Bpp.BITS_24)
      .size(1.0f, 1.0f)
      .uv(0.0f, 1.0f)
      .uvSize(1.0f, -1.0f)
      .build();
    this.renderBufferQuad.persistent = true;

    this.window.events().onDraw(() -> {
      this.dropLateFrames();
      this.interpolatedFrame = !this.paused && this.interpolator.hasPendingFrame();

      // Tasks may change things that are still queued for rendering
      if(!this.interpolatedFrame) {
        synchronized(this.tasks) {
          Runnable task;
          while((task = this.tasks.poll()) != null) {
            task.run();
          }
        }
      }

      if(this.resizeRenderBuffers) {
        this.resizeRenderBuffers = false;
        this.resizeRenderBuffers();
      }

      if(this.frameSkipIndex == 0) {
        this.pre();
      }

      if(this.interpolatedFrame) {
        this.interpolator.nextFrame();
      } else {
        this.tickFrame();
      }

      if(legacyMode == 0) {
        // Gross hack bro
        if(currentEngineState_8004dd04 instanceof final Battle battle && battle._800c6930 != null) {
          this.battleTmdShader.use();
          this.battleTmdShaderOptions.battleColour(battle._800c6930.colour_00);
        }

        this.renderBuffers[this.renderBufferIndex].bind();

        if(this.frameSkipIndex == 0) {
          this.api.clear(true, false, false);

          this.interpolator.apply(this.mainBatch, this.camera3d);
          this.uploadTextureScrolls();

          // Render batches
          for(int i = 0; i < this.batches.size(); i++) {
            final RenderBatch batch = this.batches.get(i);
            this.renderBatch(batch);
          }

          this.renderBatch(this.mainBatch);
          this.renderBuffers[this.renderBufferIndex].resolve();

          this.interpolator.restoreCamera(this.mainBatch, this.camera3d);
        }

        this.api.wireframe(false);

        // set render states
        this.api.disableDepthTest();
        this.api.translucency(null);

        // bind backbuffer
        this.api.unbindFramebuffer();
        this.api.clear(false, true, false);

        // use screen shader
        screenShader.use();

        final boolean enableCrt = CONFIG.getConfig(SHADER_ENABLE_CRT_CONFIG.get());
        screenShaderOptions.enableCrt(enableCrt);
        final SceneLook look = this.sceneLook();
        screenShaderOptions.sceneLook(look);
        // Soft spreads lamp and fire light from small copies of the picture; made here, after the scene was drawn
        screenShaderOptions.sceneMips(this.renderTextures[this.renderBufferIndex].mipmaps(look == SceneLook.SOFT && !enableCrt));

        if(enableCrt) {
          screenShaderOptions.enableCrt(true);
          screenShaderOptions.time((float)this.vsyncCount / 1000.0f);
          screenShaderOptions.scanlinesOpacity(CONFIG.getConfig(SHADER_SCANLINES_OPACITY_CONFIG.get()));
          screenShaderOptions.grilleOpacity(CONFIG.getConfig(SHADER_GRILLE_OPACITY_CONFIG.get()));
          final PixelateMode pixelateMode = CONFIG.getConfig(SHADER_PIXELATE_CONFIG.get());
          screenShaderOptions.pixelate(pixelateMode != PixelateMode.NONE);

          final float resWidth;
          final float resHeight;
          switch(pixelateMode) {
            case P240 -> {
              resHeight = 240.0f;
              resWidth = resHeight * ((float)this.window.getWidth() / Math.max(1, this.window.getHeight()));
            }
            case P480 -> {
              resHeight = 480.0f;
              resWidth = resHeight * ((float)this.window.getWidth() / Math.max(1, this.window.getHeight()));
            }
            case P720 -> {
              resHeight = 720.0f;
              resWidth = resHeight * ((float)this.window.getWidth() / Math.max(1, this.window.getHeight()));
            }
            case NATIVE_1_4 -> {
              resWidth = this.window.getWidth() / 4.0f;
              resHeight = this.window.getHeight() / 4.0f;
            }
            case NATIVE_1_3 -> {
              resWidth = this.window.getWidth() / 3.0f;
              resHeight = this.window.getHeight() / 3.0f;
            }
            case NATIVE_1_2 -> {
              resWidth = this.window.getWidth() / 2.0f;
              resHeight = this.window.getHeight() / 2.0f;
            }
            default -> {
              resWidth = this.window.getWidth() / 2.0f;
              resHeight = this.window.getHeight() / 1.5f;
            }
          }
          screenShaderOptions.resolution(resWidth, resHeight);
          screenShaderOptions.roll(CONFIG.getConfig(SHADER_ROLL_CONFIG.get()));
          screenShaderOptions.rollSpeed(CONFIG.getConfig(SHADER_ROLL_SPEED_CONFIG.get()));
          screenShaderOptions.rollSize(CONFIG.getConfig(SHADER_ROLL_SIZE_CONFIG.get()));
          screenShaderOptions.rollVariation(CONFIG.getConfig(SHADER_ROLL_VARIATION_CONFIG.get()));
          screenShaderOptions.distortionIntensity(CONFIG.getConfig(SHADER_ROLL_INTENSITY_CONFIG.get()) / 10.0f);
          screenShaderOptions.noiseOpacity(CONFIG.getConfig(SHADER_NOISE_OPACITY_CONFIG.get()));
          screenShaderOptions.noiseSpeed(CONFIG.getConfig(SHADER_NOISE_SPEED_CONFIG.get()));
          screenShaderOptions.staticIntensity(CONFIG.getConfig(SHADER_STATIC_INTENSITY_CONFIG.get()) / 10.0f);
          screenShaderOptions.aberration(CONFIG.getConfig(SHADER_ABERRATION_CONFIG.get()) / 10.0f);
          screenShaderOptions.brightness(CONFIG.getConfig(SHADER_BRIGHTNESS_CONFIG.get()));
          screenShaderOptions.discolour(CONFIG.getConfig(SHADER_DISCOLOUR_CONFIG.get()));
          screenShaderOptions.warpAmount(CONFIG.getConfig(SHADER_EDGE_WARP_CONFIG.get()));
          screenShaderOptions.vignetteIntensity(CONFIG.getConfig(SHADER_VIGNETTE_INTENSITY_CONFIG.get()));
          screenShaderOptions.vignetteOpacity(CONFIG.getConfig(SHADER_VIGNETTE_OPACITY_CONFIG.get()));
          screenShaderOptions.bloomIntensity(CONFIG.getConfig(SHADER_BLOOM_INTENSITY_CONFIG.get()));
          screenShaderOptions.bloomThreshold(CONFIG.getConfig(SHADER_BLOOM_THRESHOLD_CONFIG.get()));
          screenShaderOptions.bloomRadius(CONFIG.getConfig(SHADER_BLOOM_RADIUS_CONFIG.get()));
          if(this.turnOrderMod == null && !this.turnOrderModSearched && currentEngineState_8004dd04 instanceof legend.game.combat.Battle) {
            this.turnOrderModSearched = true;
            for(final var container : MODS.getLoadedMods()) {
              if(container.mod instanceof TurnOrderMod) {
                this.turnOrderMod = (TurnOrderMod)container.mod;
                break;
              }
            }
          }

          if(this.turnOrderMod != null && this.turnOrderMod.isVisible() && currentEngineState_8004dd04 instanceof final legend.game.combat.Battle battle && !battle.isBattleDisabled() && CONFIG.getConfig(legend.turnorder.TurnOrderConfigs.SHOW_TURN_ORDER.get())) {
            final float xOffset = this.getWidescreenOrthoOffsetX();
            final float minX = 3.5f / (320.0f + xOffset);
            final float maxX = (3.5f + this.turnOrderMod.getCurrentWidth()) / (320.0f + xOffset);
            final float minY = (240.0f - 4.0f - this.turnOrderMod.getCurrentHeight()) / 240.0f;
            final float maxY = (240.0f - 4.0f) / 240.0f;
            screenShaderOptions.turnOrderBounds(minX, minY, maxX, maxY);
          } else {
            screenShaderOptions.turnOrderBounds(0.0f, 0.0f, 0.0f, 0.0f);
          }
        }

        // draw final screen quad
        this.api.viewport(0, 0, this.window.getWidth(), this.window.getHeight());
        this.renderTextures[this.renderBufferIndex].use();
        postQuad.draw();

        // If we don't unbind the framebuffer textures, window resizing will crash since it has to resize the framebuffer
        this.api.unbindTexture();
      }

      // If we're paused, don't reset the pool so that we keep rendering the same scene over and over again
      if(!this.paused) {
        // If there are more frames to render for this tick, everything that was queued has to stay around. The render buffer doesn't change
        // either, both because what's queued may be using the other one as a texture and so that getLastFrame always returns a finished tick.
        if(!this.interpolator.hasPendingFrame()) {
          this.endTick();
        }

        final long frameTime = System.nanoTime() - this.lastFrame;
        this.lastFrame = System.nanoTime();
        this.vsyncCount += 60.0d * Config.getGameSpeedMultiplier() / Math.max(1, this.window.getFpsLimit());

        final int fpsLimit = Math.max(1, RENDERER.window().getFpsLimit() / Config.getGameSpeedMultiplier());
        final int sampleCount = Math.min(fpsLimit, this.frameTimes.length);
        this.frameTimes[this.fpsIndex % this.frameTimes.length] = frameTime;
        this.fpsIndex = (this.fpsIndex + 1) % sampleCount;

        if(this.fpsIndex == 0) {
          long avg = 0L;
          for(int i = 0; i < sampleCount; i++) {
            avg += this.frameTimes[i];
          }

          if(avg > 0L) {
            this.currentFps = 1_000_000_000.0f * sampleCount / avg;
          }

          if(!Version.isRelease()) {
            RENDERER.window().setTitle("Severed Chains %s - FPS: %.2f/%d scale: %.2f res: %dx%d".formatted(Version.FULL_VERSION, this.currentFps, fpsLimit, RENDERER.getRenderHeight() / 240.0f, this.getNativeWidth(), this.getNativeHeight()));
          }
        }
      }

      if(this.reloadShaders) {
        this.reloadShaders = false;
        LOGGER.info("Reloading shaders");

        try {
          ShaderManager.reload();
        } catch(final IOException e) {
          LOGGER.error("Failed to reload shaders", e);
        }
      }

      this.handleMovement();
    });
  }

  private void uploadTextureScrolls() {
    this.interpolator.storeTextureScrolls(this.clutAnimationBuffer, this.textureScrollOffset);

    try {
      this.clutAnimationBuffer.position(this.textureScrollOffset);
      this.clutAnimationUniform.set((long)this.textureScrollOffset * Float.BYTES, this.clutAnimationBuffer);
    } finally {
      this.clutAnimationBuffer.clear();
    }
  }

  /** If we can't render fast enough, drop in-between frames instead of slowing down the game */
  private void dropLateFrames() {
    while(!this.paused && this.interpolator.hasPendingFrame() && this.window.skipLateFrame()) {
      this.interpolator.nextFrame();

      if(!this.interpolator.hasPendingFrame()) {
        this.endTick();
      }
    }
  }

  /** Throws away everything that was queued by the last tick once it's been rendered */
  private void endTick() {
    if(this.frameSkipIndex == 0) {
      this.resetBatches();

      // Delete stuff marked for deletion
      Obj.deleteObjects();
      Texture.deleteTextures();

      this.scissorStack.reset();
    }

    if(this.frameSkip) {
      if(this.frameSkipIndex == Config.getGameSpeedMultiplier() - 1) {
        this.renderBufferIndex = (this.renderBufferIndex + 1) % RENDER_BUFFER_COUNT;
      }

      this.frameSkipIndex = (this.frameSkipIndex + 1) % Config.getGameSpeedMultiplier();
    } else {
      this.renderBufferIndex = (this.renderBufferIndex + 1) % RENDER_BUFFER_COUNT;
      this.frameSkipIndex = 0;
    }
  }

  /** Runs the game and queues up everything that it draws */
  private void tickFrame() {
    EVENTS.clearStaleRefs();

    if(this.togglePause) {
      this.togglePause = false;
      this.paused = !this.paused;

      if(!this.paused) {
        this.frameAdvanceSingle = false;
        this.frameAdvance = false;
        this.resetBatches();

        // Delete stuff marked for deletion
        Obj.deleteObjects();
        Texture.deleteTextures();

        this.scissorStack.reset();
      } else {
        this.renderFrame();
      }
    }

    if(this.frameAdvanceSingle || this.frameAdvance) {
      // Delete stuff marked for deletion
      Obj.deleteObjects();
      Texture.deleteTextures();

      this.scissorStack.reset();

      this.renderBufferIndex = (this.renderBufferIndex + 1) % RENDER_BUFFER_COUNT;
      this.resetBatches();
      this.renderFrame();

      if(this.frameAdvanceSingle) {
        this.frameAdvanceSingle = false;
      }
    }

    if(!this.paused) {
      if(this.frameSkipIndex == 0) {
        for(int i = 0; i < this.batches.size(); i++) {
          this.batches.get(i).modelPool.ignoreQueues = false;
          this.batches.get(i).orthoPool.ignoreQueues = false;
        }

        this.mainBatch.modelPool.ignoreQueues = false;
        this.mainBatch.orthoPool.ignoreQueues = false;
      } else {
        for(int i = 0; i < this.batches.size(); i++) {
          this.batches.get(i).modelPool.ignoreQueues = true;
          this.batches.get(i).orthoPool.ignoreQueues = true;
        }

        this.mainBatch.modelPool.ignoreQueues = true;
        this.mainBatch.orthoPool.ignoreQueues = true;
      }

      this.renderFrame();
      GameOverlay.drawNotifications();
      GameOverlay.drawFps();
    }

    if(this.paused) {
      this.interpolator.reset();
    } else {
      this.interpolator.setScene(currentEngineState_8004dd04);
      this.interpolator.capture(this.mainBatch, this.batches, this.camera3d, this.window.getFpsLimit());
    }
  }

  private void renderFrame() {
    // Reset CLUT animations
    this.clutAnimationBufferIndex = 0;

    // Run game callback
    this.renderCallback.run();

    // Upload CLUT animations (the vectors from textureScrollOffset on belong to texture scrolling)
    if(this.clutAnimationBufferIndex < this.textureScrollOffset) {
      this.clutAnimationBuffer.put(this.clutAnimationBufferIndex, -1);
    }
    this.clutAnimationUniform.set(this.clutAnimationBuffer);
  }

  private void renderBatch(final RenderBatch batch) {
    if(batch.needsSorting) {
      this.sortPerspectivePool(batch.modelPool);
      this.sortOrthoPool(batch.orthoPool);
      batch.needsSorting = false;
    }

    final boolean widescreen = batch.getRenderMode() == EngineState.RenderMode.PERSPECTIVE
      && CoreMod.ALLOW_WIDESCREEN_CONFIG.isValid()
      && CONFIG.getConfig(CoreMod.ALLOW_WIDESCREEN_CONFIG.get())
      || batch.getRenderMode() == EngineState.RenderMode.LEGACY
      && CoreMod.LEGACY_WIDESCREEN_MODE_CONFIG.isValid()
      && CONFIG.getConfig(CoreMod.LEGACY_WIDESCREEN_MODE_CONFIG.get()) == SubmapWidescreenMode.EXPANDED;
    final boolean forced4By3 = batch.getRenderMode() == EngineState.RenderMode.LEGACY
      && CONFIG.getConfig(CoreMod.LEGACY_WIDESCREEN_MODE_CONFIG.get()) == SubmapWidescreenMode.FORCED_4_3;
    this.api.initBatch(widescreen, forced4By3, batch.nativeWidth, batch.nativeHeight,
      batch.expectedWidth, batch.widescreenOrthoOffsetX);
    this.api.clear(false, true, false);

    this.api.wireframe(this.wireframeMode);
    this.setProjectionMode(batch, ProjectionMode._3D);
    this.renderPool(batch.modelPool, true);

    this.api.wireframe(false);
    this.setProjectionMode(batch, ProjectionMode._2D);
    this.renderPool(batch.orthoPool, false);

    this.api.wireframe(this.wireframeMode);
    this.setProjectionMode(batch, ProjectionMode._3D);
    this.renderPoolTranslucent(batch.modelPool);

    this.api.wireframe(false);
    this.setProjectionMode(batch, ProjectionMode._2D);
    this.renderPoolTranslucent(batch.orthoPool);
  }

  private void renderPool(final QueuePool<QueuedModel<?, ?>> pool, final boolean backFaceCulling) {
    if(pool.isEmpty()) {
      return;
    }

    this.api.translucency(null);
    this.api.backfaceCulling(backFaceCulling);

    for(int i = 0; i < pool.size(); i++) {
      final int modelIndex = i & 0x7f;

      // Load the next 128 model transforms into the buffers
      if(modelIndex == 0) {
        for(int storeIndex = 0; storeIndex < Math.min(128, pool.size() - i); storeIndex++) {
          pool.get(i + storeIndex).storeTransforms(storeIndex, this.transforms2Buffer);
        }

        this.transforms2Uniform.set(this.transforms2Buffer);
        this.lightUniform.set(this.lightBuffer);
      }

      final QueuedModel<?, ?> entry = pool.get(i);
      entry.useShader(modelIndex, 1);
      this.api.enableDepthTest(entry.opaqueDepthComparator);

      this.api.scissor(entry.worldScissor(), entry.modelScissor(),
        this.scissorBuffer, this.scissorUniform);

      for(int layer = 0; layer < entry.getLayers(); layer++) {
        if(entry.shouldRender(null, layer)) {
          if(backFaceCulling) {
            this.api.backfaceCulling(entry.obj.useBackfaceCulling());
          }

          entry.useTexture();
          entry.render(null, layer);
        }

        // First pass of translucency rendering - renders opaque pixels with translucency bit not set for translucent primitives (note: does not apply to 24bpp textures)
        if(entry.hasTranslucency(layer)) {
          for(int translucencyIndex = 0; translucencyIndex < Translucency.FOR_RENDERING.length; translucencyIndex++) {
            final Translucency translucency = Translucency.FOR_RENDERING[translucencyIndex];

            if(entry.shouldRender(translucency, layer)) {
              this.api.backfaceCulling(false);
              entry.useTexture();
              entry.render(translucency, layer);
            }
          }
        }
      }
    }
  }

  private void renderPoolTranslucent(final QueuePool<QueuedModel<?, ?>> pool) {
    if(pool.isEmpty()) {
      return;
    }

    this.api.backfaceCulling(false);

    for(int i = 0; i < pool.size(); i++) {
      final int modelIndex = i & 0x7f;

      // Load the next 128 model transforms into the buffers
      if(modelIndex == 0) {
        for(int storeIndex = 0; storeIndex < Math.min(128, pool.size() - i); storeIndex++) {
          pool.get(i + storeIndex).storeTransforms(storeIndex, this.transforms2Buffer);
        }

        this.transforms2Uniform.set(this.transforms2Buffer);
        this.lightUniform.set(this.lightBuffer);
      }

      final QueuedModel<?, ?> entry = pool.get(i);

      if(entry.hasTranslucency()) {
        entry.useShader(modelIndex, 2);
        this.api.enableDepthTest(entry.translucentDepthComparator);
        this.api.scissor(entry.worldScissor(), entry.modelScissor(),
          this.scissorBuffer, this.scissorUniform);
        entry.useTexture();

        for(int layer = 0; layer < entry.getLayers(); layer++) {
          if(entry.shouldRender(Translucency.HALF_B_PLUS_HALF_F, layer)) {
            this.api.translucency(Translucency.HALF_B_PLUS_HALF_F);
            entry.render(Translucency.HALF_B_PLUS_HALF_F, layer);
          }

          if(entry.shouldRender(Translucency.B_PLUS_F, layer)) {
            this.api.translucency(Translucency.B_PLUS_F);
            entry.render(Translucency.B_PLUS_F, layer);
          }

          if(entry.shouldRender(Translucency.B_MINUS_F, layer)) {
            this.api.translucency(Translucency.B_MINUS_F);
            entry.render(Translucency.B_MINUS_F, layer);
          }

          if(entry.shouldRender(Translucency.B_PLUS_QUARTER_F, layer)) {
            this.api.translucency(Translucency.B_PLUS_F);
            entry.render(Translucency.B_PLUS_QUARTER_F, layer);
          }
        }
      }
    }
  }

  public void addClutAnimation(final int originalX, final int originalY, final int replacementX, final int replacementY) {
    legend.core.gpu.HdVram.wantClut(replacementX, replacementY);
    // Reserve one 4-float slot for the -1 sentinel read by the shader
    if(this.clutAnimationBufferIndex + 4 >= this.textureScrollOffset) {
      LOGGER.warn("CLUT animation buffer full (%d entries); dropping animation (%d, %d) -> (%d, %d)", this.textureScrollOffset / 4 - 1, originalX, originalY, replacementX, replacementY);
      return;
    }
    this.clutAnimationBuffer.put(this.clutAnimationBufferIndex++, originalX);
    this.clutAnimationBuffer.put(this.clutAnimationBufferIndex++, originalY);
    this.clutAnimationBuffer.put(this.clutAnimationBufferIndex++, replacementX);
    this.clutAnimationBuffer.put(this.clutAnimationBufferIndex++, replacementY);
  }

  /** Duplicates the passed in texture into a new texture. New texture must be deleted by the caller. Can only be called on the render thread. */
  public Texture copyTexture(final String copyName, final Texture texture) {
    final String name = "Texture copier " + texture.name + " -> " + copyName;
    final Texture copy = Texture.copyAttributesFrom(copyName, texture);
    final FrameBuffer buffer = FrameBuffer.create(name, builder -> builder.attachment(FrameBufferAttachmentType.COLOUR, copy));
    final Shader<CopyShaderOptions> shader = ShaderManager.getShader(COPY_SHADER);
    final CopyShaderOptions options = shader.makeOptions();

    final int w = texture.width;
    final int h = texture.height;

    this.api.translucency(null);
    this.api.backfaceCulling(false);
    this.api.disableDepthTest();

    buffer.bind();
    texture.use();

    this.api.viewport(0, 0, w, h);
    options.projection.ortho2DLH(0.0f, w, 0.0f, h);
    shader.use();
    options.apply();

    final Mesh mesh = this.api.makeMesh(name, VertexOrder.TRIANGLE_STRIP, new float[] {
      0, 0, 0, 0,
      0, h, 0, 1,
      w, 0, 1, 0,
      w, h, 1, 1,
    }, 4);
    mesh.attribute(0, 0L, 2, 4);
    mesh.attribute(1, 2L, 2, 4);
    mesh.draw();
    mesh.delete();
    buffer.delete();

    return copy;
  }

  private void handleMovement() {
    if(this.movingLeft) {
      this.camera3d.strafe(-MOVE_SPEED * 200);
      this.camera3d.getView().get3x3(worldToScreenMatrix_800c3548);
      this.camera3d.getView().getTranslation(worldToScreenMatrix_800c3548.transfer);
    }

    if(this.movingRight) {
      this.camera3d.strafe(MOVE_SPEED * 200);
      this.camera3d.getView().get3x3(worldToScreenMatrix_800c3548);
      this.camera3d.getView().getTranslation(worldToScreenMatrix_800c3548.transfer);
    }

    if(this.movingForward) {
      this.camera3d.move(-MOVE_SPEED * 200);
      this.camera3d.getView().get3x3(worldToScreenMatrix_800c3548);
      this.camera3d.getView().getTranslation(worldToScreenMatrix_800c3548.transfer);
    }

    if(this.movingBackward) {
      this.camera3d.move(MOVE_SPEED * 200);
      this.camera3d.getView().get3x3(worldToScreenMatrix_800c3548);
      this.camera3d.getView().getTranslation(worldToScreenMatrix_800c3548.transfer);
    }

    if(this.movingUp) {
      this.camera3d.jump(-MOVE_SPEED * 200);
      this.camera3d.getView().get3x3(worldToScreenMatrix_800c3548);
      this.camera3d.getView().getTranslation(worldToScreenMatrix_800c3548.transfer);
    }

    if(this.movingDown) {
      this.camera3d.jump(MOVE_SPEED * 200);
      this.camera3d.getView().get3x3(worldToScreenMatrix_800c3548);
      this.camera3d.getView().getTranslation(worldToScreenMatrix_800c3548.transfer);
    }
  }

  /**
   * @param transforms Matrix used for transforms, contents will be overwritten
   */
  public QueuedModelStandard queueLine(final Matrix4f transforms, final float z, final Vector2f p0, final Vector2f p1) {
    return this.queueLine(this.opaqueQuad, transforms, z, p0, p1);
  }

  /**
   * @param transforms Matrix used for transforms, contents will be overwritten
   */
  public QueuedModelStandard queueLine(final Obj obj, final Matrix4f transforms, final float z, final Vector2f p0, final Vector2f p1) {
    final float dx = p0.x - p1.x;
    final float dy = p0.y - p1.y;
    final float angle = MathHelper.HALF_PI + MathHelper.atan2(dy, dx);
    final float length = (float)Math.sqrt(dx * dx + dy * dy);

    transforms.translation(p0.x + this.mainBatch.widescreenOrthoOffsetX, p0.y, z);
    transforms.rotateZ(angle);
    transforms.scale(1.0f, length, 1.0f);
    return this.queueOrthoModel(obj, transforms, QueuedModelStandard.class);
  }

  public void setProjectionMode(final ProjectionMode projectionMode) {
    this.setProjectionMode(this.mainBatch, projectionMode);
  }

  public void setProjectionMode(final RenderBatch batch, final ProjectionMode projectionMode) {
    final boolean highQualityProjection = batch.renderMode == EngineState.RenderMode.PERSPECTIVE;

    // znear
    this.projectionBuffer.put(0, 0.0f);

    // zfar
    this.projectionBuffer.put(1, GTE.getProjectionPlaneDistance());

    // zdiff
    if(highQualityProjection) {
      this.projectionBuffer.put(2, 1.0f / 1000000.0f);
    } else {
      this.projectionBuffer.put(2, 1.0f / GTE.getProjectionPlaneDistance());
    }

    switch(projectionMode) {
      case _2D -> {
        this.api.backfaceCulling(false);
        this.setTransforms(this.camera2d, batch.orthographicProjection);
        this.projectionBuffer.put(3, 0.0f); // Projection mode: ortho
      }

      case _3D -> {
        this.api.backfaceCulling(true);
        this.setTransforms(this.camera3d, batch.perspectiveProjection);

        if(highQualityProjection) {
          this.projectionBuffer.put(3, 2.0f); // projection mode: high quality perspective
        } else {
          this.projectionBuffer.put(3, 1.0f); // projection mode: PS1 perspective
        }
      }
    }

    this.projectionUniform.set(this.projectionBuffer);
  }

  private void setTransforms(final Camera camera, final Matrix4f projection) {
    camera.get(this.transformsBuffer);
    projection.get(16, this.transformsBuffer);
    this.transformsUniform.set(this.transformsBuffer);
  }

  private final Comparator<QueuedModel<?, ?>> perspectiveTranslucencySorter = Comparator.comparingDouble((QueuedModel<?, ?> model) -> model.modelView.m32() + model.screenspaceOffset.z).reversed().thenComparingInt(model -> model.sequence);

  private final Comparator<QueuedModel<?, ?>> orthoTranslucencySorter = (a, b) -> {
    final float depthA = a.transforms.m32() + a.screenspaceOffset.z;
    final float depthB = b.transforms.m32() + b.screenspaceOffset.z;

    final int depthComparison = Float.compare(depthB, depthA);

    if(depthComparison == 0) {
      return Integer.compare(b.sequence, a.sequence);
    }

    return depthComparison;
  };

  private void sortPerspectivePool(final QueuePool<QueuedModel<?, ?>> pool) {
    // Cache modelview for sorting
    for(int i = 0; i < pool.size(); i++) {
      final QueuedModel<?, ?> model = pool.get(i);
      this.camera3d.getView().mul(model.transforms, model.modelView);
    }

    pool.sort(this.perspectiveTranslucencySorter);
  }

  private void sortOrthoPool(final QueuePool<QueuedModel<?, ?>> pool) {
    pool.sort(this.orthoTranslucencySorter);
  }

  public <T extends QueuedModel<?, ?>> T queueModel(final Obj obj, final Class<T> type) {
    return this.mainBatch.queueModel(obj, type);
  }

  public <T extends QueuedModel<?, ?>> T queueModel(final Obj obj, final MV mv, final Class<T> type) {
    return this.mainBatch.queueModel(obj, mv, type);
  }

  public <T extends QueuedModel<?, ?> & LitModel> T queueModel(final Obj obj, final MV mv, final MV lightMv, final Class<T> type) {
    return this.mainBatch.queueModel(obj, mv, lightMv, type);
  }

  public <T extends QueuedModel<?, ?>> T queueModel(final Obj obj, final Matrix4f mv, final Class<T> type) {
    return this.mainBatch.queueModel(obj, mv, type);
  }

  public <T extends QueuedModel<?, ?> & LitModel> T queueModel(final Obj obj, final Matrix4f mv, final MV lightMv, final Class<T> type) {
    return this.mainBatch.queueModel(obj, mv, lightMv, type);
  }

  public <T extends QueuedModel<?, ?>> T queueOrthoModel(final Obj obj, final Class<T> type) {
    return this.mainBatch.queueOrthoModel(obj, type);
  }

  public <T extends QueuedModel<?, ?>> T queueOrthoModel(final Obj obj, final MV mv, final Class<T> type) {
    return this.mainBatch.queueOrthoModel(obj, mv, type);
  }

  /** NOTE: you have to add widescreenOrthoOffsetX yourself */
  public <T extends QueuedModel<?, ?>> T queueOrthoModel(final Obj obj, final Matrix4f transforms, final Class<T> type) {
    return this.mainBatch.queueOrthoModel(obj, transforms, type);
  }

  private void pre() {
    if(this.mainBatch.renderMode == EngineState.RenderMode.LEGACY && CONFIG.getConfig(LEGACY_WIDESCREEN_MODE_CONFIG.get()) == SubmapWidescreenMode.FORCED_4_3) {
      final float expectedAspect = (float)this.mainBatch.nativeWidth / this.mainBatch.nativeHeight;
      final int expectedHeight = this.renderHeight;
      final int expectedWidth = Math.round(expectedHeight * expectedAspect);
      final int offset = (this.renderWidth - expectedWidth) / 2;

      this.api.viewport(offset, 0, expectedWidth, expectedHeight);
    } else {
      this.api.viewport(0, 0, this.renderWidth, this.renderHeight);
    }

    // Update global transforms (default to 3D)
    this.setProjectionMode(ProjectionMode._3D);

    // Render scene
    this.api.clear(true, true, false);
  }

  public void run() {
    this.window.show();

    this.lastFrame = System.nanoTime();

    try {
      PLATFORM.run();
    } catch(final Throwable t) {
      this.window.close();
      throw t;
    } finally {
      LOGGER.info("Shutting down...");

      try {
        Config.save();
      } catch(final IOException e) {
        System.err.println("Failed to save config");
      }
    }
  }

  /** The chosen look while playing (field, world map, battle); menus, the title screen and videos keep the original */
  /** Battery Saver option (Android); false while the options are not loaded yet */
  private static boolean batterySaver() {
    try {
      return Boolean.TRUE.equals(CONFIG.getConfig(legend.game.modding.coremod.CoreMod.BATTERY_SAVER_CONFIG.get()));
    } catch(final RuntimeException e) {
      return false;
    }
  }

  private SceneLook sceneLook() {
    final SceneLook look;
    if(batterySaver()) {
      return SceneLook.ORIGINAL;
    }
    try {
      look = CONFIG.getConfig(legend.game.modding.coremod.CoreMod.SCENE_LOOK_CONFIG.get());
    } catch(final RuntimeException e) {
      return SceneLook.ORIGINAL;
    }
    if(look == null || legend.game.Menus.whichMenu_800bdc38 != legend.game.inventory.WhichMenu.NONE_0) {
      return SceneLook.ORIGINAL;
    }
    final Object state = currentEngineState_8004dd04;
    if(state instanceof legend.game.submap.SMap || state instanceof legend.game.wmap.WMap || state instanceof legend.game.combat.Battle) {
      return look;
    }
    return SceneLook.ORIGINAL;
  }

  public void updateResolution() {
    this.onResize(this.window, this.window.getWidth(), this.window.getHeight());
  }

  private void onResize(final Window window, final int width, final int height) {
    if(width == 0 && height == 0) {
      return;
    }

    LOGGER.info("Resizing window to %dx%d", width, height);

    final Resolution res = batterySaver() ? Resolution._720 : CONFIG.getConfig(RESOLUTION_CONFIG.get());
    if(res == Resolution.NATIVE) {
      this.renderWidth = (int)(width * (this.mainBatch.nativeWidth / 320.0f));
      this.renderHeight = height;
    } else {
      this.renderWidth = (int)((float)res.verticalResolution / height * width * (this.mainBatch.nativeWidth / 320.0f));
      this.renderHeight = res.verticalResolution;
    }

    this.renderAspectRatio = (float)this.renderWidth / (float)this.renderHeight;

    // Force the internal resolution to an even multiple of 240 to fix lines in the UI
    this.renderHeight = MathHelper.nextMultiple(this.renderHeight, 240);
    this.renderWidth = (int)(this.renderHeight * this.renderAspectRatio);

    this.api.resize(this.renderWidth, this.renderHeight);

    // Projections
    this.updateProjections();

    this.resizeRenderBuffers = true;
  }

  private void resizeRenderBuffers() {
    for(int i = 0; i < this.batches.size(); i++) {
      this.batches.get(i).updateProjections();
    }

    // Textures
    for(int i = 0; i < this.renderTextures.length; i++) {
      if(this.renderTextures[i] != null) {
        this.renderTextures[i].delete();
      }

      this.renderTextures[i] = Texture.create("Render buffer " + i, builder -> {
        builder.size(this.renderWidth, this.renderHeight);
        builder.internalFormat(TextureInternalFormat.RGBA_8);
        builder.dataFormat(TextureDataFormat.RGBA);
        builder.dataType(TextureDataType.UBYTE);
        builder.minFilter(true);
      });
      this.renderTextures[i].persistent = true;
    }

    if(this.depthTexture != null) {
      this.depthTexture.delete();
    }

    this.depthTexture = Texture.create("Depth buffer", builder -> {
      builder.size(this.renderWidth, this.renderHeight);
      builder.internalFormat(TextureInternalFormat.DEPTH_COMPONENT);
      builder.dataFormat(TextureDataFormat.DEPTH_COMPONENT);
      builder.dataType(TextureDataType.FLOAT);
    });
    this.depthTexture.persistent = true;

    // Render buffers
    for(int i = 0; i < this.renderBuffers.length; i++) {
      if(this.renderBuffers[i] != null) {
        this.renderBuffers[i].delete();
      }

      final int finalI = i;
      this.renderBuffers[i] = FrameBuffer.create("Render buffer " + i, builder -> {
        builder.attachment(FrameBufferAttachmentType.COLOUR, this.renderTextures[finalI]);
        builder.attachment(FrameBufferAttachmentType.DEPTH, this.depthTexture);
      });
    }
  }

  private void onMouseMove(final Window window, final double x, final double y) {
    if(this.allowMovement) {
      this.yaw += x * MOUSE_SPEED;
      this.pitch -= y * MOUSE_SPEED;

      this.pitch = Math.clamp(this.pitch, -PI / 2, PI / 2);

      this.camera3d.look(-this.yaw, -this.pitch);
      this.camera3d.getView().get3x3(worldToScreenMatrix_800c3548);
      this.camera3d.getView().getTranslation(worldToScreenMatrix_800c3548.transfer);
    }
  }

  private void onKeyPress(final Window window, final InputKey key, final InputKey scancode, final Set<InputMod> mods, final boolean repeat) {
    if(!Version.isRelease() && !this.allowMovement) {
      if(key == InputKey.TAB) {
        if(mods.contains(InputMod.SHIFT)) {
          legacyMode = Math.floorMod(legacyMode - 1, 3);
        } else {
          legacyMode = (legacyMode + 1) % 3;
        }

        this.updateProjections();

        switch(legacyMode) {
          case 0 -> GameOverlay.addNotification(3, new RawText("Switched to OpenGL rendering"));
          case 1 -> GameOverlay.addNotification(3, new RawText("Switched to legacy rendering"));
          case 2 -> GameOverlay.addNotification(3, new RawText("Switched to VRAM rendering"));
        }
      } else if(key == InputKey.F4 && mods.contains(InputMod.CTRL) && mods.contains(InputMod.SHIFT)) {
        throw new RuntimeException("Can't say I didn't warn you");
      }
    }
  }

  private void onInputActionPressed(final Window window, final InputAction action, final boolean repeat) {
    if(repeat) {
      return;
    }

    if(action == INPUT_ACTION_FREECAM_TOGGLE.get()) {
      this.allowMovement = !this.allowMovement;
      LOGGER.info("Allow movement: %b", this.allowMovement);

      if(this.allowMovement) {
        this.window.disableCursor();
      } else if(CONFIG.getConfig(DISABLE_MOUSE_INPUT_CONFIG.get()) && PLATFORM.hasGamepad()) {
        this.window.hideCursor();
      } else {
        this.window.showCursor();
      }

      return;
    }

    if(this.allowMovement) {
      if(action == INPUT_ACTION_FREECAM_FORWARD.get()) {
        this.movingForward = true;
      } else if(action == INPUT_ACTION_FREECAM_BACKWARD.get()) {
        this.movingBackward = true;
      } else if(action == INPUT_ACTION_FREECAM_LEFT.get()) {
        this.movingLeft = true;
      } else if(action == INPUT_ACTION_FREECAM_RIGHT.get()) {
        this.movingRight = true;
      } else if(action == INPUT_ACTION_FREECAM_UP.get()) {
        this.movingUp = true;
      } else if(action == INPUT_ACTION_FREECAM_DOWN.get()) {
        this.movingDown = true;
      }

      return;
    }

    if(action == INPUT_ACTION_DEBUG_OPEN_DEBUGGER.get()) {
      PLATFORM.openDebugger();
    } else if(action == INPUT_ACTION_GENERAL_TOGGLE_FULLSCREEN.get()) {
      Config.switchFullScreen();
    } else if(action == INPUT_ACTION_GENERAL_SPEED_UP.get()) {
      Config.setGameSpeedMultiplier(Math.min(Config.getGameSpeedMultiplier() + 1, 16));
      Config.setLoadedGameSpeedMultiplier(Config.getGameSpeedMultiplier());
    } else if(action == INPUT_ACTION_GENERAL_SLOW_DOWN.get()) {
      Config.setGameSpeedMultiplier(Math.max(Config.getGameSpeedMultiplier() - 1, 1));
      Config.setLoadedGameSpeedMultiplier(Config.getGameSpeedMultiplier());
    } else if(action == INPUT_ACTION_GENERAL_TOGGLE_SPEED.get()) {
      if(Config.getGameSpeedMultiplier() == 1) {
        Config.setGameSpeedMultiplier(Config.getLoadedGameSpeedMultiplier());
      } else {
        Config.setGameSpeedMultiplier(1);
      }
    } else if(action == INPUT_ACTION_GENERAL_TURBO.get()) {
      Config.setGameSpeedMultiplier(3);
    } else if(action == INPUT_ACTION_DEBUG_PAUSE.get()) {
      this.togglePause = !this.togglePause;
    } else if(action == INPUT_ACTION_DEBUG_FRAME_ADVANCE.get()) {
      if(this.paused) {
        this.frameAdvanceSingle = true;
      }
    } else if(action == INPUT_ACTION_DEBUG_FRAME_ADVANCE_HOLD.get()) {
      if(this.paused) {
        this.frameAdvance = true;
      }
    } else if(action == INPUT_ACTION_DEBUG_TOGGLE_WIREFRAME.get()) {
      this.wireframeMode = !this.wireframeMode;
    } else if(action == INPUT_ACTION_DEBUG_RELOAD_SHADERS.get()) {
      this.reloadShaders = true;
    }
  }

  private void onInputActionReleased(final Window window, final InputAction action) {
    if(this.allowMovement) {
      if(action == INPUT_ACTION_FREECAM_FORWARD.get()) {
        this.movingForward = false;
      } else if(action == INPUT_ACTION_FREECAM_BACKWARD.get()) {
        this.movingBackward = false;
      } else if(action == INPUT_ACTION_FREECAM_LEFT.get()) {
        this.movingLeft = false;
      } else if(action == INPUT_ACTION_FREECAM_RIGHT.get()) {
        this.movingRight = false;
      } else if(action == INPUT_ACTION_FREECAM_UP.get()) {
        this.movingUp = false;
      } else if(action == INPUT_ACTION_FREECAM_DOWN.get()) {
        this.movingDown = false;
      }

      return;
    }

    if(action == INPUT_ACTION_DEBUG_FRAME_ADVANCE_HOLD.get()) {
      this.frameAdvance = false;
    } else if(action == INPUT_ACTION_GENERAL_TURBO.get()) {
      Config.setGameSpeedMultiplier(1);
    }
  }

  @ScriptDescription("Returns a .12 aspect ratio multiplier for adjusting widths for widescreen")
  @ScriptParam(direction = ScriptParam.Direction.OUT, type = ScriptParam.Type.INT, name = "multiplier", description = "The width multiplier (.12)")
  public static FlowControl scriptGetRenderAspectMultiplier(final RunningScript<?> script) {
    script.params_20[0].set((int)(RENDERER.getRenderAspectRatio() / RENDERER.getNativeAspectRatio() * 0x1000));
    return FlowControl.CONTINUE;
  }

  public void setFrameSkipOption(final boolean frameSkip) {
    this.frameSkip = frameSkip;
  }
}
