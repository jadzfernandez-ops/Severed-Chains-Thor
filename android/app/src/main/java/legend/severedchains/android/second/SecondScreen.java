package legend.severedchains.android.second;

import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import android.view.TextureView;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import legend.core.Config;
import legend.core.platform.MapMarkers;
import legend.core.platform.SecondScreenMode;
import legend.game.combat.Battle;
import legend.game.combat.DropRate;
import legend.game.combat.bent.MonsterBattleEntity;
import legend.game.fmv.Fmv;
import legend.game.scripting.ScriptState;
import legend.game.inventory.WhichMenu;
import legend.game.modding.coremod.CoreMod;
import legend.game.submap.SMap;
import legend.game.wmap.WMap;
import legend.severedchains.android.AndroidGlesRenderApi;

import static legend.core.GameEngine.CONFIG;
import static legend.core.GameEngine.RENDERER;
import static legend.game.EngineStates.currentEngineState_8004dd04;
import static legend.game.FullScreenEffects.fullScreenEffect_800bb140;
import static legend.game.Menus.whichMenu_800bdc38;
import static legend.game.Scus94491BpeSegment_800b.gameState_800babc8;
import static legend.game.Scus94491BpeSegment_8006.battleState_8006e398;

/**
 * Second display (AYN Thor lower screen): a map while exploring, and the field / world map menus ("move" design: while
 * a menu runs, the main screen keeps the last game picture and the menu is drawn on the lower screen).
 *
 * <p>The UI side (Presentation, map view, menu TextureView) runs on the main thread; {@link #onGlFrame} runs on the
 * GL thread once per surface frame and owns the EGL window surface for the menu.
 */
public final class SecondScreen {
    private static final String TAG = "SecondScreen";
    private static final int MAP_SAMPLE_INTERVAL = 6;

    private static volatile SecondScreen instance;

    public static SecondScreen get() {
        return instance;
    }

    private final Activity activity;
    private final Consumer<Runnable> glQueue;
    private Presentation presentation;
    private MapView mapView;
    private BattleView battleView;
    private TextureView menuView;
    private ShopView shopView;
    /** Shop helper shown under the menu (GL thread's view of it) */
    private boolean shopShown;
    private int shopCounter;
    private android.widget.LinearLayout content;
    private TabBar tabBar;
    private PartyView partyView;
    private CollectionView collectionView;
    private BestiaryView bestiaryView;
    private SkillsView skillsView;
    private TurboButton turboButton;
    private static final String PREFS = "second_screen";
    private static final String PREF_TAB = "tab";
    private static final int SCENE_FRAMES = 120; // about 2 s of a cutscene before Auto switches to the party
    private static final int SCENE_TURBO_FRAMES = 30; // half a second, so a short pause in control doesn't speed up
    private static final int TURBO_SPEED = 3; // the game's own Turbo key uses triple speed
    private static final int TURBO_WIDTH = 200;

    // UI -> GL
    private volatile Surface menuSurface;
    private volatile int menuWidth;
    private volatile int menuHeight;
    private volatile boolean showing;
    private volatile int selectedTab = TabBar.AUTO;
    private volatile boolean turboTapped;

    // GL thread state
    private final MapSampler sampler = new MapSampler();
    private Surface eglSourceSurface;
    private EGLSurface eglSurface;
    private boolean menuActive;
    private int frameCounter;
    private boolean lastMenuShownOnUi;
    private boolean lastMenuOpen;
    private boolean battleShown;
    private int lastTimingFrame = Integer.MIN_VALUE;
    private int sceneFrames;
    private int shownPage = -1;
    private int pageCounter;
    private int menuErrorLogs;
    private final Bestiary bestiary;
    private boolean turboOwned;
    private int speedBeforeTurbo = 1;
    private boolean sceneTurboShown;

    public SecondScreen(final Activity activity, final Consumer<Runnable> glQueue) {
        this.activity = activity;
        this.glQueue = glQueue;
        this.bestiary = new Bestiary(activity.getFilesDir());
        instance = this;
    }

