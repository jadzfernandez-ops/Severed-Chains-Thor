package seraphim.water;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.CRC32;
import legend.core.GameEngine;
import legend.core.renderer.Mesh;
import legend.core.renderer.BufferUsage;
import legend.core.renderer.VertexOrder;
import legend.core.renderer.RenderEngine;
import legend.core.renderer.ShaderManager;
import legend.core.renderer.ShaderUniformVec2;
import legend.core.renderer.Texture;
import legend.core.renderer.Translucency;
import legend.game.modding.events.RenderEvent;
import legend.game.modding.events.submap.SubmapLoadEvent;
import legend.game.submap.RetailSubmap;
import legend.game.tmd.TmdMeshObj;
import legend.game.types.Model124;
import legend.game.unpacker.Loader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.legendofdragoon.modloader.events.EventListener;

import static legend.game.Graphics.vsyncMode_8007a3b8;
import static legend.game.tmd.TmdObjLoader.VERTEX_SIZE;

/** Resample just the water strips on existing DRGN0 overlays.
 *  From Limitless Dragoon (qmqz/Limitless-Dragoon 543a9ad53, bundled-mods/src/WaterFX-v04, AGPL-3.0). Android port: data from
 *  the mod's jar on the device (WaterData), engine fields through RetailSubmap getters, the HD Town Water option in CoreMod,
 *  and no ReflectionPass (it rebuilds the engine's TMD program; the plain path below is the mod's own fallback). */
public final class WaterFX {
    private static final Logger LOG=LogManager.getLogger(WaterFX.class);
    private static final int W=1024,H=896;
    private record Route(int file,int faces,long crc,int top,int bottom) {
        int field(int k){return k==0?top:bottom;}
    }
    private final Map<Integer,Route> routes=new HashMap<>();
    private boolean routed;
    private TownWater town;

    /** Whether the mod's jar is on the device */
    public static boolean available() { return WaterData.available(); }
    public static java.nio.file.Path jar() { return WaterData.JAR; }

    public WaterFX() {
        try(var stream=WaterData.open("routes.txt")){
            if(stream==null) throw new IOException("Missing water routes");
            for(var row:new String(stream.readAllBytes(),StandardCharsets.US_ASCII).split("\r?\n")) {
                if(row.isEmpty()) continue;
                var a=row.split(" ");
                routes.put(Integer.parseInt(a[0]),new Route(Integer.parseInt(a[1]),Integer.parseInt(a[2]),
                    Long.parseLong(a[3]),Integer.parseInt(a[4]),Integer.parseInt(a[5])));
            }
            routed=true;
        } catch(IOException | RuntimeException ex) {
            LOG.warn("WaterFX unavailable on this build",ex);
        }
        try {
            town=new TownWater();
        } catch(IOException | RuntimeException ex) {
            LOG.warn("Town reflections unavailable on this build",ex);
        }
        GameEngine.EVENTS.register(this);
    }

    @EventListener
    public void tick(RenderEvent event) {
        if(town!=null) town.tick();
    }

