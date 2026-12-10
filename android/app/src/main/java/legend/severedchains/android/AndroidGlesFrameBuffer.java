package legend.severedchains.android;

import android.opengl.GLES30;

import legend.core.renderer.FrameBuffer;
import legend.core.renderer.FrameBufferAttachment;

/**
 * Android GLES implementation of the upstream framebuffer attachment contract. A framebuffer with a colour and a depth
 * attachment (the game's render buffers) gets a multisampled twin while anti-aliasing is on: drawing goes there, and
 * {@link #resolve()} copies it into the attached colour texture.
 */
public final class AndroidGlesFrameBuffer implements FrameBuffer {
    private static final String TAG = "SeveredChains";


    private final String name;
    private final int framebuffer;
    private final int width;
    private final int height;
    private int msFramebuffer;
    private int msColour;
    private int msDepth;
    private boolean deleted;

    private AndroidGlesFrameBuffer(final String name, final int framebuffer, final int width, final int height) {
        this.name = name;
        this.framebuffer = framebuffer;
        this.width = width;
        this.height = height;
    }

    /** Samples for new render buffers from the Anti-Aliasing option (0 = off) */
    private static int samples() {
        try {
            final legend.core.renderer.AntiAliasing aa = legend.core.GameEngine.CONFIG.getConfig(legend.game.modding.coremod.CoreMod.ANTI_ALIASING_CONFIG.get());
            if (Boolean.TRUE.equals(legend.core.GameEngine.CONFIG.getConfig(legend.game.modding.coremod.CoreMod.BATTERY_SAVER_CONFIG.get()))) return 0;
            return aa != null ? aa.samples : 0;
        } catch (final RuntimeException e) {
            return 0; // options not loaded yet: the buffers are made again when the option is read later
        }
    }

    public static AndroidGlesFrameBuffer create(final String name,
                                                final FrameBufferAttachment[] attachments) {
        if (attachments == null || attachments.length == 0) {
            throw new IllegalArgumentException("Framebuffer requires at least one attachment");
        }
        final int[] handles = new int[1];
        final int[] previous = new int[1];
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, previous, 0);
        GLES30.glGenFramebuffers(1, handles, 0);
        final int framebuffer = handles[0];
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer);

        int width = 0;
        int height = 0;
        boolean hasColour = false;
        boolean hasDepth = false;
        for (final FrameBufferAttachment attachment : attachments) {
            if (!(attachment.texture instanceof AndroidGlesTextureResource texture)) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, previous[0]);
                GLES30.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
                throw new IllegalArgumentException("Android framebuffer received a non-Android texture");
            }
            if (width == 0) {
                width = texture.width;
                height = texture.height;
            } else if (texture.width != width || texture.height != height) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, previous[0]);
                GLES30.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
                throw new IllegalArgumentException("Framebuffer attachments have different dimensions");
            }
            final int attachmentPoint = switch (attachment.type) {
                case COLOUR -> GLES30.GL_COLOR_ATTACHMENT0;
                case DEPTH -> GLES30.GL_DEPTH_ATTACHMENT;
            };
            if (attachment.type == legend.core.renderer.FrameBufferAttachmentType.COLOUR) hasColour = true;
            else hasDepth = true;
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, attachmentPoint,
                GLES30.GL_TEXTURE_2D, texture.id(), 0);
        }

        final int status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, previous[0]);
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            GLES30.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
            throw new IllegalStateException("Android framebuffer " + name
                + " is incomplete: 0x" + Integer.toHexString(status));
        }
        final AndroidGlesFrameBuffer result = new AndroidGlesFrameBuffer(name, framebuffer, width, height);
        if (hasColour && hasDepth) {
            final int count = samples();
            if (count > 1) result.createMultisampled(count);
        }
        return result;
    }

    private void createMultisampled(final int wanted) {
        final int[] value = new int[1];
        GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, value, 0);
        final int count = Math.min(wanted, value[0]);
        if (count < 2) return;

        final int[] previous = new int[1];
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, previous, 0);
        final int[] previousRb = new int[1];
        GLES30.glGetIntegerv(GLES30.GL_RENDERBUFFER_BINDING, previousRb, 0);

        final int[] rbs = new int[2];
        GLES30.glGenRenderbuffers(2, rbs, 0);
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rbs[0]);
        GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, count, GLES30.GL_RGBA8, this.width, this.height);
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rbs[1]);
        GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, count, GLES30.GL_DEPTH_COMPONENT32F, this.width, this.height);
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, previousRb[0]);

        final int[] fbo = new int[1];
        GLES30.glGenFramebuffers(1, fbo, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0]);
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, rbs[0]);
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, rbs[1]);
        final int status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, previous[0]);
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            android.util.Log.w(TAG, "Anti-aliasing unavailable for " + this.name + ": 0x" + Integer.toHexString(status));
            GLES30.glDeleteFramebuffers(1, fbo, 0);
            GLES30.glDeleteRenderbuffers(2, rbs, 0);
            return;
        }
        this.msFramebuffer = fbo[0];
        this.msColour = rbs[0];
        this.msDepth = rbs[1];
        android.util.Log.i(TAG, this.name + ": " + count + "x anti-aliasing at " + this.width + "x" + this.height);
    }

    @Override
    public void resolve() {
        if (this.deleted || this.msFramebuffer == 0) return;
        final boolean scissor = GLES30.glIsEnabled(GLES30.GL_SCISSOR_TEST);
        if (scissor) GLES30.glDisable(GLES30.GL_SCISSOR_TEST);
        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, this.msFramebuffer);
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, this.framebuffer);
        GLES30.glBlitFramebuffer(0, 0, this.width, this.height, 0, 0, this.width, this.height, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST);
        // Tiled GPUs need not write the multisampled data back to memory
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, this.msFramebuffer);
        GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 2, new int[] {GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_DEPTH_ATTACHMENT}, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, this.framebuffer);
        if (scissor) GLES30.glEnable(GLES30.GL_SCISSOR_TEST);
    }

    @Override
    public void bind() {
        if (deleted) throw new IllegalStateException("Cannot bind framebuffer " + name);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, msFramebuffer != 0 ? msFramebuffer : framebuffer);
    }

    public static void unbind() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
    }

    @Override
    public void delete() {
        if (deleted) return;
        if (framebuffer != 0) GLES30.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
        if (msFramebuffer != 0) {
            GLES30.glDeleteFramebuffers(1, new int[]{msFramebuffer}, 0);
            GLES30.glDeleteRenderbuffers(2, new int[]{msColour, msDepth}, 0);
            msFramebuffer = 0;
        }
        deleted = true;
    }
}
