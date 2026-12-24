package seraphim.hdmenus;

import legend.core.font.Font;
import legend.core.gpu.Bpp;
import legend.core.gte.MV;
import legend.core.renderer.*;
import legend.game.Menus;
import legend.game.inventory.WhichMenu;
import legend.game.modding.events.RenderEvent;
import legend.game.textures.TextureAtlas;
import legend.game.textures.TextureAtlasIcon;
import legend.game.types.*;

import org.joml.Vector2f;
import org.legendofdragoon.modloader.events.EventListener;
import org.legendofdragoon.modloader.registries.RegistryId;

import legend.game.android.Awt.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.*;

import static legend.core.GameEngine.*;

/** From Limitless Dragoon (qmqz/Limitless-Dragoon 543a9ad53, bundled-mods/src/HDMenus, AGPL-3.0), with the fork's Android
 *  patches; java.awt calls go to legend.game.android.Awt (Canvas), data comes from the mod's jar on the device (Res). */
public final class HDMenus {
    private static Field readField(Class<?> type,String name) throws ReflectiveOperationException {
        Field f=type.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private static Field mesh, palette, page, drawList, icons;
    private static Obj quad;
    private static TextureAtlas seenAtlas;
    private static final Map<Key,Sprite> sprites=new HashMap<>();
    private static final Map<String,Texture> portraits=new HashMap<>();
    private static final Map<Font,Font> fonts=new IdentityHashMap<>();
    private static final Set<String> party=Set.of("dart","lavitz","shana","rose","haschel","albert","meru","kongol","miranda","divine");
    private static boolean active;
    /** Whether the mod's jar is on the device */
    public static boolean available() { return Res.available(); }

    public HDMenus() {
        try {
            mesh=readField(QueuedModel.class,"obj");
            palette=readField(QueuedModel.class,"clutOverride");
            page=readField(QueuedModel.class,"tpageOverride");
            drawList=readField(Menus.class,"renderables");
            icons=readField(TextureAtlas.class,"icons");
            SavePortraits.bind();
            EVENTS.register(this);
        } catch(ReflectiveOperationException e) {
            System.err.println("HD menus: incompatible renderer, keeping retail UI. "+e);
        }
    }


    // Give the two unmatched registry names independent slots instead of index zero.
    @EventListener public void aliases(legend.game.textures.RegisterAtlasTexturesEvent event) {
        event.add(legend.lodmod.LodMod.id("dragon_blocker"),legend.game.textures.Image.load(legend.core.GamePaths.gfx().resolve("goods/dragon_block_staff.png")));
        event.add(legend.lodmod.LodMod.id("gold_dragoon_spirit_2"),legend.game.textures.Image.load(legend.core.GamePaths.gfx().resolve("goods/yellow_stone.png")));
    }
    private static UiType goodsType,navUi;
    private static final Map<String,Texture> goodsArt=new HashMap<>();
    private static void prepareGoods(UiType type) {
        if(goodsType==type)return;
        goodsType=type;
        int index=0;
        for(var id:REGISTRIES.goods) {
            if(getTextureAtlas().getIcon(id)==null)continue;
            var parts=type.entries_08[index++].metrics_00();
            if(!id.equals(legend.lodmod.LodMod.id(id.entryId())))continue;
            String name=switch(id.entryId()){
                case "dragon_blocker" -> "dragon_block_staff";
                case "gold_dragoon_spirit_2" -> "spirit19";
                default -> id.entryId();
            };
            var m=parts[0];
            if(m.getClass()!=legend.lodmod.GoodsIcon.Metrics.class)continue;
            var tex=goodsArt.computeIfAbsent(name,n->{
                try(var stream=Res.open("items/"+n+".png")){
                    if(stream==null)return null;
                    var art=legend.game.android.Awt.ImageIO.read(stream);
                    var pad=new BufferedImage(256,256,BufferedImage.TYPE_INT_ARGB);
                    var g=pad.createGraphics();
                    g.setRenderingHint(legend.game.android.Awt.RenderingHints.KEY_INTERPOLATION,legend.game.android.Awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g.drawImage(art,22,22,212,212,null);
                    g.dispose();
                    System.out.println("HD goods "+id);
                    return upload("HD goods "+n,pad);
                }catch(java.io.IOException ex){return null;}
            });
            if(tex==null)continue;
            var hd=new legend.lodmod.GoodsIcon.Metrics(m.u_00,m.v_01,0,0,16,16,m.textureWidth,m.textureHeight){
                @Override public void useTexture(QueuedModelStandard model){
                    try{mesh.set(model,quad);}catch(IllegalAccessException ex){super.useTexture(model);return;}
                    model.vertices(0,4).texture(tex).useTextureAlpha().translucency(Translucency.HALF_B_PLUS_HALF_F);
                }
            };
            hd.vertexStart=m.vertexStart;
            parts[0]=hd;
        }
    }

    // GameEngine loads a fresh atlas whenever a campaign's registries boot.
    @EventListener public void tick(RenderEvent event) {
        SavePortraits.hook();
        if(Menus.uiFile_800bdc3c==null)return;
        if(quad==null) {
            quad=new QuadBuilder("HD menu sprite").bpp(Bpp.BITS_24).posSize(1,1).uv(0,0).uvSize(1,1).build();
            quad.persistent=true;
            System.out.println("HD menus: registered sprite, font and portrait renderers");
        }
        Font f=DEFAULT_FONT;
        if(!broken && f.getClass()==Font.class && f.path!=null && (f.path.endsWith(Path.of("fonts","smooth.json")) || f.path.endsWith(Path.of("fonts","default.json")))) {
            try {
                TypeFace.advance('H');
                DEFAULT_FONT=fonts.computeIfAbsent(f,Lettering::new);
            } catch(RuntimeException | LinkageError e) {fail(e);}
        }
        active=inMenu();
        if(active && seenAtlas!=getTextureAtlas()) {
            seenAtlas=getTextureAtlas();
            if(seenAtlas!=null) registerPortraits(seenAtlas);
        }
        // Menus queues after RenderEvent and consumes the queue at the start of
        // the next game callback. This also catches freshly resized nine-slices.
        if(active)RENDERER.addTask(HDMenus::prepare);
    }

    /** Null if there's no HD art for this character */
    static Texture portrait(String name){return portraits.computeIfAbsent(name,MenuPortrait::load);}

    private static boolean broken;
    static void fail(Throwable e) {
        if(!broken)android.util.Log.e("HdMenus","HD menus: keeping original menus",e);
        broken=true;
        active=false;
    }
    /** The battle results screen (EXP, gold, items) uses the same portrait icons as the menus */
    static boolean resultsScreen(){
        try {return !broken && legend.game.SItem.menuStack.findScreen(legend.game.inventory.screens.PostBattleScreen.class)!=null;}
        catch(RuntimeException e) {return false;}
    }
    static boolean inMenu(){return !broken && Menus.whichMenu_800bdc38!=WhichMenu.NONE_0;}

    @SuppressWarnings("unchecked")
    private static void prepare() {
        try {
            var ui=Menus.uiFile_800bdc3c.uiElements_0000();
            if(ui!=navUi){
                for(int id=37;id<=177;id++){
                    if(NavArt.kind(id,0)<0)continue;
                    var parts=ui.entries_08[id].metrics_00();
                    prepare(parts);
                    for(int n=0;n<parts.length;n++)if(parts[n] instanceof HDMetric m)m.nav=NavArt.kind(id,n);
                }
                navUi=ui;
            }
            NavArt.advance();
            for(Renderable58 r:(List<Renderable58>)drawList.get(null)) {
                if(r.tpage_2c!=0x19 || r.useOriginalTpage || r.uiType_20==null)continue;
                UiType t=r.uiType_20;
                if(t.entries_08.length>0 && t.entries_08[0].metrics_00() instanceof legend.lodmod.GoodsIcon.Metrics[]){prepareGoods(t);continue;}
                if(t!=Menus.uiFile_800bdc3c.uiElements_0000() && t!=Menus.uiFile_800bdc3c.itemIcons_c6a4() && t.entries_08.length!=1)continue;
                if(r.glyph_04<0 || r.glyph_04>=t.entries_08.length)continue;
                prepare(t.entries_08[r.glyph_04].metrics_00());
                if((r.flags_00&Renderable58.FLAG_NO_ANIMATION)==0){
                    if(r.glyph_04+1<t.entries_08.length)prepare(t.entries_08[r.glyph_04+1].metrics_00());
                    if(r.glyph_04>0)prepare(t.entries_08[r.glyph_04-1].metrics_00());
                }
            }
        } catch(IllegalAccessException | RuntimeException | LinkageError | OutOfMemoryError e) {fail(e);}
    }

    private static void prepare(RenderableMetrics14[] metrics) {
        if(metrics.length==0 || metrics[0] instanceof HDMetric)return;
        Frames.align(metrics);
        for(int k=0;k<metrics.length;k++) {
            var m=metrics[k];
            if(m!=null && m.getClass()==RenderableMetrics14.class)metrics[k]=new HDMetric(m);
        }

    }

    // The engine still animates, clips, tints, positions and layers the original
    // glyphs. Replace only texture sampling, after all palette overrides resolve.
    private static final class HDMetric extends RenderableMetrics14 {
        private int nav=-1;
        private Key last;
        private Sprite sprite;
        HDMetric(RenderableMetrics14 m) {
            super(m.u_00,m.v_01,m.x_02,m.y_03,m.clut_04,m.tpage_06,m.width_08,m.height_0a,
                m.textureWidth,m.textureHeight,m.widthScale_10,m.heightScale_12);
            vertexStart=m.vertexStart;
        }
        @Override public void useTexture(QueuedModelStandard model) {
            if(!active || width_08==0 || height_0a==0)return;
            try {
                if(nav>=0){
                    
                    mesh.set(model,quad);
                    model.vertices(0,4).texture(NavArt.get(nav)).useTextureAlpha().translucency(Translucency.HALF_B_PLUS_HALF_F);
                    return;
                }
                Vector2f tp=(Vector2f)page.get(model),cl=(Vector2f)palette.get(model);
                if(tp.x!=64 || tp.y!=256 || cl.x<144 || cl.x>176 || cl.y<496 || cl.y>511)return;
                if(cl.x==144 && cl.y==496 && u_00<128 && v_01<96 && Parchment.draw(this,model,mesh))return;
                if(last==null || last.cx!=(int)cl.x || last.cy!=(int)cl.y) {
                    int w=Math.max(1,(int)textureWidth),h=Math.max(1,(int)textureHeight);
                    last=new Key((int)u_00,(int)v_01,w,h,(int)cl.x,(int)cl.y);
                    sprite=sprites.computeIfAbsent(last,HDMenus::create);
                }
                mesh.set(model,quad);
                model.vertices(0,4).texture(sprite.texture);
                if(sprite.blend)model.useTextureAlpha().translucency(Translucency.HALF_B_PLUS_HALF_F);
            } catch(IllegalAccessException | RuntimeException | LinkageError | OutOfMemoryError e) {fail(e);}
        }
    }
    private record Key(int u,int v,int w,int h,int cx,int cy){}
    private record Sprite(Texture texture,boolean blend){}

    private static Sprite create(Key k) {
        var icon=ItemArt.draw(k.u,k.v,k.w,k.h,k.cx,k.cy);
        if(icon!=null)return new Sprite(upload("HD menu icon",icon),true);
        int[] colors=new int[16];
        for(int i=0;i<16;i++) {
            int p=GPU.getPixel15(k.cx+i,k.cy);
            colors[i]=p==0 ? 0 : ((p&0x8000)!=0?0xff000000:0x7f000000) |
                    ((p&31)*255/31)<<16 | (p>>5&31)*255/31<<8 | (p>>10&31)*255/31;
        }
        var image=(k.cx==144 && k.cy<=498 || k.cx==176) ? Lettering.print(k.u,k.v,k.w,k.h,colors[1]) : null;
        if(image!=null)return new Sprite(upload("HD menu label",image),true);

        image=Frames.draw(k.u,k.v,k.w,k.h,k.cx,k.cy,colors);
        if(image!=null)return new Sprite(upload("HD menu frame",image,false),false);
        int[] src=new int[k.w*k.h];
        boolean opaque=false,semi=false;
        for(int y=0;y<k.h;y++)for(int x=0;x<k.w;x++) {
            int u=k.u+x;
            int col=colors[GPU.getPixel15(64+u/4,256+k.v+y)>>(4*(u&3))&15];
            src[y*k.w+x]=col;
            if(col<0)semi=true;
            if(col>0)opaque=true;
        }
        boolean paper=k.cx==144 && k.cy==496 && k.v<96 && k.u<128;
        if(!semi && opaque)for(int j=0;j<src.length;j++)if(src[j]!=0)src[j]|=0xff000000;
        image=Resample.enlarge(src,k.w,k.h,8,paper,semi,k.v>=192 || (!paper && !semi && (k.w<=16 && k.h<=16)));
        // The PSX high bit selects a render pass. Opaque ink must write depth
        // before the additive panel tint, including transparent holes between rules.
        boolean blend=!semi && opaque && k.v>=192;
        if(!blend && !semi) {
            int[] pix=((legend.game.android.Awt.DataBufferInt)image.getRaster().getDataBuffer()).getData();
            for(int i=0;i<pix.length;i++)pix[i]=(pix[i]>>>24)<128?0:pix[i]&0xffffff;
        }
        return new Sprite(upload("HD menu tile",image,blend),blend);
    }

    static Texture upload(String name,BufferedImage image) {return upload(name,image,true);}
    private static Texture upload(String name,BufferedImage image,boolean filter) {
        int w=image.getWidth(),h=image.getHeight();
        var b=java.nio.ByteBuffer.allocateDirect(w*h*4);
        try {
            int[] data=image.getRGB(0,0,w,h,null,0,w);
            for(int c:data)b.put((byte)(c>>16)).put((byte)(c>>8)).put((byte)c).put((byte)(c>>>24));
            b.flip();
            Texture t=Texture.create(name,builder->{
                builder.data(b,w,h);
                builder.minFilter(filter);builder.magFilter(filter);
                builder.wrapS(false);builder.wrapT(false);
            });
            t.persistent=true;
            return t;
        } finally {}
    }

    @SuppressWarnings("unchecked")
    private static void registerPortraits(TextureAtlas atlas) {
        try {
            Map<RegistryId,TextureAtlasIcon> map=(Map<RegistryId,TextureAtlasIcon>)icons.get(atlas);
            for(var e:map.entrySet()) {
                var source=e.getValue();
                String name=e.getKey().entryId();
                if(!party.contains(name) || source.rect.w!=48 || source.rect.h!=48 || source.getClass()!=TextureAtlasIcon.class)continue;
                var id=e.getKey();
                if(!REGISTRIES.characterTemplates.hasEntry(id))continue;
                e.setValue(new TextureAtlasIcon(atlas,source.rect,0) {
                    @Override public QueuedModelStandard render(MV mv) {
                        if(!(inMenu() || resultsScreen()) || !HDMenusConfigs.hdPortraits())return source.render(mv);
                        var hd=portraits.computeIfAbsent(name,key->{
                            var portrait=MenuPortrait.load(name);
                            if(portrait!=null)return portrait;
                            var art=REGISTRIES.characterTemplates.getEntry(id).get().loadPortrait();
                            if(art==null || art.width!=48 || art.height!=48)return null;
                            int[] data=new int[48*48];
                            for(int i=0;i<data.length;i++) {
                                int j=i*4;
                                if(art.data[j+3]!=0)data[i]=0xff000000 | (art.data[j]&255)<<16 | (art.data[j+1]&255)<<8 | art.data[j+2]&255;
                            }
                            return upload("HD portrait "+name,Resample.enlarge(data,48,48,8,false,false,true));
                        });
                        if(hd==null)return source.render(mv);
                        return RENDERER.queueOrthoModel(quad,mv,QueuedModelStandard.class).texture(hd)
                                .translucency(Translucency.HALF_B_PLUS_HALF_F).useTextureAlpha();
                    }
                });
            }
        } catch(IllegalAccessException | RuntimeException | LinkageError | OutOfMemoryError e) {fail(e);}
    }
}









