package legend.core.renderer;

import java.util.function.Consumer;

public interface FrameBuffer {
  static FrameBuffer create(final String name, final Consumer<FrameBufferBuilder> callback) {
    final FrameBufferBuilder builder = new FrameBufferBuilder();
    callback.accept(builder);
    return RendererResourceFactory.makeFrameBuffer(name, builder.getAttachments());
  }

  void delete();
  void bind();

  /** Copies multisampled drawing into the attached textures; nothing to do for plain framebuffers */
  default void resolve() { }
}
