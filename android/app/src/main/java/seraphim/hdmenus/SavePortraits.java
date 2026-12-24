package seraphim.hdmenus;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import legend.game.android.Awt.ImageIO;
import legend.core.gpu.Bpp;
import legend.core.renderer.*;
import legend.game.Menus;
import legend.game.inventory.screens.*;
import legend.game.inventory.screens.controls.*;
import legend.game.saves.SeveredSavedGame;
import legend.game.types.*;

import static legend.core.GameEngine.RENDERER;
import static legend.game.SItem.menuStack;

/** HD portraits on save cards. Saves carry their own copy of each portrait, so stock ones are recognised by their pixels. */
final class SavePortraits {
    private static final String[] RETAIL={"dart","lavitz","shana","rose","haschel","albert","meru","kongol","miranda"};
    private static final Map<String,String> FACES=Map.of(
        "7b56441a565e6031549c378d517653605d18a02ba89a5ba7bf11c92eec6213d0","albert",
        "bbc8240c43f4b3dbb42dbcb44eaa673be8d773575f7753f3bb66e7c99ec99427","dart",
        "b53e1efb5c1c2863019b663c7c35d3213a8b37043af095e6390b78e68ef6ca5b","haschel",
        "78c1989d15334aae6b8bd77e1041061df85f660f3a7a65a44bb8b57f4572a6b0","kongol",
        "9b9164cb3b17cf60ee9fdc2ce544a1fda1b414652abcb05c38a8ca9d0a4ee613","lavitz",
        "d1c80552f1b70e8d49fc3820dd7587548d4dd4f1afe3a0e6fe7784a011f861c6","meru",
        "6a88cbe47ba4fbb656d69d2cdb30f48f497453c8682da1d91e91bdfc8fb16485","miranda",
        "a0385ecbbda32d9a40cf460a83a64bc97804746529409b8cdaf935c1c351d37e","rose",
        "70528efe3658d9218d94cfa8770449b9803c248500fd401a70ce0552f67bb170","shana");
    private static final Map<String,String> RETAIL_FILES=Map.of(
        "files/SECT/DRGN0.BIN/6665","1908bb355905ab3d2cc1c4746ed57a7ef1c29c71bbe57e908d4a1e0b37fcf1ea",
        "files/SECT/DRGN0.BIN/6666","e2d17c807eadef88795fcb7dbb85cc94046b9e3de809d66df569bb3cb4dc0be4");

    private static final Map<SeveredSaveCard,String[]> cards=new WeakHashMap<>();
    private static final Map<Region,Obj> pieces=new HashMap<>();
    private static Field batch,mesh,start,textures,screens,saved,cardTexture,cardMesh;
    private static Obj quad;
    private static Boolean stockRetail;
    private static boolean inside,disabled;
    private record Region(int x,int y,int w,int h) {}

    private SavePortraits() {}

