package legend.severedchains.android;

import legend.severedchains.android.second.SecondScreen;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.IOException;
import java.util.List;

import legend.core.GamePaths;
import legend.core.audio.AudioBackends;
import legend.core.audio.AndroidAudioBackend;
import legend.core.audio.opus.AndroidFfmpegOpusDecoder;
import legend.core.audio.opus.AndroidMediaCodecOpusEncoder;
import legend.core.audio.opus.OpusDecoders;
import legend.core.audio.opus.OpusEncoders;
import legend.core.platform.AndroidPlatformManager;
import legend.core.platform.PlatformManagerFactory;
import legend.core.renderer.TextureBuilder;
import legend.game.textures.AndroidPngEncoder;
import legend.game.textures.PngWriter;

public final class MainActivity extends Activity {
    private static final String TAG = "SeveredChains";
    private static final String BUILD_LABEL = "Severed Chains Android 0.9.3";
    private static final int SELECT_GAME_DATA = 1001;
    private static final int BACKUP_SAVES = 1002;
    private static final int RESTORE_SAVES = 1003;
    /** Launcher shortcut (long-press the app icon): open the disc screen instead of starting the game */
    private static final String ACTION_ADD_DISCS = "legend.severedchains.android.ADD_DISCS";
    private Button start;
    private Button backup;
    private Button restore;
    private AndroidStoragePaths storage;
    private boolean engineStarted;

    private GameDataStore gameDataStore;
    private TextView status;
    private Button select;
    private SeveredChainsSurfaceView surface;
    private SecondScreen secondScreen;
    private FrameLayout controls;
    private ImageView splash;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        storage = new AndroidStoragePaths(this);
        // Before anything that loads engine classes: their static loggers start log4j, whose debug.log path uses this
        System.setProperty("severed.chains.root", storage.root().getAbsolutePath());
        legend.game.submap.RetailSubmap.hdPictures = new HdBackgrounds(storage.root());
        legend.core.gpu.HdVram.pictures = new HdTextures(storage.root());
        storage.ensureLayout();
        GamePaths.configure(storage.root().toPath());
        try {
            BundledRuntimeAssets.install(this, GamePaths.root());
        } catch (final IOException exception) {
            throw new IllegalStateException("Unable to install bundled Severed Chains runtime assets", exception);
        }
        TextureBuilder.setPngDecoder(new AndroidTexturePngDecoder());
        PngWriter.setEncoder(new AndroidPngEncoder());
        AudioBackends.install(AndroidAudioBackend::new);
        OpusDecoders.install(AndroidFfmpegOpusDecoder::new);
        OpusEncoders.install(AndroidMediaCodecOpusEncoder::new);
        gameDataStore = new GameDataStore(this);
        AndroidInputState.detectConnectedPads();
        Log.i(TAG, "Android engine host starting; storage root=" + storage.root()
            + ", shared GamePaths root=" + GamePaths.root()
            + ", isos=" + storage.isos()
            + ", extractedFiles=" + storage.extractedFiles());

        final FrameLayout root = new FrameLayout(this);
        surface = new SeveredChainsSurfaceView(this);
        PlatformManagerFactory.setFactory(() -> {
            final AndroidPlatformManager manager =
                new AndroidPlatformManager(this, surface, surface.inputState());
            surface.attachPlatformManager(manager);
            return manager;
        });
        root.addView(surface);

