package legend.game.unpacker;

import legend.core.MathHelper;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class FileBackedFileData extends FileData {
  private static final int STREAM_BUFFER_SIZE = 1024 * 1024;
  private static final List<RandomAccessFile> closeMe = java.util.Collections.synchronizedList(new ArrayList<>());

  public static void closeAll() {
    synchronized(closeMe) {
      for(final RandomAccessFile file : closeMe) {
        try {
          file.close();
        } catch(final IOException e) {
          e.printStackTrace();
        }
      }
      closeMe.clear();
    }
  }

  /** Read window shared by every slice of one file. Small reads on Android's /sdcard (FUSE) cost a system call each. */
  private static final class Window {
    private static final int SIZE = 64 * 1024;
    final byte[] data = new byte[SIZE];
    long start = -1;
    int length;
  }

  private final RandomAccessFile file;
  private final Window window;
  private final Path path;
  private final int offset;
  private final int size;

  private final byte[] buffer = new byte[4];

  public FileBackedFileData(final Path path, final int offset, final int size) throws FileNotFoundException {
    super(null, offset, size);
    this.file = new RandomAccessFile(path.toFile(), "rw");
    this.window = new Window();
    this.path = path;
    this.offset = offset;
    this.size = size;
    closeMe.add(this.file);
  }

  public FileBackedFileData(final FileBackedFileData data, final int offset, final int size) {
    super(null, offset, size);
    this.file = data.file;
    this.window = data.window;
    this.path = data.path;
    this.offset = offset;
    this.size = size;
  }

  @Override
  public FileData slice(final int offset, final int size) {
    return new FileBackedFileData(this, this.offset + offset, size);
  }

  /** Copies {@code count} bytes at absolute file position {@code pos} through the read window. Caller holds the file lock. */
  private void readCached(final long pos, final byte[] dest, final int destOffset, final int count) throws IOException {
    final Window w = this.window;
    if(w.start < 0 || pos < w.start || pos + count > w.start + w.length) {
      if(count > Window.SIZE / 2) {
        this.file.seek(pos);
        int done = 0;
        while(done < count) {
          final int n = this.file.read(dest, destOffset + done, count - done);
          if(n <= 0) {
            break;
          }
          done += n;
        }
        return;
      }
      this.file.seek(pos);
      int filled = 0;
      while(filled < Window.SIZE) {
        final int n = this.file.read(w.data, filled, Window.SIZE - filled);
        if(n <= 0) {
          break;
        }
        filled += n;
      }
      w.start = pos;
      w.length = filled;
    }
    // Like RandomAccessFile.read: bytes past the end of the file are left as they were
    System.arraycopy(w.data, (int)(pos - w.start), dest, destOffset, (int)Math.max(0, Math.min(count, w.start + w.length - pos)));
  }

  private void invalidateWindow() {
    this.window.start = -1;
  }

  @Override
  public byte[] getBytes() {
    synchronized(this.file) {
      try {
        this.file.seek(this.offset);
        final byte[] data = new byte[this.size];
        this.file.read(data);
        return data;
      } catch(final IOException e) {
        throw new RuntimeException(e);
      }
    }
  }

  @Override
  public void read(final int srcOffset, final byte[] dest, final int destOffset, final int size) {
    synchronized(this.file) {
      try {
        this.readCached((long)this.offset + srcOffset, dest, destOffset, size);
      } catch(final IOException e) {
        throw new RuntimeException(e);
      }
    }
  }

  @Override
  public void write(final int srcOffset, final byte[] src, final int destOffset, final int size) {
    synchronized(this.file) {
      try {
        this.invalidateWindow();
        this.file.seek(this.offset + destOffset);
        this.file.write(src, srcOffset, size);
      } catch(final IOException e) {
        throw new RuntimeException(e);
      }
    }
  }

  @Override
  public byte readByte(final int offset) {
    synchronized(this.file) {
      try {
        this.readCached((long)this.offset + offset, this.buffer, 0, 1);
        return this.buffer[0];
      } catch(final IOException e) {
        throw new RuntimeException(e);
      }
    }
  }

  @Override
  public void writeByte(final int offset, final int val) {
    synchronized(this.file) {
      try {
        this.invalidateWindow();
        this.file.seek(this.offset + offset);
        this.file.write(val);
      } catch(final IOException e) {
        throw new RuntimeException(e);
      }
    }
  }

  @Override
  public short readShort(final int offset) {
    synchronized(this.file) {
      try {
        this.readCached((long)this.offset + offset, this.buffer, 0, 2);
        return MathHelper.getShort(this.buffer, 0);
      } catch(final IOException e) {
        throw new RuntimeException(e);
      }
    }
  }

  @Override
  public void writeShort(final int offset, final int val) {
    synchronized(this.file) {
      try {
        this.invalidateWindow();
        this.file.seek(this.offset + offset);
        MathHelper.setShort(this.buffer, 0, (short)val);
        this.file.write(this.buffer, 0, 2);
      } catch(final IOException e) {
        throw new RuntimeException(e);
      }
    }
  }

  @Override
  public int readInt(final int offset) {
    synchronized(this.file) {
      try {
        this.readCached((long)this.offset + offset, this.buffer, 0, 4);
        return MathHelper.getInt(this.buffer, 0);
      } catch(final IOException e) {
        throw new RuntimeException(e);
      }
    }
  }

  @Override
  public void writeInt(final int offset, final int val) {
    synchronized(this.file) {
      try {
        this.file.seek(this.offset + offset);
        MathHelper.setInt(this.buffer, 0, val);
        this.invalidateWindow();
        this.file.write(this.buffer, 0, 4);
      } catch(final IOException e) {
        throw new RuntimeException(e);
      }
    }
  }

  @Override
  public void writeAscii(final int offset, final String val, final int lengthSize) {
    throw new RuntimeException("No can do");
  }

  @Override
  public String readAscii(final int offset, final int lengthSize) {
    throw new RuntimeException("No can do");
  }

  @Override
  public String readFixedLengthAscii(final int offset, final int length) {
    throw new RuntimeException("No can do");
  }

  @Override
  public void write(final OutputStream out) throws IOException {
    synchronized(this.file) {
      this.file.seek(this.offset);
      final byte[] chunk = new byte[Math.min(STREAM_BUFFER_SIZE, this.size)];
      int remaining = this.size;
      while(remaining > 0) {
        final int count = Math.min(chunk.length, remaining);
        this.file.readFully(chunk, 0, count);
        out.write(chunk, 0, count);
        remaining -= count;
      }
    }
  }
}