    /** Whether the device has a display for a Presentation (other than the main one) */
    public static boolean hasPresentationDisplay(final Context context) {
        final DisplayManager dm = context.getSystemService(DisplayManager.class);
        return dm != null && dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).length > 0;
    }

    // ---------------------------------------------------------------- UI thread

    public void show() {
        if(this.presentation != null) {
            return;
        }
        this.selectedTab = this.activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(PREF_TAB, TabBar.AUTO);
        final DisplayManager dm = this.activity.getSystemService(DisplayManager.class);
        final Display[] displays = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        if(displays.length == 0) {
            return;
        }

        final Presentation p = new Presentation(this.activity, displays[0]) {
            @Override
            protected void onCreate(final Bundle savedInstanceState) {
                super.onCreate(savedInstanceState);
                // Never take key focus from the game window: the gamepad must keep driving the game
                // Touchable for the tabs; not focusable, so taps here never move key focus off the game
                this.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                final FrameLayout root = new FrameLayout(this.getContext());
                // A TextureView is drawn like any other view, so the map view on top hides and shows it reliably
                SecondScreen.this.menuView = new TextureView(this.getContext());
                SecondScreen.this.menuView.setOpaque(true);
                SecondScreen.this.menuView.setSurfaceTextureListener(SecondScreen.this.menuListener);
                SecondScreen.this.mapView = new MapView(this.getContext());
                SecondScreen.this.partyView = new PartyView(this.getContext());
                SecondScreen.this.collectionView = new CollectionView(this.getContext());
                SecondScreen.this.bestiaryView = new BestiaryView(this.getContext());
                SecondScreen.this.skillsView = new SkillsView(this.getContext());
                SecondScreen.this.turboButton = new TurboButton(this.getContext(), on -> SecondScreen.this.turboTapped = on);
                SecondScreen.this.tabBar = new TabBar(this.getContext(), SecondScreen.this.selectedTab, SecondScreen.this::pickTab);
                root.addView(SecondScreen.this.menuView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

                // Tabs on top, the chosen page below
                final android.widget.LinearLayout column = new android.widget.LinearLayout(this.getContext());
                column.setOrientation(android.widget.LinearLayout.VERTICAL);
                // The Turbo button sits at the right end of the tab row (and stays there over the battle panel)
                final android.widget.LinearLayout.LayoutParams tabParams = new android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 88);
                tabParams.setMargins(0, 0, TURBO_WIDTH, 0);
                column.addView(SecondScreen.this.tabBar, tabParams);
                final FrameLayout pages = new FrameLayout(this.getContext());
                pages.addView(SecondScreen.this.mapView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                pages.addView(SecondScreen.this.partyView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                pages.addView(SecondScreen.this.collectionView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                pages.addView(SecondScreen.this.bestiaryView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                pages.addView(SecondScreen.this.skillsView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                SecondScreen.this.partyView.setVisibility(android.view.View.GONE);
                SecondScreen.this.collectionView.setVisibility(android.view.View.GONE);
                SecondScreen.this.bestiaryView.setVisibility(android.view.View.GONE);
                SecondScreen.this.skillsView.setVisibility(android.view.View.GONE);
                column.addView(pages, new android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));
                SecondScreen.this.content = column;
                root.addView(column, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                SecondScreen.this.battleView = new BattleView(this.getContext());
                SecondScreen.this.battleView.setVisibility(android.view.View.GONE);
                root.addView(SecondScreen.this.battleView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                SecondScreen.this.shopView = new ShopView(this.getContext());
                SecondScreen.this.shopView.setVisibility(android.view.View.GONE);
                root.addView(SecondScreen.this.shopView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                root.addView(SecondScreen.this.turboButton, new FrameLayout.LayoutParams(TURBO_WIDTH, 88, android.view.Gravity.TOP | android.view.Gravity.END));
                this.setContentView(root);
            }
        };
        try {
            p.show();
            this.presentation = p;
            this.showing = true;
            this.lastMenuShownOnUi = false;
        } catch(final RuntimeException e) {
            Log.w(TAG, "Cannot show second screen", e);
        }
    }

    public void hide() {
        if(this.presentation == null) {
            return;
        }
        this.showing = false;
        this.presentation.dismiss(); // onSurfaceTextureDestroyed releases the EGL surface on the GL thread first
        this.presentation = null;
        this.mapView = null;
        this.battleView = null;
        this.menuView = null;
        this.shopView = null;
        this.shopShown = false;
        this.content = null;
        this.tabBar = null;
        this.partyView = null;
        this.collectionView = null;
        this.bestiaryView = null;
        this.skillsView = null;
        this.turboButton = null;
        this.turboTapped = false;
    }

    private final TextureView.SurfaceTextureListener menuListener = new TextureView.SurfaceTextureListener() {
        @Override
        public void onSurfaceTextureAvailable(final SurfaceTexture texture, final int width, final int height) {
            SecondScreen.this.menuWidth = width;
            SecondScreen.this.menuHeight = height;
            SecondScreen.this.menuSurface = new Surface(texture);
        }

        @Override
        public void onSurfaceTextureSizeChanged(final SurfaceTexture texture, final int width, final int height) {
            SecondScreen.this.menuWidth = width;
            SecondScreen.this.menuHeight = height;
        }

        @Override
        public boolean onSurfaceTextureDestroyed(final SurfaceTexture texture) {
            final Surface surface = SecondScreen.this.menuSurface;
            SecondScreen.this.menuSurface = null;
            // The GL thread must stop using the surface before the texture goes away
            final CountDownLatch done = new CountDownLatch(1);
            SecondScreen.this.glQueue.accept(() -> {
                SecondScreen.this.releaseEglSurface();
                done.countDown();
            });
            try {
                if(!done.await(1, TimeUnit.SECONDS)) {
                    Log.w(TAG, "GL thread did not release the menu surface in time");
                }
            } catch(final InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if(surface != null) {
                surface.release();
            }
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(final SurfaceTexture texture) { }
    };

    private void postMap(final MapSnapshot snapshot) {
        this.activity.runOnUiThread(() -> {
            if(this.mapView != null) {
                this.mapView.show(snapshot);
            }
        });
    }

    private void postBattle(final BattleSnapshot snapshot) {
        this.activity.runOnUiThread(() -> {
            if(this.battleView != null) {
                if(this.turboButton != null) {
                    this.turboButton.setBacked(snapshot == null);
                }
                if(snapshot == null) {
                    this.battleView.setVisibility(android.view.View.GONE);
                } else {
                    this.battleView.show(snapshot);
                    this.battleView.setVisibility(android.view.View.VISIBLE);
                }
            }
        });
    }

    private void postTiming(final BattleSnapshot.AdditionTiming timing) {
        this.activity.runOnUiThread(() -> {
            if(this.battleView != null) {
                this.battleView.showTiming(timing);
            }
        });
    }

    private void postShop(final ShopSnapshot shop, final int top) {
        this.activity.runOnUiThread(() -> {
            if(this.shopView == null) {
                return;
            }
            this.shopView.setVisibility(shop != null ? android.view.View.VISIBLE : android.view.View.GONE);
            this.shopView.show(shop, top);
        });
    }

    private void postMenuShown(final boolean shown) {
        this.activity.runOnUiThread(() -> {
            if(this.content != null) {
                // The menu TextureView sits behind the tabs and pages
                this.content.setVisibility(shown ? android.view.View.INVISIBLE : android.view.View.VISIBLE);
            }
            if(this.turboButton != null) {
                this.turboButton.setVisibility(shown ? android.view.View.INVISIBLE : android.view.View.VISIBLE);
            }
        });
    }

    /** UI thread: a tab was tapped */
    private void pickTab(final int tab) {
        this.selectedTab = tab;
        this.activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(PREF_TAB, tab).apply();
    }

    private void postPage(final int page, final boolean auto) {
        this.activity.runOnUiThread(() -> {
            if(this.mapView == null) {
                return;
            }
            this.mapView.setVisibility(page == TabBar.MAP ? android.view.View.VISIBLE : android.view.View.GONE);
            this.partyView.setVisibility(page == TabBar.PARTY ? android.view.View.VISIBLE : android.view.View.GONE);
            this.collectionView.setVisibility(page == TabBar.COLLECTION ? android.view.View.VISIBLE : android.view.View.GONE);
            this.bestiaryView.setVisibility(page == TabBar.BESTIARY ? android.view.View.VISIBLE : android.view.View.GONE);
            this.skillsView.setVisibility(page == TabBar.SKILLS ? android.view.View.VISIBLE : android.view.View.GONE);
            if(auto) {
                this.tabBar.setAutoShows(page);
            }
        });
    }

    private void postSkills(final SkillsSnapshot snapshot) {
        this.activity.runOnUiThread(() -> {
            if(this.skillsView != null) {
                this.skillsView.show(snapshot);
            }
        });
    }

    private void postParty(final PartySnapshot snapshot) {
        this.activity.runOnUiThread(() -> {
            if(this.partyView != null) {
                this.partyView.show(snapshot);
            }
        });
    }

    private void postCollection(final java.util.List<AreaTreasure.Row> rows, final int scanned, final int total, final int stardust) {
        this.activity.runOnUiThread(() -> {
            if(this.collectionView != null) {
                this.collectionView.show(rows, scanned, total, stardust);
            }
        });
    }

    private void postBestiary(final java.util.List<Bestiary.Entry> entries, final DropRate rate) {
        this.activity.runOnUiThread(() -> {
            if(this.bestiaryView != null) {
                this.bestiaryView.show(entries, rate);
            }
        });
    }

    private void postSceneTurbo(final boolean scene) {
        this.activity.runOnUiThread(() -> {
            if(this.turboButton != null) {
                this.turboButton.setSceneTurbo(scene);
            }
        });
    }

    /** A cutscene in the field (the game turns off the menu and the interaction marks); ordinary conversations don't count */
    private static boolean inScene() {
        return currentEngineState_8004dd04 instanceof SMap && gameState_800babc8 != null && gameState_800babc8.indicatorsDisabled_4e3;
    }

    private static boolean timelineEnabled() {
        try {
            final Boolean on = CONFIG.getConfig(CoreMod.ADDITION_TIMELINE_CONFIG.get());
            return on == null || on;
        } catch(final RuntimeException e) {
            return true;
        }
    }

    private static boolean cutsceneTurboEnabled() {
        try {
            final Boolean on = CONFIG.getConfig(CoreMod.CUTSCENE_TURBO_CONFIG.get());
            return on == null || on;
        } catch(final RuntimeException e) {
            return false;
        }
    }

    private static DropRate dropRate() {
        try {
            final DropRate rate = CONFIG.getConfig(CoreMod.DROP_RATE_CONFIG.get());
            return rate != null ? rate : DropRate.ORIGINAL;
        } catch(final RuntimeException e) {
            return DropRate.ORIGINAL;
        }
    }

    // ---------------------------------------------------------------- GL thread

    /**
     * Triple speed while the Turbo button is on or Cutscene Turbo sees a cutscene; never during videos. The speed the
     * player had before comes back afterwards. Not stored in the config file, so a closed app always starts at normal speed.
     */
    private void applyTurbo(final boolean wanted) {
        final boolean want = wanted && !Fmv.isPlaying;
        if(want && !this.turboOwned) {
            this.speedBeforeTurbo = Config.getGameSpeedMultiplier();
            this.turboOwned = true;
            Config.setGameSpeedMultiplierUnsaved(TURBO_SPEED);
            Log.i(TAG, "Turbo on (speed was " + this.speedBeforeTurbo + ")");
        } else if(!want && this.turboOwned) {
            this.turboOwned = false;
            Config.setGameSpeedMultiplierUnsaved(Math.max(1, this.speedBeforeTurbo));
            Log.i(TAG, "Turbo off");
        }
    }

    /** The enemies of the running battle, for the bestiary */
    private void recordEnemies() {
        if(battleState_8006e398 == null) {
            return;
        }
        final java.util.List<MonsterBattleEntity> monsters = new java.util.ArrayList<>();
        for(final ScriptState<MonsterBattleEntity> s : battleState_8006e398.aliveMonsterBents_ebc) {
            if(s != null && s.innerStruct_00 != null) {
                monsters.add(s.innerStruct_00);
            }
        }
        this.bestiary.see(monsters);
    }

    private static SecondScreenMode mode() {
        try {
            final SecondScreenMode mode = CONFIG.getConfig(CoreMod.SECOND_SCREEN_CONFIG.get());
            return mode != null ? mode : SecondScreenMode.MAP_AND_MENUS;
        } catch(final RuntimeException e) {
            return SecondScreenMode.MAP_AND_MENUS;
        }
    }

    private static MapMarkers markers() {
        try {
            final MapMarkers markers = CONFIG.getConfig(CoreMod.MAP_MARKERS_CONFIG.get());
            return markers != null ? markers : MapMarkers.EVERYTHING;
        } catch(final RuntimeException e) {
            return MapMarkers.EVERYTHING;
        }
    }

    /** A menu opened from the field or the world map (not battle or title menus) */
    private static boolean fieldMenuOpen() {
        return (currentEngineState_8004dd04 instanceof SMap || currentEngineState_8004dd04 instanceof WMap) && whichMenu_800bdc38 != WhichMenu.NONE_0;
    }

    /**
     * Presents the engine's picture on both screens. Called on the GL thread once per surface frame, instead of a plain
     * {@link AndroidGlesRenderApi#present}.
     */
    public void onGlFrame(final AndroidGlesRenderApi api, final boolean stretch) {
        final SecondScreenMode mode = this.showing ? mode() : SecondScreenMode.OFF;
        this.updateEglSurface();

        // HD background export (asked for with an EXPORT file) needs the game's files: start it once the game runs
        if(currentEngineState_8004dd04 != null) {
            final legend.severedchains.android.HdBackgrounds hd = legend.severedchains.android.HdBackgrounds.get();
            if(hd != null) {
                hd.maybeExport();
            }
            final legend.severedchains.android.HdTextures textures = legend.severedchains.android.HdTextures.get();
            if(textures != null) {
                textures.maybeExport();
            }
        }

        // With Battle/Field Frame Rate above the original, frames in between game ticks only repeat the last tick: counters and
        // sampling go by ticks so their timing stays the same
        final boolean newTick = !RENDERER.isInterpolatedFrame();
        if(newTick) {
            this.sceneFrames = inScene() ? this.sceneFrames + 1 : 0;
        }
        final boolean sceneTurbo = this.showing && this.sceneFrames > SCENE_TURBO_FRAMES && cutsceneTurboEnabled() && !Fmv.isPlaying;
        // Paused while a field menu is open: the menu covers the button on the lower screen
        this.applyTurbo((this.showing && this.turboTapped || sceneTurbo) && !fieldMenuOpen());
        if(sceneTurbo != this.sceneTurboShown) {
            this.sceneTurboShown = sceneTurbo;
            this.postSceneTurbo(sceneTurbo);
        }

        final boolean menuOpen = fieldMenuOpen();
        final boolean menu = mode == SecondScreenMode.MAP_AND_MENUS && this.eglSurface != null && menuOpen && api.hasFrozenPicture();
        // A moved menu keeps the original 4:3 shape (2D Widescreen Mode = Expanded would widen it to the top screen's shape,
        // leaving wide black bands on the nearly square lower screen); the top screen shows the kept picture meanwhile
        RENDERER.setNarrowMenu(menu);
        if(menu) {
            api.present(stretch, true);
            // The whole render picture holds the native 2D layer, stretched: shown at the native shape
            final float aspect = (float)RENDERER.getNativeWidth() / RENDERER.getNativeHeight();
            // Shops: the menu moves to the top and the shop helper fills the space below it
            if(++this.shopCounter >= MAP_SAMPLE_INTERVAL || !this.shopShown) {
                this.shopCounter = 0;
                ShopSnapshot shop;
                try {
                    shop = ShopSnapshot.sample();
                } catch(final RuntimeException e) {
                    Log.w(TAG, "Shop sampling failed", e);
                    shop = null;
                }
                if(shop != null || this.shopShown) {
                    this.shopShown = shop != null;
                    this.postShop(shop, Math.min(this.menuHeight, Math.round(this.menuWidth / aspect)));
                }
            }
            final String error = api.presentTo(this.eglSurface, this.menuWidth, this.menuHeight, 0.0f, aspect, this.shopShown);
            if(error != null && this.menuErrorLogs < 10) {
                this.menuErrorLogs++;
                Log.w(TAG, "Menu copy to the lower screen failed: " + error);
            }
        } else {
            if(this.shopShown) {
                this.shopShown = false;
                this.postShop(null, 0);
            }
            api.present(stretch, false);
            // The field fades to black before a menu opens: keep the last picture from before the fade
            if(fullScreenEffect_800bb140._24 != 1) {
                api.copyHostToFrozen();
            }
        }

        if(menuOpen != this.lastMenuOpen) {
            this.lastMenuOpen = menuOpen;
            Log.i(TAG, "Field menu " + (menuOpen ? "opened" : "closed") + ": mode " + mode + ", lower surface " + (this.eglSurface != null ? this.menuWidth + "x" + this.menuHeight : "none") +
                ", kept picture " + api.hasFrozenPicture() + ", native " + RENDERER.getNativeWidth() + "x" + RENDERER.getNativeHeight());
            this.menuErrorLogs = 0;
        }

        if(menu != this.menuActive || menu != this.lastMenuShownOnUi) {
            Log.i(TAG, "Lower screen shows " + (menu ? "the menu" : "the map"));
            this.menuActive = menu;
            this.lastMenuShownOnUi = menu;
            this.postMenuShown(menu);
        }

        if(!newTick) {
            return;
        }

        // Battles: party and enemy panel instead of the map
        final boolean battle = mode != SecondScreenMode.OFF && currentEngineState_8004dd04 instanceof Battle;
        if(battle) {
            if(++this.frameCounter >= MAP_SAMPLE_INTERVAL || !this.battleShown) {
                this.frameCounter = 0;
                BattleSnapshot snapshot;
                try {
                    snapshot = BattleSnapshot.sample((Battle)currentEngineState_8004dd04);
                } catch(final RuntimeException e) {
                    Log.w(TAG, "Battle sampling failed", e);
                    snapshot = BattleSnapshot.EMPTY;
                }
                this.battleShown = true;
                this.postBattle(snapshot);
                try {
                    this.recordEnemies();
                } catch(final RuntimeException e) {
                    Log.w(TAG, "Bestiary update failed", e);
                }
            }
            // The Addition time line needs every frame while an Addition runs
            BattleSnapshot.AdditionTiming timing = null;
            try {
                if(timelineEnabled()) {
                    timing = BattleSnapshot.sampleTiming();
                }
            } catch(final RuntimeException e) {
                Log.w(TAG, "Addition timing unavailable", e);
            }
            final int key = timing == null ? Integer.MIN_VALUE : timing.frame() * 31 + java.util.Arrays.hashCode(timing.result());
            if(key != this.lastTimingFrame) {
                this.lastTimingFrame = key;
                this.postTiming(timing);
            }
            return;
        }
        if(this.battleShown) {
            this.battleShown = false;
            this.bestiary.battleEnded();
            this.lastTimingFrame = Integer.MIN_VALUE;
            this.postTiming(null);
            this.postBattle(null);
        }

        // Which page: the chosen tab, or for Auto the map, or the party during a longer scene
        final int tab = this.selectedTab;
        final int page = tab == TabBar.AUTO ? (this.sceneFrames > SCENE_FRAMES ? TabBar.PARTY : TabBar.MAP) : tab;
        if(page != this.shownPage) {
            this.shownPage = page;
            this.pageCounter = Integer.MAX_VALUE / 2;
            this.postPage(page, tab == TabBar.AUTO);
        } else if(tab == TabBar.AUTO) {
            this.postPageHintOnce(page);
        }
        if(page == TabBar.PARTY) {
            if(!menu && ++this.pageCounter >= MAP_SAMPLE_INTERVAL) {
                this.pageCounter = 0;
                try {
                    this.postParty(PartySnapshot.sample());
                } catch(final RuntimeException e) {
                    Log.w(TAG, "Party sampling failed", e);
                }
            }
            return;
        }
        if(page == TabBar.SKILLS) {
            if(!menu && ++this.pageCounter >= 30) {
                this.pageCounter = 0;
                try {
                    this.postSkills(SkillsSnapshot.sample());
                } catch(final RuntimeException e) {
                    Log.w(TAG, "Skills sampling failed", e);
                }
            }
            return;
        }
        if(page == TabBar.BESTIARY) {
            if(!menu && ++this.pageCounter >= 30) {
                this.pageCounter = 0;
                this.postBestiary(this.bestiary.entries(), dropRate());
            }
            return;
        }
        if(page == TabBar.COLLECTION) {
            if(!menu && ++this.pageCounter >= 30) {
                this.pageCounter = 0;
                try {
                    final int[] progress = new int[2];
                    final java.util.List<AreaTreasure.Row> rows = AreaTreasure.checklist(progress);
                    this.postCollection(rows, progress[0], progress[1], gameState_800babc8 != null ? gameState_800babc8.stardust_9c : 0);
                } catch(final RuntimeException e) {
                    Log.w(TAG, "Collection sampling failed", e);
                }
            }
            return;
        }

        if(mode != SecondScreenMode.OFF && !menu && ++this.frameCounter >= MAP_SAMPLE_INTERVAL) {
            this.frameCounter = 0;
            MapSnapshot snapshot;
            try {
                snapshot = this.sampler.sample(markers());
            } catch(final RuntimeException e) {
                Log.w(TAG, "Map sampling failed", e);
                snapshot = MapSnapshot.EMPTY;
            }
            this.postMap(snapshot);
        } else if(mode == SecondScreenMode.OFF && this.frameCounter != -1) {
            this.frameCounter = -1;
            this.postMap(MapSnapshot.EMPTY);
        }
    }

    private int hintPage = -1;

    /** Keeps the Auto tab's hint right when the tab was switched to Auto while the page stayed the same */
    private void postPageHintOnce(final int page) {
        if(page != this.hintPage) {
            this.hintPage = page;
            this.postPage(page, true);
        }
    }

    private void updateEglSurface() {
        final Surface surface = this.menuSurface;
        if(surface == this.eglSourceSurface) {
            return;
        }
        this.releaseEglSurface();
        if(surface == null || !surface.isValid()) {
            return;
        }

        final EGLDisplay display = EGL14.eglGetCurrentDisplay();
        final EGLContext context = EGL14.eglGetCurrentContext();
        final EGLSurface draw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW);
        final EGLSurface read = EGL14.eglGetCurrentSurface(EGL14.EGL_READ);
        final int[] value = new int[1];
        EGL14.eglQueryContext(display, context, EGL14.EGL_CONFIG_ID, value, 0);
        final EGLConfig[] configs = new EGLConfig[1];
        final int[] count = new int[1];
        if(!EGL14.eglChooseConfig(display, new int[] {EGL14.EGL_CONFIG_ID, value[0], EGL14.EGL_NONE}, 0, configs, 0, 1, count, 0) || count[0] == 0) {
            Log.w(TAG, "No EGL config for the menu surface");
            this.eglSourceSurface = surface;
            return;
        }
        final EGLSurface created = EGL14.eglCreateWindowSurface(display, configs[0], surface, new int[] {EGL14.EGL_NONE}, 0);
        this.eglSourceSurface = surface;
        if(created == null || created == EGL14.EGL_NO_SURFACE) {
            Log.w(TAG, "eglCreateWindowSurface failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
            return;
        }
        // Don't let the second display's vsync hold up the main one
        if(EGL14.eglMakeCurrent(display, created, created, context)) {
            EGL14.eglSwapInterval(display, 0);
        }
        EGL14.eglMakeCurrent(display, draw, read, context);
        this.eglSurface = created;
    }

    private void releaseEglSurface() {
        if(this.eglSurface != null) {
            EGL14.eglDestroySurface(EGL14.eglGetCurrentDisplay(), this.eglSurface);
            this.eglSurface = null;
        }
        this.eglSourceSurface = null;
        this.menuActive = false;
    }
}