        controls = new FrameLayout(this);
        status = new TextView(this);
        status.setTextColor(0xffffffff);
        status.setTextSize(16);
        status.setGravity(android.view.Gravity.CENTER);
        updateStatus();
        controls.addView(status, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));

        select = new Button(this);
        select.setText("Add disc images (.bin)");
        select.setOnClickListener(view -> selectGameData());
        start = new Button(this);
        start.setText("Start game");
        start.setOnClickListener(view -> startGame());
        final android.widget.LinearLayout buttons = new android.widget.LinearLayout(this);
        buttons.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        backup = new Button(this);
        backup.setText("Back up saves");
        backup.setOnClickListener(view -> backupSaves());
        restore = new Button(this);
        restore.setText("Restore saves");
        restore.setOnClickListener(view -> confirmRestore());
        buttons.addView(select);
        buttons.addView(start);
        buttons.addView(backup);
        buttons.addView(restore);
        final FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT);
        buttonParams.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL;
        buttonParams.bottomMargin = 48;
        controls.addView(buttons, buttonParams);

        root.addView(controls, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));

        splash = new ImageView(this);
        splash.setBackgroundColor(0xff000000);
        splash.setImageResource(R.drawable.dragoon_icon_art);
        splash.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(splash, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);
        hideSystemUi();
        installAddDiscsShortcut();
        if (gameDataStore.hasCompleteDiscSet() && !ACTION_ADD_DISCS.equals(getIntent().getAction())) {
            startGame();
            dismissSplash(1_200L);
        } else {
            showDiscScreen();
            dismissSplash(500L);
        }
    }

    private void startGame() {
        if (engineStarted || !gameDataStore.hasCompleteDiscSet()) return;
        engineStarted = true;
        surface.startEngine();
        controls.setVisibility(android.view.View.GONE);
    }

    private void showDiscScreen() {
        updateStatus();
        controls.setVisibility(android.view.View.VISIBLE);
        start.setVisibility(gameDataStore.hasCompleteDiscSet() ? android.view.View.VISIBLE : android.view.View.GONE);
        (start.getVisibility() == android.view.View.VISIBLE ? start : select).requestFocus();
    }

    @Override
    protected void onNewIntent(final Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!ACTION_ADD_DISCS.equals(intent.getAction())) return;
        if (engineStarted) {
            // Discs are read while the game runs: changing them needs a fresh start
            android.widget.Toast.makeText(this, "Quit the game from its menu first, then use Add discs again.",
                android.widget.Toast.LENGTH_LONG).show();
        } else {
            showDiscScreen();
        }
    }

    private void installAddDiscsShortcut() {
        try {
            final android.content.pm.ShortcutManager shortcuts = getSystemService(android.content.pm.ShortcutManager.class);
            if (shortcuts == null) return;
            final Intent intent = new Intent(this, MainActivity.class).setAction(ACTION_ADD_DISCS);
            final android.content.pm.ShortcutInfo info = new android.content.pm.ShortcutInfo.Builder(this, "add_discs")
                .setShortLabel("Discs & saves")
                .setLongLabel("Discs and save backups")
                .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.mipmap.ic_launcher))
                .setIntent(intent)
                .build();
            shortcuts.setDynamicShortcuts(java.util.List.of(info));
        } catch (final RuntimeException e) {
            Log.w(TAG, "Could not add the launcher shortcut", e);
        }
    }

    private void dismissSplash(final long delayMillis) {
        splash.animate()
            .alpha(0.0f)
            .setStartDelay(delayMillis)
            .setDuration(200L)
            .withEndAction(() -> {
                final android.view.ViewParent parent = splash.getParent();
                if(parent instanceof FrameLayout frameLayout) frameLayout.removeView(splash);
            })
            .start();
    }

    @Override
    public boolean dispatchKeyEvent(final android.view.KeyEvent event) {
        if (controls != null && controls.getVisibility() == android.view.View.VISIBLE) {
            // Disc screen: the pad moves between the buttons (d-pad) and presses them (A or B)
            final int code = event.getKeyCode();
            if (code == android.view.KeyEvent.KEYCODE_BUTTON_A || code == android.view.KeyEvent.KEYCODE_BUTTON_B) {
                if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                    final android.view.View focused = getCurrentFocus();
                    if (focused != null && focused.isEnabled()) focused.performClick();
                }
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        if (surface != null
            && (event.getSource() & android.view.InputDevice.SOURCE_GAMEPAD) != 0
            && (event.getSource() & android.view.InputDevice.SOURCE_KEYBOARD) == 0) {
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                return surface.onKeyDown(event.getKeyCode(), event);
            }
            if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                return surface.onKeyUp(event.getKeyCode(), event);
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void selectGameData() {
        final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, SELECT_GAME_DATA);
    }

    private void backupSaves() {
        final Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, "severed-chains-saves-"
            + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(new java.util.Date()) + ".zip");
        startActivityForResult(intent, BACKUP_SAVES);
    }

    private void confirmRestore() {
        new android.app.AlertDialog.Builder(this)
            .setTitle("Restore saves")
            .setMessage("Pick a backup made with Back up saves. Your current saves are kept in a folder named "
                + "saves-before-restore-<date> next to them, so nothing is lost.")
            .setPositiveButton("Pick backup", (dialog, which) -> {
                final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                startActivityForResult(intent, RESTORE_SAVES);
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    /** Backup or restore on a worker thread; the disc screen shows the result */
    private void runSaveTask(final String busy, final java.util.concurrent.Callable<String> task) {
        status.setText(busy);
        backup.setEnabled(false);
        restore.setEnabled(false);
        new Thread(() -> {
            String result;
            try {
                result = task.call();
            } catch (final Exception e) {
                Log.e(TAG, "Save backup/restore failed", e);
                result = "Failed: " + e.getMessage();
            }
            final String text = result;
            runOnUiThread(() -> {
                status.setText(text);
                backup.setEnabled(true);
                restore.setEnabled(true);
            });
        }, "save-backup").start();
    }

    @Override
    protected void onActivityResult(final int requestCode, final int resultCode, final Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode == BACKUP_SAVES || requestCode == RESTORE_SAVES) && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final android.net.Uri uri = data.getData();
            if (requestCode == BACKUP_SAVES) {
                runSaveTask("Backing up saves...", () -> {
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        if (out == null) throw new IOException("Cannot write the chosen file");
                        final int count = SaveBackup.export(storage.saves(), out);
                        return "Saves backed up: " + count + " file(s).\nKeep the zip somewhere safe (another device or a cloud folder).";
                    }
                });
            } else {
                runSaveTask("Restoring saves...", () -> {
                    try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException("Cannot read the chosen file");
                        final int count = SaveBackup.restore(storage.saves(), in);
                        return "Saves restored: " + count + " file(s).\nThe previous saves are in saves-before-restore-<date>.";
                    }
                });
            }
            return;
        }
        if (requestCode != SELECT_GAME_DATA || resultCode != RESULT_OK || data == null) return;

        status.setText("Copying disc images...\nPlease keep the app open");
        select.setEnabled(false);
        start.setEnabled(false);
        final long[] lastUpdate = {0L};
        new Thread(() -> {
            try {
                final List<java.io.File> imported = gameDataStore.importDocuments(data, (name, number, count, copied, total) -> {
                    final long now = System.nanoTime();
                    if (now - lastUpdate[0] < 250_000_000L) return;
                    lastUpdate[0] = now;
                    final String amount = total > 0
                        ? (copied * 100 / total) + " %  (" + (copied >> 20) + " / " + (total >> 20) + " MiB)"
                        : (copied >> 20) + " MiB";
                    runOnUiThread(() -> status.setText("Copying disc image " + number + " of " + count + "\n" + name + "\n" + amount
                        + "\n\nPlease keep the app open"));
                });
                Log.i(TAG, "Imported " + imported.size() + " selected file(s); total available="
                    + gameDataStore.getImportedFileCount());
                runOnUiThread(() -> {
                    final boolean ready = gameDataStore.hasCompleteDiscSet();
                    final String rejected = gameDataStore.rejected.isEmpty() ? ""
                        : "\nNot a Legend of Dragoon disc (raw .bin needed): " + String.join(", ", gameDataStore.rejected) + "\n";
                    status.setText(imported.size() + " disc image(s) added" + rejected + "\n"
                        + GameDataInspector.inspect(gameDataStore.getImportedFiles())
                        + (ready ? "\n\nAll four discs are there: press Start game." : "\n\nAdd the missing disc image(s)."));
                    select.setEnabled(true);
                    start.setEnabled(true);
                    start.setVisibility(ready ? android.view.View.VISIBLE : android.view.View.GONE);
                    (ready ? start : select).requestFocus();
                            });
            } catch (final IOException exception) {
                Log.e(TAG, "Game-data import failed", exception);
                runOnUiThread(() -> {
                    status.setText("Copying failed: " + exception.getMessage());
                    select.setEnabled(true);
                    start.setEnabled(true);
                });
            }
        }, "game-data-import").start();
    }

    private void updateStatus() {
        final int count = gameDataStore.getImportedFileCount();
        if (count > 0) {
            status.setText("Disc images\n\n" + GameDataInspector.inspect(gameDataStore.getImportedFiles())
                + "\n\nAdding a disc again replaces the older copy of that disc."
                + "\nUse raw .bin images (CHD is not supported).");
        } else {
            status.setText("Severed Chains needs your four Legend of Dragoon discs.\n\n"
                + "Add the disc images (raw .bin, one per disc).\nYou can pick several at once.");
        }
    }

    private void hideSystemUi() {
        final WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.systemBars());
            controller.setSystemBarsBehavior(
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (surface != null) surface.onResume();
        // Sound carries on where it stopped when the game left the screen
        if (engineStarted) legend.core.GameEngine.AUDIO_THREAD.setSuspended(false);
        hideSystemUi();
        // Discs may have been added meanwhile (file manager, adb): refresh the disc screen
        if (!engineStarted && controls != null && controls.getVisibility() == android.view.View.VISIBLE) showDiscScreen();
        if (surface != null) {
            if (secondScreen == null) secondScreen = new SecondScreen(this, surface::queueEvent);
            secondScreen.show();
        }
    }

    @Override
    protected void onPause() {
        // Release the second screen's EGL surface while the GL thread still runs
        if (secondScreen != null) secondScreen.hide();
        // The game stops with the surface (sleep, other app); hold the music and voices too, they run on their own thread
        if (engineStarted && !isFinishing()) legend.core.GameEngine.AUDIO_THREAD.setSuspended(true);
        if (surface != null && isFinishing()) surface.shutdownEngine();
        if (surface != null) surface.onPause();
        super.onPause();
    }
}
