package seraphim.hdmenus;

import legend.game.android.Awt.*;
import legend.game.android.Awt.FontRenderContext;
import legend.game.android.Awt.BufferedImage;
import legend.game.android.Awt.DataBufferInt;

/** Every glyph has the same scale. Only the space around it is rounded to the engine's whole-unit advances. */
final class TypeFace {
    private static final Font FACE=new Font("Franklin Gothic Medium",Font.PLAIN,120);
    private static final FontRenderContext FRC=new FontRenderContext(null,true,true);
    /** null if the computer has the font */
    private static final Letters DRAWN=Letters.unless(FACE,"Franklin Gothic Medium");
    private static final double CAP=DRAWN!=null?DRAWN.get("H").high():FACE.createGlyphVector(FRC,"H").getVisualBounds().getHeight();
    private static final int SCALE=12;
    /** Cap height and baseline in menu units */
    private static final double HEIGHT=8.8,BASE=10.65;
    /** Slightly condensed, so text takes up no more room than in the original font */
    private static final double CONDENSE=.93;
    /** Extra room around the cell for overhangs, and below it for descenders */
    static final int PAD=1,DROP=3;
    private static double natural(char c) {
        double advance=DRAWN!=null?DRAWN.get(String.valueOf(c)).advance():FACE.createGlyphVector(FRC,String.valueOf(c)).getGlyphMetrics(0).getAdvance();
        return advance*HEIGHT/CAP*CONDENSE;
    }
    /** 0 if the face doesn't draw this character */
    static int advance(char c) {
        return c<33 || c>126 || (DRAWN!=null?DRAWN.get(String.valueOf(c))==null:!FACE.canDisplay(c))?0:Math.max(2,(int)Math.round(natural(c)));
    }
    static BufferedImage glyph(char c,int width,int height) {
        if(advance(c)==0)return null;
        double sy=HEIGHT*SCALE/CAP;
        if(DRAWN!=null) {
            var image=new BufferedImage((width+2*PAD)*SCALE,height*SCALE,BufferedImage.TYPE_INT_ARGB);
            Letters.draw(image,DRAWN.get(String.valueOf(c)),(PAD+(width-natural(c))*.5)*SCALE,BASE*SCALE,sy*CONDENSE,sy,0xffffff);
            return whiten(image);
        }
        var shape=FACE.createGlyphVector(FRC,String.valueOf(c)).getOutline();
        if(shape.getBounds2D().isEmpty())return null;
        var image=new BufferedImage((width+2*PAD)*SCALE,height*SCALE,BufferedImage.TYPE_INT_ARGB);
        var g=image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.translate((PAD+(width-natural(c))*.5)*SCALE,BASE*SCALE);
        g.scale(sy*CONDENSE,sy);
        g.setColor(Color.WHITE);
        g.fill(shape);
        g.dispose();
        return whiten(image);
    }
    /** Clear pixels are white too, so that no dark edge shows when the letter is scaled */
    private static BufferedImage whiten(BufferedImage image) {
        int[] pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        for(int i=0;i<pixels.length;i++)pixels[i]|=0xffffff;
        return image;
    }
}
