package seraphim.world;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import legend.core.renderer.*;
import legend.game.modding.events.RenderEvent;
import legend.game.modding.coremod.CoreMod;
import legend.game.wmap.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Vector3f;
import org.legendofdragoon.modloader.events.EventListener;

import static legend.core.GameEngine.CONFIG;
import static legend.core.GameEngine.RENDERER;
import static legend.game.EngineStates.currentEngineState_8004dd04;
import static legend.game.Graphics.vsyncMode_8007a3b8;

/** Modify only the submitted world-map effects. VRAM remains available to the
 * original shaders, menus, scenery, paths and icons.
 * From Limitless Dragoon (qmqz/Limitless-Dragoon 543a9ad53, bundled-mods/src/WorldFX-v06, AGPL-3.0). Android port: data from
 * the mod's jar on the device, engine fields through getters, the HD World Map Water option in CoreMod, the ocean textures on
 * units 6-7 (our HD lookups use 2-5), and no planar scenery reflection (OceanReflection): the sea reflects the sky. */
public final class WorldFX {
    static final java.nio.file.Path JAR=legend.core.GamePaths.root().resolve("Dragoon4K/mods/WorldFX-v06.jar");
    private static java.util.zip.ZipFile zip;
    private static final int COAST_UNIT=6, SLOPES_UNIT=7;

    /** Whether the mod's jar is on the device */
    public static boolean available() { return java.nio.file.Files.isRegularFile(JAR); }

    /** An entry below seraphim/world/ of the jar, or null */
    private static synchronized java.io.InputStream data(String name)throws IOException {
        if(zip==null) zip=new java.util.zip.ZipFile(JAR.toFile());
        var entry=zip.getEntry("seraphim/world/"+name);
        if(entry==null) return null;
        try(var in=zip.getInputStream(entry)) {
            var bytes=new byte[(int)entry.getSize()];
            new DataInputStream(in).readFully(bytes);
            return new java.io.ByteArrayInputStream(bytes);
        }
    }

    private static final Logger LOG=LogManager.getLogger(WorldFX.class);
    private static final int[] SNOW={0,1,2,3,2,1};
    private static final int STRIDE=16;
    private final Map<String,Texture> textures=new HashMap<>();
    private final Set<String> reported=new HashSet<>();
    /** Vertices as the game built them, so the option can be turned off while the map is loaded */
    private final Map<Mesh,float[]> originals=new IdentityHashMap<>();
    private final int[] terrainParts=new int[8], refinedCounts=new int[8];
    private WMap current;
    private WaterAnimation20 previous;
    private final OceanShader oceanShader=new OceanShader();
    private OceanSurface oceanSurface;
    private String activeCoast;
    private float waterRows,lastTick;
    private float[] offsets=new float[0];

    public WorldFX() {
        try {
            try(var stream=data("coasts.bin")) {
                if(stream==null)throw new IOException("Missing coast routes");
                var routes=new DataInputStream(stream);
                for(int i=0;i<terrainParts.length;i++) {
                    terrainParts[i]=routes.readUnsignedByte();
                    refinedCounts[i]=routes.readInt();
                }
            }
            legend.core.GameEngine.EVENTS.register(this);
        } catch(IOException | RuntimeException ex) {
            LOG.warn("Unsupported renderer, keeping original world-map effects",ex);
        }
    }