    @EventListener
    public void loaded(SubmapLoadEvent event) {
        if(!(event.getSubmap() instanceof RetailSubmap map)) return;
        if(town!=null) town.enter(map);
        if(!routed) return;
        var route=routes.get(map.cut);
        if(route==null) return;
        try {
            var model=map.getSubmapModel();
            if(model.modelParts_00.length!=1) throw new IOException("Unknown part count");
            var part=model.modelParts_00[0].tmd_08;
            if(part.n_primitive_14!=route.faces || !part.name.equals("DRGN0/"+route.file+" obj 0") ||
                !(part.getObj() instanceof TmdMeshObj obj)) throw new IOException("Changed overlay "+part.name);
            byte[] tim=Loader.loadFileSync("SECT/DRGN0.BIN/"+(route.file+1)+"/0").getBytes();
            CRC32 signature=new CRC32();
            signature.update(tim);
            if(tim.length!=4116 || signature.getValue()!=route.crc) throw new IOException("Changed water texture");
            int count=0,pass=-1;
            for(int slot=0;slot<obj.meshes.length;slot++) {
                var mesh=obj.meshes[slot];
                if(mesh instanceof WaterMesh) return;
                if(!mesh.textured() || mesh.translucencyMode()!=Translucency.B_PLUS_F) continue;
                var v=mesh.vertices();
                for(int i=0;i<v.length;i+=VERTEX_SIZE) if(strip(route,v,i)>=0) {
                    if(pass>=0 && pass!=slot) throw new IOException("Unexpected water passes");
                    pass=slot;
                    count++;
                }
            }
            if(count==0) throw new IOException("No matching water faces");
            var water=new Water(model,route,map.cut,tim,town);
            obj.meshes[pass]=new WaterMesh(obj.meshes[pass],water);
            LOG.info("WaterFX v04 cut {} replaced {} water vertices on DRGN0/{}",map.cut,count,route.file);
        } catch(IOException | RuntimeException ex) {
            LOG.warn("WaterFX kept the original overlay on cut "+map.cut,ex);
        }
    }

    // Fog, splashes, glows and other effects can share a mesh with water.
    // Preserve all their original VRAM coordinates, palettes and material flags.
    private static int strip(Route route,float[] v,int i) {
        int k=((int)v[i+10]>>6)-368;
        if(k<0 || k>1 || route.field(k)<0 || ((int)v[i+9]&0x1e0)!=0x20 ||
           v[i+7]<192 || v[i+7]>255 || v[i+8]<56*k || v[i+8]>=56*(k+1)) return -1;
        return k;
    }

    private static byte[] field(int tag)throws IOException{
        try(var stream=WaterData.open(tag+".raw")){
            if(stream==null) throw new IOException("Missing water field");
            byte[] layer=stream.readAllBytes();
            if(layer.length!=W*H) throw new IOException("Invalid field dimensions");
            return layer;
        }
    }

    // Each submap supplies its own reflected-light colours. Interpolate the
    // original 16 levels before filtering, preserving transparent black.
    private static int[] ramp(byte[] tim,int palette)throws IOException{
        int[] rgb=new int[16];
        for(int i=0;i<16;i++) {
            int offset=3604+palette*32+i*2;
            int pixel=(tim[offset]&255)|((tim[offset+1]&255)<<8);
            if(pixel!=0 && pixel<32768) throw new IOException("Opaque water palette");
            rgb[i]=pixel;
        }
        // Some palettes terminate with transparent padding above the final
        // highlight. Interpolating into that padding draws dark rings on crests.
        int ceiling=15;
        while(ceiling>8 && intensity(rgb[ceiling])<4) ceiling--;
        int[] result=new int[256];
        for(int i=0;i<256;i++){
            float level=i/17f;
            if(level>8 && ceiling<15) level=8+(level-8)*(ceiling-8)/7;
            int pos=(int)level,value=0;
            for(int channel=0;channel<3;channel++) {
                int offset=channel*5;
                float a=filtered(rgb,pos,offset,ceiling),b=filtered(rgb,Math.min(ceiling,pos+1),offset,ceiling);
                value=value<<8 | Math.round((a+(b-a)*(level-pos))*(255f/31));
            }
            result[i]=value==0?0:value<<8|255;
        }
        return result;
    }

    private static int intensity(int c){return (c&31)+(c>>5&31)+(c>>10&31);}
    private static float filtered(int[] rgb,int index,int shift,int max) {
        if(index<6) return rgb[index]>>shift&31;
        // Smooth the abrupt phase reversals of the brightest animated glints.
        float weighted=0;
        for(int k=-2;k<=2;k++) {
            int j=Math.min(max,index+k);
            int weight=k==0?6:Math.abs(k)==1?4:1;
            weighted+=weight*(rgb[j]>>shift&31);
        }
        return weighted/16;
    }

