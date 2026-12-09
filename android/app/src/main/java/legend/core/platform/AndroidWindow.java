package legend.core.platform;

import java.nio.file.Path;

import legend.core.platform.input.InputClass;
import legend.core.renderer.RenderApi;
import legend.core.renderer.ScreenFill;
import legend.game.modding.coremod.CoreMod;

import static legend.core.GameEngine.CONFIG;
import legend.severedchains.android.AndroidGlesRenderApi;
import legend.severedchains.android.SeveredChainsSurfaceView;

/** Upstream Window implementation backed by the activity's single GLSurfaceView. */
public final class AndroidWindow extends Window {
    private final AndroidPlatformManager manager;
    private final SeveredChainsSurfaceView surface;
    private final AndroidGlesRenderApi renderApi;
    private final Action renderAction;
    private final int requestedWidth;
    private final int requestedHeight;
    private boolean closeRequested;
    private int surfaceWidth;
    private int surfaceHeight;

    AndroidWindow(final AndroidPlatformManager manager,
                  final SeveredChainsSurfaceView surface,
                  final String title, final int width, final int height) {
        this.manager = manager;
        this.surface = surface;
        this.requestedWidth = width;
        this.requestedHeight = height;
        this.renderApi = new AndroidGlesRenderApi(surface.getContext().getAssets());
        this.surfaceWidth = surface.getWidth();
        this.surfaceHeight = surface.getHeight();
        this.renderApi.setSurfaceSize(this.surfaceWidth, this.surfaceHeight);
        this.renderApi.setWindowSize(this.getWidth(), this.getHeight());
        this.renderAction = manager.addAction(new Action(this::draw, 60));
        setTitle(title);
    }

    @Override public RenderApi getRenderApi() { return renderApi; }

    @Override
    protected void destroy() {
        manager.removeAction(renderAction);
        events().onClose();
    }

    @Override protected boolean shouldClose() { return closeRequested; }

    @Override
    public void show() {
        surface.queueEvent(this::refreshSize);
    }

    @Override public void close() { closeRequested = true; }
    @Override public void updateMonitor() { }
    @Override public void makeFullscreen() { surface.requestImmersiveMode(); }
    @Override public void makeWindowed() { }
    @Override public void centerWindow() { }
    @Override public void setTitle(final String title) { surface.post(() -> surface.setContentDescription(title)); }
    /**
     * The engine renders for this size. Widescreen: the surface itself. 4:3 and Stretch: a 4:3 window as tall as
     * the surface. The renderer's host picture is then scaled onto the surface by {@link #present()}.
     */
    @Override
    public int getWidth() {
        if(this.surfaceWidth <= 0 || this.surfaceHeight <= 0) return 640;
        return screenFill() == ScreenFill.WIDESCREEN ? Math.max(this.surfaceWidth, this.surfaceHeight * 4 / 3) : this.surfaceHeight * 4 / 3;
    }

    @Override
    public int getHeight() {
        if(this.surfaceWidth <= 0 || this.surfaceHeight <= 0) return 480;
        return this.surfaceHeight;
    }

    static ScreenFill screenFill() {
        try {
            final ScreenFill fill = CONFIG.getConfig(CoreMod.SCREEN_FILL_CONFIG.get());
            return fill != null ? fill : ScreenFill.WIDESCREEN;
        } catch(final RuntimeException e) {
            // Config registry not ready yet during engine start
            return ScreenFill.WIDESCREEN;
        }
    }

    /** Re-reads the screen fill setting and tells the engine the new window size. GL thread. */
    void refreshSize() {
        this.renderApi.setWindowSize(this.getWidth(), this.getHeight());
        events().onResize(this.getWidth(), this.getHeight());
    }

    /** Copies the engine's picture onto the surface. GL thread, once per surface frame. */
    void present() {
        final boolean stretch = screenFill() == ScreenFill.STRETCH;
        final legend.severedchains.android.second.SecondScreen second = legend.severedchains.android.second.SecondScreen.get();
        if(second != null) {
            second.onGlFrame(this.renderApi, stretch);
        } else {
            this.renderApi.present(stretch);
        }
    }
    @Override public boolean hasFocus() { return surface.hasWindowFocus(); }
    @Override public InputClass getInputClass() { return InputClass.GAMEPAD; }
    @Override public void startTextInput() { }
    @Override public void stopTextInput() { }
    @Override public void disableCursor() { }
    @Override public void showCursor() { }
    @Override public void hideCursor() { }
    @Override public void useNormalCursor() { }
    @Override public void usePointerCursor() { }
    @Override public void setWindowIcon(final Path path) { }
    @Override public void setFpsLimit(final int limit) { renderAction.setExpectedFps(limit); }
    @Override public int getFpsLimit() { return renderAction.getExpectedFps(); }

    long nanosUntilNextRender() {
        return renderAction.nanosUntilNextRun();
    }

    private void draw() {
        events().onDraw();
        manager.clearPressed();
    }

    void surfaceChanged(final int width, final int height) {
        this.surfaceWidth = width;
        this.surfaceHeight = height;
        renderApi.setSurfaceSize(width, height);
        this.refreshSize();
    }
}