    private Texture texture(String name)throws IOException {
        Texture present=textures.get(name);
        if(present!=null)return present;
        var input=data(name+".dat");
        if(input==null)throw new IOException(name);
        try(var in=new DataInputStream(input)) {
            int w=in.readUnsignedShort(),h=in.readUnsignedShort(),n=in.readUnsignedByte();
            int max=2048;
            if(w==0||w>max||h==0||h>max||(n!=1&&n!=3))throw new IOException(name);
            byte[] raw=new byte[w*h*n];
            in.readFully(raw);
            var pixels=java.nio.ByteBuffer.allocateDirect(w*h*4);
            {
                for(int i=0;i<raw.length;i+=n) {
                    if(n==3)pixels.put(raw,i,3);
                    else pixels.put(raw[i]).put(raw[i]).put(raw[i]);
                    pixels.put((byte)255);
                }
                pixels.flip();
                boolean sea=name.startsWith("sea");
                Texture t=Texture.create("WorldFX "+name,b->{
                    b.data(pixels,w,h);
                    b.minFilter(true);b.magFilter(true);
                    b.wrapS(sea);b.wrapT(sea||name.equals("wake"));
                });
                t.persistent=true;
                textures.put(name,t);
                return t;
            }
        }
    }

    @EventListener public void tick(RenderEvent event){
        WMap active=currentEngineState_8004dd04 instanceof WMap map?map:null;
        if(active!=current) {
            clearOcean();
            for(Texture t:textures.values())t.delete();
            textures.clear();
            activeCoast=null;
            originals.clear();
            reported.clear();
            previous=null;
            current=active;
        }
        if(current==null)return;
        if(Boolean.FALSE.equals(CONFIG.getConfig(CoreMod.HD_WORLD_WATER_CONFIG.get()))) {
            restore();
            return;
        }
        var data=current.getModelAndAnimData();
        if(data.textureAnimation_1c==null || current.mapState_800c6798.continent_00==null)return;
        var queue=RENDERER.getMainBatch();
        try {
            for(int i=0;i<queue.modelPool.size();i++) {
                var q=queue.modelPool.get(i);
                if(!(q.getObj() instanceof MeshObj o) || o.meshes.length!=1)continue;
                if(!o.name.startsWith("Map model DRGN0/57")||!o.name.endsWith(" obj 0"))continue;
                int index=current.mapState_800c6798.continent_00.continentNum;
                if(index<0||index>=8||!o.name.equals("Map model DRGN0/"+(5705+index)+" obj 0"))continue;
                ocean(q,o.meshes[0],index,data,queue);
            }
            for(int i=0;i<queue.orthoPool.size();i++) {
                var q=queue.orthoPool.get(i);
                if(!(q.getObj() instanceof MeshObj o)||o.meshes.length!=1)continue;
                String name=o.name;
                Mesh mesh=o.meshes[0];
                if(name.equals("Queen Fury wake"))wake(q,mesh,data.wakeSegmentCount);
                else if(name.startsWith("Cloud (index ")&&name.length()==15) {
                    int k=name.charAt(13)-'0';
                    if(k>=0&&k<3)sprite(q,mesh,"cloud"+k,0,k*64,255,64,576,496+k);
                } else if(name.startsWith("Snowflake (index ")&&name.length()==19) {
                    int k=name.charAt(17)-'0';
                    if(k>=0&&k<SNOW.length)sprite(q,mesh,"snow"+SNOW[k],WMapAtmosphericEffectInstance60.snowUs[k],
                            WMapAtmosphericEffectInstance60.snowVs[k],8,8,640,496);
                } else if(name.startsWith("Smoke sprite ")) {
                    int k=name.charAt(13)-'0';
                    if(k<0||k>1)continue;
                    float age=128-255*q.getColour().x;
                    int step=Math.max(0,Math.min(8,Math.round((age-52)/3f)));
                    sprite(q,mesh,"smoke"+step,96,48+32*k,32,32,640,505);
                }
            }
        } catch(IOException | RuntimeException ex) {
            if(reported.add("error"))LOG.warn("WorldFX material unavailable",ex);
        }
    }

    private void log(String family){
        if(Boolean.getBoolean("disc1.smoke")&&reported.add(family))LOG.info("WorldFX bound {}",family);
    }

