package legend.core.audio;

import java.util.List;

public interface AudioBackend {
  List<String> devices();
  boolean init(String requestedDevice);
  boolean isConnected();
  boolean defaultDeviceChanged();
  AudioSink createSink(int bufferCount);
  void destroy();

  /** Holds all output while the app is in the background; platforms without that need do nothing */
  default void setSuspended(final boolean suspended) { }
}
