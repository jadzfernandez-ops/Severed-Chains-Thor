package legend.severedchains.android.second;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;
import android.view.View;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static legend.core.GameEngine.CONFIG;

/**
 * HD character portraits for the lower screen's Party and battle cards, from the HD menus' pictures (Limitless Dragoon's
 * HDMenus jar in Dragoon4K/mods: seraphim/hdmenus/portraits/&lt;name&gt;.png, square, 1024+ px). Decoded once per character
 * on a background thread at about card size; the view asking is redrawn when the picture is ready. Follows the HD
 * Portraits option; without the jar nothing is drawn and the cards keep their old layout.
 */
final class Portraits {
    private static final String TAG = "SecondScreen";
    /** charId_272 order: Dart, Lavitz, Shana, Rose, Haschel, Albert, Meru, Kongol, Miranda */
    private static final String[] NAMES = {"dart", "lavitz", "shana", "rose", "haschel", "albert", "meru", "kongol", "miranda"};
    /** Decoded size: the cards are at most ~330 px tall on the Thor's lower screen */
    private static final int SIZE = 320;

    private static final Map<Integer, Bitmap> LOADED = new HashMap<>();
    private static final Set<Integer> PENDING = new HashSet<>();
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
        final Thread thread = new Thread(r, "SecondScreenPortraits");
        thread.setDaemon(true);
        return thread;
    });

    private Portraits() { }

    private static boolean enabled() {
        try {
            return legend.game.modding.coremod.CoreMod.HD_PORTRAITS_CONFIG.isValid()
                && !Boolean.FALSE.equals(CONFIG.getConfig(legend.game.modding.coremod.CoreMod.HD_PORTRAITS_CONFIG.get()))
                && seraphim.hdmenus.HDMenus.available();
        } catch(final RuntimeException e) {
            return false;
        }
    }

    /** UI thread. The portrait, or null (not loaded yet, no HD menus jar, option off, or not a party member). */
    static Bitmap get(final int charId, final View requester) {
        if(charId < 0 || charId >= NAMES.length || !enabled()) {
            return null;
        }
        synchronized(LOADED) {
            final Bitmap bitmap = LOADED.get(charId);
            if(bitmap != null || LOADED.containsKey(charId) || !PENDING.add(charId)) {
                return bitmap;
            }
        }
        LOADER.execute(() -> {
            final Bitmap bitmap = load(NAMES[charId]);
            synchronized(LOADED) {
                LOADED.put(charId, bitmap); // null stays null: no retry for a missing picture
                PENDING.remove(charId);
            }
            if(bitmap != null) {
                requester.postInvalidate();
            }
        });
        return null;
    }

    private static Bitmap load(final String name) {
        try(InputStream in = seraphim.hdmenus.Res.open("portraits/" + name + ".png")) {
            if(in == null) {
                return null;
            }
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            final byte[] chunk = new byte[1 << 16];
            for(int n; (n = in.read(chunk)) > 0; ) {
                bytes.write(chunk, 0, n);
            }
            final byte[] data = bytes.toByteArray();
            final BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            int sample = 1;
            while(Math.min(options.outWidth, options.outHeight) / (sample * 2) >= SIZE) {
                sample *= 2;
            }
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
            final Bitmap decoded = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if(decoded == null) {
                return null;
            }
            if(decoded.getWidth() <= SIZE) {
                return decoded;
            }
            final Bitmap scaled = Bitmap.createScaledBitmap(decoded, SIZE, SIZE * decoded.getHeight() / decoded.getWidth(), true);
            decoded.recycle();
            return scaled;
        } catch(final Exception | OutOfMemoryError e) {
            Log.w(TAG, "HD portrait unavailable: " + name, e);
            return null;
        }
    }
}