    private void ocean(QueuedModel<?,?> q,Mesh mesh,int index,WMapModelAndAnimData258 data,RenderBatch queue)throws IOException {
        float[] v=mesh.vertices();
        if(v.length<4*STRIDE||v.length%STRIDE!=0||v[10]!=31103)return;
        var anim=data.textureAnimation_1c;
        if(anim.x_00!=448||anim.y_02!=0||anim.w_04!=16||anim.h_06!=64)return;
        if(previous!=anim) {
            previous=anim;
            waterRows=0;
        } else if(anim.currTick_1c<lastTick)waterRows=(waterRows+1)%256;
        lastTick=anim.currTick_1c;
        // Keep the original palette clock for the single-current fallback.
        int[] rows=WmapStatics.waterClutYs_800ef348;
        float tick=data.clutYIndex_28-vsyncMode_8007a3b8/3f;
        if(tick<0)tick+=rows.length;
        int p=Math.min(rows.length-1,(int)tick);
        Texture tex=texture("sea"+(rows[p]-485));
        if(v[9]==7) {
            for(int j=0;j<v.length;j+=STRIDE)if(v[j+9]!=7||v[j+10]!=31103)return;
            // One coordinate per physical point, even at rotated tile edges.
            // Retain the predominant flow of each map's original water quads.
            originals.put(mesh,v.clone());
            float span=index==7?600:480;
            for(int j=0;j<v.length;j+=STRIDE){
                float x=v[j]/span,z=v[j+2]/span;
                v[j+7]=index==3?z:index==0?-x:x;
                v[j+8]=index==3?x:index==0?z:-z;
                v[j+9]=0x187;
            }
            mesh.update();
        }
        if(v[9]!=0x187)return;
        q.texture(tex);
        q.uvOffset(0,-(waterRows+lastTick*.5f)/128);
        if(oceanShader.available()) {
            Texture coast=coastTexture(index,data);
            q.texture(texture("waveSlopes"),SLOPES_UNIT);
            if(oceanSurface==null||oceanSurface.meshes[0]!=mesh) {
                if(oceanSurface!=null)oceanSurface.delete();
                oceanSurface=new OceanSurface((MeshObj)q.getObj());
            }
            oceanSurface.phase=(waterRows+lastTick*.5f)/256;
            q.texture(coast,COAST_UNIT);
            q.setObj(oceanSurface);
        }
        log("sea "+index);
    }

    private Texture coastTexture(int region,WMapModelAndAnimData258 data)throws IOException {
        var part=data.tmdRendering_08.dobj2s_00[terrainParts[region]];
        boolean refined=part.tmd_08.getObj() instanceof MeshObj land && land.meshes.length>0
            && land.meshes[0].vertices().length==refinedCounts[region]*STRIDE;
        String key="coast"+region+"-"+(refined?1:0);
        Texture coast=texture(key);
        if(!key.equals(activeCoast)) {
            Texture old=textures.remove(activeCoast);
            if(old!=null)old.delete();
            activeCoast=key;
            log(key);
        }
        return coast;
    }

    /** Puts the original water, clouds, snow and smoke back. */
    private void restore() {
        if(originals.isEmpty())return;
        for(var entry:originals.entrySet()) {
            float[] v=entry.getKey().vertices(),o=entry.getValue();
            if(v!=null&&v.length==o.length) {
                System.arraycopy(o,0,v,0,o.length);
                entry.getKey().update();
            }
        }
        originals.clear();
        previous=null;
        clearOcean();
    }

    private void clearOcean() {
        if(oceanSurface!=null) {
            oceanSurface.delete();
            oceanSurface=null;
        }
        oceanShader.delete();
    }

    private final class OceanSurface extends MeshObj {
        private float phase;

        OceanSurface(MeshObj original) {
            super(original.name,original.meshes,original.useBackfaceCulling());
            this.persistent=true;
        }

        @Override public void render(Translucency mode,int layer,int start,int count) {
            Mesh mesh=meshes[layer];
            if(mesh.translucencyMode()==mode) {
                oceanShader.draw(mesh,start,count,phase);
            }
        }

        // The map owns the shared mesh and releases it on unload.
        @Override protected void performDelete() {}
    }