    private static Field field(Class<?> owner,String name) throws ReflectiveOperationException {
        var f=owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    static void bind() {
        if(batch!=null || disabled)return;
        try {
            mesh=field(QueuedModel.class,"obj");
            start=field(QueuedModel.class,"startVertex");
            textures=field(QueuedModel.class,"textures");
            screens=field(MenuStack.class,"screens");
            saved=field(SeveredSaveCard.class,"savedGame");
            cardTexture=field(SeveredSaveCard.class,"texture");
            cardMesh=field(SeveredSaveCard.class,"obj");
            batch=field(RenderEngine.class,"mainBatch");
        } catch(ReflectiveOperationException | RuntimeException ex) {fail(ex);}
    }
    private static void fail(Exception ex) {
        disabled=true;
        System.err.println("HD menus: keeping original save portraits. "+ex);
    }

    /** Menus queue their models after RenderEvent, so run once the whole frame has been queued. */
    static void hook() {
        if(inside || disabled)return;
        class Late implements Runnable {
            Runnable previous;
            @Override public void run() {
                inside=true;
                try {previous.run();} finally {inside=false;}
                if(!disabled && HDMenus.inMenu() && HDMenusConfigs.hdPortraits()) {
                    try {replace();} catch(ReflectiveOperationException | RuntimeException ex) {fail(ex);}
                }
            }
        }
        var late=new Late();
        late.previous=RENDERER.setRenderCallback(late);
    }

    private static void replace() throws ReflectiveOperationException {
        var open=new ArrayList<SeveredSaveCard>();
        boolean retail=false;
        for(var screen:(Deque<?>)screens.get(menuStack)) {
            if(!(screen instanceof MenuScreen menu))continue;
            for(var control:menu) {
                if(control instanceof SeveredSaveCard card)open.add(card);
                if(control instanceof RetailSaveCard)retail=true;
            }
        }
        if(open.isEmpty() && !retail)return;
        var ui=retail && Menus.uiFile_800bdc3c!=null ? Menus.uiFile_800bdc3c.portraits_cfac() : null;
        var queue=((RenderBatch)batch.get(RENDERER)).orthoPool;
        for(int i=0;i<queue.size();i++) {
            if(!(queue.get(i) instanceof QueuedModelStandard model))continue;
            var obj=mesh.get(model);
            if(obj==null)continue;
            var texture=((Texture[])textures.get(model))[0];
            if(ui!=null && obj==ui.obj && texture==null) {
                retail(model,ui);
                continue;
            }
            for(var card:open) {
                if(obj==cardMesh.get(card) && texture==cardTexture.get(card)) {
                    saved(model,card);
                    break;
                }
            }
        }
    }

    private static void saved(QueuedModelStandard model,SeveredSaveCard card) throws IllegalAccessException {
        int first=start.getInt(model);
        if(first<0 || first%4!=0)return;
        var names=cards.get(card);
        if(names==null)cards.put(card,names=identify((SeveredSavedGame)saved.get(card)));
        if(first/4>=names.length || names[first/4]==null)return;
        var face=HDMenus.portrait(names[first/4]);
        if(face==null)return;
        if(quad==null) {
            quad=new QuadBuilder("HD save portrait").bpp(Bpp.BITS_24).posSize(48,48).uvSize(1,1).build();
            quad.persistent=true;
        }
        mesh.set(model,quad);
        model.vertices(0,4).texture(face).translucency(Translucency.HALF_B_PLUS_HALF_F).useTextureAlpha();
    }

    private static String[] identify(SeveredSavedGame save) {
        var names=new String[save.charPortraits.size()];
        try {
            var atlas=ImageIO.read(new ByteArrayInputStream(save.atlas.getBytes()));
            if(atlas==null)return names;
            for(int i=0;i<names.length;i++) {
                var r=save.charPortraits.get(i);
                if(r.w!=48 || r.h!=48 || r.x<0 || r.y<0 || r.x>atlas.getWidth()-48 || r.y>atlas.getHeight()-48)continue;
                var rgba=new byte[48*48*4];
                int n=0;
                for(int y=0;y<48;y++)for(int x=0;x<48;x++) {
                    int p=atlas.getRGB(r.x+x,r.y+y);
                    rgba[n++]=(byte)(p>>>16);
                    rgba[n++]=(byte)(p>>>8);
                    rgba[n++]=(byte)p;
                    rgba[n++]=(byte)(p>>>24);
                }
                names[i]=FACES.get(hash(rgba));
            }
        } catch(IOException | RuntimeException ex) {
            System.err.println("HD menus: keeping original portraits of a save. "+ex);
        }
        return names;
    }

    // Retail portraits are drawn as one pass for each colour channel, some of them in several strips.
    private static void retail(QueuedModelStandard model,UiType ui) throws IllegalAccessException {
        if(ui.entries_08.length!=RETAIL.length || !stockRetail())return;
        int first=start.getInt(model);
        for(int i=0;i<RETAIL.length;i++)for(var m:ui.entries_08[i].metrics_00()) {
            if(m.vertexStart!=first)continue;
            if(m.getClass()!=RenderableMetrics14.class || (m.tpage_06&0x60)!=0x20)return;
            int channel=switch(m.clut_04){case 0xff6b->0;case 0xffab->1;case 0xffeb->2;default->-1;};
            if(channel<0)return;
            var face=HDMenus.portrait(RETAIL[i]);
            if(face==null)return;
            mesh.set(model,pieces.computeIfAbsent(new Region((int)m.x_02,(int)m.y_03,m.width_08,m.height_0a),SavePortraits::piece));
            // The red pass draws the whole picture and the others nothing. Adding up
            // channels only works over the black backing of the original art.
            model.vertices(0,channel==0?4:0).texture(face)
                .translucency(Translucency.HALF_B_PLUS_HALF_F).useTextureAlpha();
            return;
        }
    }
    private static Obj piece(Region r) {
        var obj=new QuadBuilder("HD retail portrait").bpp(Bpp.BITS_24).posSize(1,1)
            .uv(r.x/48f,r.y/48f).uvSize(r.w/48f,r.h/48f).build();
        obj.persistent=true;
        return obj;
    }
    private static boolean stockRetail() {
        if(stockRetail==null) {
            stockRetail=true;
            for(var file:RETAIL_FILES.entrySet()) {
                try {
                    if(!hash(Files.readAllBytes(legend.core.GamePaths.root().resolve(file.getKey()))).equals(file.getValue()))stockRetail=false;
                } catch(IOException ex) {stockRetail=false;}
            }
        }
        return stockRetail;
    }
    private static String hash(byte[] data) {
        try {return String.format("%064x",new java.math.BigInteger(1,MessageDigest.getInstance("SHA-256").digest(data)));}
        catch(NoSuchAlgorithmException ex) {throw new AssertionError(ex);}
    }
}
