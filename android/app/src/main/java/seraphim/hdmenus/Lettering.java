package seraphim.hdmenus;

import it.unimi.dsi.fastutil.chars.Char2ObjectMap;
import legend.core.font.Font;
import legend.core.font.Glyph;
import legend.core.gpu.Bpp;
import legend.core.gte.MV;
import legend.core.renderer.*;

import legend.game.android.Awt.Color;
import legend.game.android.Awt.Graphics2D;
import legend.game.android.Awt.RenderingHints;
import legend.game.android.Awt.AffineTransform;
import legend.game.android.Awt.BufferedImage;
import java.util.HashMap;
import java.util.Map;
import static legend.core.GameEngine.RENDERER;

// Keep the active font's advance, alignment, offsets, trim and coloured symbols.
// The original font still renders outside menus and for custom glyphs.
final class Lettering extends Font {
    private final Font original;
    private final Char2ObjectMap<Glyph> source;
    private final Map<Character,Ink> cache=new HashMap<>();
    private final Map<Integer,Obj> quads=new HashMap<>();
    private final MV shadowTransform=new MV();
    private record Ink(Obj obj,Texture texture) {}

    @SuppressWarnings("unchecked")
    private static Char2ObjectMap<Glyph> glyphs(Font f) {
        try {
            var field=Font.class.getDeclaredField("glyphs");
            field.setAccessible(true);
            return (Char2ObjectMap<Glyph>)field.get(f);
        } catch(ReflectiveOperationException e) {throw new IllegalStateException(e);}
    }
    Lettering(Font f) {
        super(f.path,f.name,glyphs(f));
        original=f;
        source=glyphs(f);
    }
    // Use the face's own proportions, so that no letter is squeezed or stretched to fit a cell.
    @Override public int charWidth(char c) {
        int w=original.charWidth(c);
        if(!HDMenus.inMenu())return w;
        if(c==' ')return Math.min(w,4);
        int natural=TypeFace.advance(c);
        return natural>0 && original.usesColour(c)?natural:w;
    }
    @Override public int lineWidth(String text,int start){
        if(!HDMenus.inMenu())return original.lineWidth(text,start);
        int w=0;
        for(int i=start;i<text.length() && text.charAt(i)!='\n';i++)w+=charWidth(text.charAt(i));
        return w;
    }
    @Override public void init(){original.init();}
    @Override public QueuedModelStandard queueChar(char chr,MV transforms) {
        if(!HDMenus.inMenu() || !original.usesColour(chr) || chr>=0xe000)return original.queueChar(chr,transforms);
        Ink ink=null;
        try {ink=cache.computeIfAbsent(chr,this::typeset);}
        catch(RuntimeException | LinkageError | OutOfMemoryError e) {HDMenus.fail(e);}
        if(ink==null)return original.queueChar(chr,transforms);
        // Text.renderText uses integer z*4 plus .1, .2 and .3 for its three
        // shadow passes. Preserve those colours and layers but shorten the
        // offsets so the shadow leaves the counters and side bearings open.
        int pass=Math.round(transforms.transfer.z*10)%40;
        MV mv=transforms;
        if(pass>=1 && pass<=3) {
            mv=shadowTransform.set(transforms);
            mv.transfer.x-=(pass&1)*.77f*mv.m00();
            mv.transfer.y-=(pass>>1)*.77f*mv.m11();
        }
        return RENDERER.queueOrthoModel(ink.obj,mv,QueuedModelStandard.class).texture(ink.texture)
                .useTextureAlpha().translucency(Translucency.HALF_B_PLUS_HALF_F);
    }
    private Ink typeset(char c) {
        Glyph m=source.get(c);
        if(m.texW<=0||m.texH<=0 || m.w<=0 || m.h<=0)return null;
        var out=TypeFace.glyph(c,charWidth(c),m.h+TypeFace.DROP);
        if(out==null)return null;
        int advance=charWidth(c);
        int key=advance<<24 | m.h<<16 | (m.x&255)<<8 | (m.y&255);
        var obj=quads.computeIfAbsent(key,k->{
            var q=new QuadBuilder("HD menu type").bpp(Bpp.BITS_24).pos(-TypeFace.PAD,m.y,0).posSize(advance+2*TypeFace.PAD,m.h+TypeFace.DROP).uv(0,0).uvSize(1,1).build();
            q.persistent=true;
            return q;
        });
        return new Ink(obj,HDMenus.upload("HD menu glyph "+c,out));
    }