    private void sprite(QueuedModel<?,?> q,Mesh mesh,String name,int x,int y,int w,int h,int page,int row)throws IOException {
        float[] v=mesh.vertices();
        if(v.length!=4*STRIDE||((int)v[9]&31)!=(page/64+16)||((int)v[10]>>6)!=row)return;
        Texture tex=texture(name);
        if(((int)v[9]&0x180)==0){
            if(v[7]!=x||v[8]!=y||v[55]!=x+w||v[56]!=y+h)return;
            originals.put(mesh,v.clone());
            for(int i=0;i<v.length;i+=STRIDE){
                v[i+7]=(v[i+7]-x)/w;
                v[i+8]=(v[i+8]-y)/h;
                v[i+9]=(int)v[i+9]|0x180;
            }
            mesh.update();
        }
        if(((int)v[9]&0x180)!=0x180)return;
        q.texture(tex);
        log(name);
    }

    private void wake(QueuedModel<?,?> q,Mesh mesh,int samples)throws IOException {
        float[] v=mesh.vertices();
        if(v.length<6*STRIDE||v.length%(6*STRIDE)!=0||((int)v[9]&31)!=7)return;
        Texture tex=texture("wake");
        if(samples>1 && v.length==(samples-1)*12*STRIDE)softenTurns(v,samples);
        // The game streams a fresh pair of triangles per side per segment.
        // Adjacent segments share the same blue fade at each common edge.
        int end=v.length-STRIDE;
        for(int block=0;block<v.length;block+=6*STRIDE) {
            for(int j=block;j<block+6*STRIDE;j+=STRIDE) {
                int center=block+(v[j+8]>0?5:1)*STRIDE;
                float dx=v[center]-v[end],dy=v[center+1]-v[end+1];
                float f=Math.min(1,(dx*dx+dy*dy)/80);
                f=f*(2-f);
                v[j+7]/=64f;
                v[j+8]=1-v[j+13]*(255f/96);
                v[j+9]=(int)v[j+9]|0x180;
                v[j+11]*=f;
                v[j+12]*=f;
                v[j+13]*=f;
            }
        }
        mesh.update();
        q.texture(tex);
        log("Queen Fury wake");
    }

    // The perpendicular spread jumps at a path turn. Share a filtered edge
    // across its two adjoining strips without changing the boat or centreline.
    // Only complete port/starboard pairs qualify. Leave clipped meshes alone.
    private void softenTurns(float[] v,int samples) {
        final int step=12*STRIDE;
        if(offsets.length<samples*2)offsets=new float[samples*2];
        for(int side=0;side<2;side++) {
            int start=6*STRIDE*side;
            for(int i=0;i<samples;i++){
                int j=start+Math.min(samples-2,i)*step;
                int outer=j+(i==samples-1?2:0)*STRIDE,center=j+(i==samples-1?5:1)*STRIDE;
                offsets[i*2]=v[outer]-v[center];
                offsets[i*2+1]=v[outer+1]-v[center+1];
            }
            for(int i=0;i<samples;i++) {
                float dx=0,dy=0,weight=0;
                for(int k=Math.max(0,i-5);k<=Math.min(samples-1,i+5);k++){
                    float w=6-Math.abs(k-i);
                    dx+=offsets[2*k]*w;
                    dy+=offsets[2*k+1]*w;
                    weight+=w;
                }
                int j=start+i*step;
                if(i<samples-1){
                    v[j]=v[j+STRIDE]+dx/weight;
                    v[j+1]=v[j+STRIDE+1]+dy/weight;
                }
                if(i>0){
                    j-=step;
                    v[j+2*STRIDE]=v[j+4*STRIDE]=v[j+5*STRIDE]+dx/weight;
                    v[j+2*STRIDE+1]=v[j+4*STRIDE+1]=v[j+5*STRIDE+1]+dy/weight;
                }
            }
        }
    }
}