    private static final class Water {
        final Model124 model;
        final TownWater town;
        final Route route;
        final int cut,columns,animated;
        final int[] column={0,1},speed={0,0};
        final double[] offset={0,0};
        final Texture[] textures=new Texture[8];
        final Mesh[] surfaces=new Mesh[2];
        final ShaderUniformVec2 scroll;
        int last=-1,serial;
        Water(Model124 model,Route route,int cut,byte[] tim,TownWater town)throws IOException {
            this.town=town;
            this.model=model;
            this.route=route;
            this.cut=cut;
            // Fletz canal 202 uses channel 0 to shift the second strip.
            for(int i=0;i<model.animationMetrics_d0.length;i++) {
                var metrics=model.animationMetrics_d0[i];
                if(!model.animateTextures_ec[i] || metrics==null || metrics.length<7 ||
                    metrics[1]!=0 || metrics[3]!=64 || metrics[4]!=56 || metrics[5]!=0) continue;
                if(metrics[2]==0 || metrics[2]==56) speed[metrics[2]/56]=metrics[6];
            }
            for(int k=0;k<2;k++) if(route.field(k)>=0 && speed[k]<=0) throw new IOException("Unknown motion");
            var clut=model.clutAnimations_a4;
            int layer=clut!=null && clut.used_04[0]?clut.clutIndex_18[0]:-1;
            animated=layer>=0 && layer<2 && route.field(layer)>=0?layer:-1;
            columns=animated<0?2:8;
            scroll=ShaderManager.getShader(RenderEngine.TMD_SHADER).uniformVec2("uvOffset");
            try {
                for(int k=0;k<2;k++) {
                    if(route.field(k)<0) continue;
                    var samples=field(route.field(k));
                    surfaces[k]=surface(route.file,k);
                    textures[k]=makeTexture(samples,ramp(tim,k));
                    if(k==animated) for(int p=2;p<columns;p++)
                        textures[p]=makeTexture(samples,ramp(tim,p));
                }
            } catch(IOException | RuntimeException ex) {
                delete();
                throw ex;
            }
        }
        Texture makeTexture(byte[] source,int[] colours) {
            // Independent repeat sampling wraps both axes. A palette change
            // cannot sample a neighbour colour table through the filter.
            var data=ByteBuffer.allocateDirect(W*H*4);
            {
                var image=data.order(java.nio.ByteOrder.BIG_ENDIAN).asIntBuffer();
                // Keep the original continuous field in A. The other three
                // channels carry this map's own animated reflection palette.
                for(byte index:source) {
                    int colour=colours[index&255];
                    image.put((colour&0xffffff00) | Math.max(1,index&255));
                }
                return Texture.create("WaterFX "+cut,b->{
                    b.data(data,W,H);
                    b.minFilter(true);
                    b.magFilter(true);
                    b.wrapS(true);
                    b.wrapT(true);
                });
            }
        }

        Mesh surface(int file,int strip)throws IOException{
            try(var stream=WaterData.open(file+"-"+strip+".bin")){
                if(stream==null) throw new IOException("Missing projected field");
                var data=ByteBuffer.wrap(stream.readAllBytes());
                int vertices=data.getInt(),triangles=data.getInt();
                if(vertices<3 || vertices>65535 || triangles<=0 ||
                    (long)vertices*32+(long)triangles*6!=data.remaining()) throw new IOException("Bad surface");
                float[] v=new float[vertices*VERTEX_SIZE];
                for(int i=0;i<v.length;i+=VERTEX_SIZE){
                    v[i]=data.getFloat();v[i+1]=data.getFloat();v[i+2]=data.getFloat();
                    v[i+3]=i/VERTEX_SIZE;
                    v[i+7]=data.getFloat();v[i+8]=data.getFloat();
                    v[i+9]=0x1a0;
                    v[i+11]=data.getFloat();v[i+12]=data.getFloat();v[i+13]=data.getFloat();
                    v[i+14]=1;
                    v[i+15]=14; // Unlit textured Gouraud, additive
                }
                int[] indices=new int[triangles*6];
                for(int j=0;j<indices.length;j+=2){
                    int n=data.getShort()&65535;
                    if(n>=vertices) throw new IOException("Bad index");
                    indices[j]=indices[j+1]=n;
                }
                var mesh=GameEngine.RENDERER.api().makeMesh("WaterFX "+cut+" layer "+strip,
                    VertexOrder.TRIANGLES_ADJACENCY,v,indices,true,true,Translucency.B_PLUS_F,BufferUsage.STATIC);
                int[] sizes={4,3,2,1,1,4,1};
                for(int j=0,offset=0;j<sizes.length;offset+=sizes[j++])
                    mesh.attribute(j,offset,sizes[j],VERTEX_SIZE);
                return mesh;
            }
        }