    // These labels are baked into the PSX menu TIM as tiny serif stamps.
    // Only exact known UVs are typeset. Other stamps retain original artwork.
    private static final legend.game.android.Awt.Font SERIF=new legend.game.android.Awt.Font("Times New Roman",legend.game.android.Awt.Font.PLAIN,120);
    /** null if the computer has the font */
    private static final Letters DRAWN=Letters.unless(SERIF,"Times New Roman");
    static BufferedImage print(int u,int v,int w,int h,int ink) {
        if(v<120 || v>184 || h<8)return null;
        String s=switch(v){
            case 120 -> u==80 && w==40?"Next LV":null;
            case 128 -> u==128 && w==40?"M-HIT":u==168 && w==32?"M-AV":null;
            case 136 -> (h==16)?switch(u) {
                case 128->"Body";case 160->"Weapon";case 192->"Dragoon";case 224->"Magic";default->null;}:null;
            case 144 -> u==56 && w==32?"DAM%":null;
            case 152 -> switch(u){
                case 128->"Total";case 184->"Name";case 216->"ADD";default->null;};
            case 160 -> switch(u){
                case 0->w==32?"GOLD":null;case 32->"Ds";case 48->"LV";case 64->"D'LV";case 88->"SP";
                case 104->"Star\nDust";case 192->"Menu";case 224->"ITEM";default->null;};
            case 168 -> switch(u) {
                case 0->"HP";case 16->"MP";case 32->"EXP";case 56->"AT";case 80->"DF";
                case 184->"SPEED";default->null;};
            case 176 -> u>=128 && u<=224 && u%8==0 && w==8 ? "0123456789:/%".substring((u-128)/8,(u-128)/8+1):
                switch(u){case 0->"MAT";case 32->"MDF";case 88->"Dragoon\nSpirit";default->null;};
            case 184 -> u==0 && w==40?"A-HIT":u==40 && w==32?"A-AV":null;
            default->null;
        };
        if(s==null)return null;
        int scale=12;
        BufferedImage image=new BufferedImage(w*scale,h*scale,BufferedImage.TYPE_INT_ARGB);
        var g=image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(ink&0xffffff));
        g.scale(scale,scale);
        int line=0;
        for(String text:s.split("\n")) {
            boolean digit=v==176 && u>=128;
            double width=digit ? (text.equals(":")?1.45:text.equals("1")?3.5:5.05):w-1.7;
            width=switch(text) {
                case "AT","DF"->15;case "Body"->23.6;case "Total"->24.2;
                case "Dragoon"->27.2;case "Weapon"->26.4;
                case "M-AV","A-AV","MAT","MDF"->27;
                case "A-HIT","M-HIT"->31;case "%"->7;case "Ds"->12;
                case "Next LV"->38;case "Menu"->29;case "ADD"->29;
                case "Star","Dust"->22;case "LV","SP"->14;default->width;
            };
            boolean header=v==136 || text.equals("Total");
            double x=digit?((u==224?8:6)-width)*.5:
                    header || v==160 ? (w-width)*.5 : Math.min(1,(w-width)*.5);
            // The 32-unit PSX stamps are offset from their table columns.
            x-=switch(text) {
                case "Body"->2;case "Weapon"->1;
                case "Total","Dragoon"->1.5;default->0;
            };
            double height=text.equals(":")?5.2:s.contains("\n")?7.05:7.55;
            if(DRAWN!=null)stamp(image,text,x,8*line+(8-height)/2,width,height,header,scale,ink);
            else draw(g,text,x,8*line+(8-height)/2,width,height,header);
            line++;
        }
        g.dispose();
        return image;
    }
    /** The same as draw, from the pictures of the letters */
    private static void stamp(BufferedImage image,String text,double x,double y,double w,double h,boolean header,int scale,int ink) {
        var letter=DRAWN.get(text);
        double sx=w/letter.wide(),sy=header?7.35/79:h/letter.high();
        Letters.draw(image,letter,(x-letter.left()*sx)*scale,(header?7.68:y-letter.top()*sy)*scale,sx*scale,sy*scale,ink);
    }
    private static void draw(Graphics2D g,String text,double x,double y,double w,double h,boolean header) {
        var shape=SERIF.createGlyphVector(g.getFontRenderContext(),text).getOutline();
        var b=shape.getBounds2D();
        // Equip table headings share a baseline. Reserve the lower part of
        // their 16-high sprites for p/g/y instead of shrinking the entire word.
        var tx=AffineTransform.getTranslateInstance(x,header?7.68:y);
        tx.scale(w/b.getWidth(),header?7.35/79:h/b.getHeight());
        tx.translate(-b.getX(),header?0:-b.getY());
        g.fill(tx.createTransformedShape(shape));
    }
}