        void draw(){
            tick();
            boolean mirrored=town!=null && town.covers(cut);
            if(mirrored) return;
            // The stock renderer remains usable on non-desktop backends or
            // engine versions whose TMD shader interface has changed.
            try {
                for(int k=0;k<2;k++) if(surfaces[k]!=null){
                    textures[column[k]].use(0);
                    scroll.set(0,-(float)offset[k]/56);
                    surfaces[k].draw();
                }
            } finally {
                scroll.set(0,0);
            }
        }

        void delete(){
            for(var mesh:surfaces) if(mesh!=null) mesh.delete();
            for(var texture:textures) if(texture!=null) texture.delete();
        }
        void tick(){
            // Use the model clock so pausing and reduced-motion mode also stop the ripples.
            int frame=model.currentKeyframe_94*65536+model.subFrameIndex;
            if(last==frame) return;
            last=frame;
            if(frame==0 && serial==0) return;
            int frames=Math.max(1,Math.round((4/Math.max(1,vsyncMode_8007a3b8))*model.interpolationScale));
            for(int k=0;k<2;k++) if(speed[k]>0){
                double delta=speed[k]<16?1.0/speed[k]:speed[k]/16.0;
                offset[k]=(offset[k]+delta*Math.min(1.0,2.0/frames))%56;
            }
            if(animated>=0) {
                var clut=model.clutAnimations_a4;
                var stream=clut.clutAnimation_20[0].dataStream_04;
                int p=clut.dataIndex_08[0]*2;
                // The engine advances the stream after selecting the current colour.
                if(clut.frameIndex_10[0]==0) p=p==0?stream.length-3:p-2;
                if(p>=0 && p<stream.length && stream[p]>=2 && stream[p]<columns) column[animated]=stream[p];
            }
            serial++;
            if(Boolean.getBoolean("disc1.smoke") && (serial==2 || serial==33))
                LOG.info("WaterFX cut {} tick {} offset {} / {} palette {} / {}",cut,serial,
                    offset[0],offset[1],column[0],column[1]);
        }
    }

    private static final class WaterMesh implements Mesh {
        final Mesh mesh;
        final Water water;
        final boolean mixed;
        WaterMesh(Mesh mesh,Water water){
            this.mesh=mesh;
            this.water=water;
            float[] v=mesh.vertices();
            boolean containsOther=false;
            for(int i=0;i<v.length;i+=VERTEX_SIZE){
                if(strip(water.route,v,i)<0) containsOther=true;
            }
            mixed=containsOther;
            if(mixed) {
                // Keep every other face in place. Collapse the old water
                // triangles so the original patchwork is never added twice.
                for(int i=0;i<v.length;i+=VERTEX_SIZE) if(strip(water.route,v,i)>=0) {
                    v[i]=v[i+1]=v[i+2]=0;
                }
                mesh.update();
            }
        }
        public void draw(){if(mixed) mesh.draw();water.draw();}
        public void draw(int start,int count){if(mixed) mesh.draw(start,count);water.draw();}
        public void update(){mesh.update();}
        public void delete(){water.delete();mesh.delete();}
        public void attribute(int i,long offset,int size,int stride){mesh.attribute(i,offset,size,stride);}
        public float[] vertices(){return mesh.vertices();}
        public boolean textured(){return mesh.textured();}
        public boolean translucent(){return mesh.translucent();}
        public Translucency translucencyMode(){return mesh.translucencyMode();}
    }
}
