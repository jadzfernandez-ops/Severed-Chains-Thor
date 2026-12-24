package seraphim.hdmenus;

import legend.game.android.Awt.Font;
import legend.game.android.Awt.BufferedImage;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** The letters as pictures, for computers without the two Windows fonts. android/tools/MenuLettering.java draws them. */
final class Letters {
    /** Bounds are in font units, and the mask starts at x, y with scale pixels to a font unit */
    record Letter(float advance,float left,float top,float wide,float high,float scale,int x,int y,int w,int h,byte[] mask) {
        /** How dark the picture is at a place in font units, 0 to 255 */
        private double at(double u,double v) {
            double px=u*scale-x-.5,py=v*scale-y-.5;
            int ix=(int)Math.floor(px),iy=(int)Math.floor(py);
            double fx=px-ix,fy=py-iy;
            return (pixel(ix,iy)*(1-fx)+pixel(ix+1,iy)*fx)*(1-fy)+(pixel(ix,iy+1)*(1-fx)+pixel(ix+1,iy+1)*fx)*fy;
        }
        private int pixel(int px,int py) {return px<0 || py<0 || px>=w || py>=h?0:mask[py*w+px]&255;}
    }
    private final Map<String,Letter> letters;
    private Letters(Map<String,Letter> letters) {this.letters=letters;}

    /** null if the computer has the font */
    static Letters unless(Font font,String name) {
        if(font.getFamily().equals(name))return null;
        var letters=new HashMap<String,Letter>();
        try(var in=new DataInputStream(new GZIPInputStream(Res.open("/seraphim/hdmenus/lettering.mask")))) {
            for(int left=in.readInt();left>0;left--) {
                boolean wanted=in.readUTF().equals(name);
                String text=in.readUTF();
                float advance=in.readFloat(),l=in.readFloat(),t=in.readFloat(),wide=in.readFloat(),high=in.readFloat(),scale=in.readFloat();
                int x=in.readInt(),y=in.readInt(),w=in.readInt(),h=in.readInt();
                byte[] mask=new byte[w*h];
                in.readFully(mask);
                if(wanted)letters.put(text,new Letter(advance,l,t,wide,high,scale,x,y,w,h,mask));
            }
        } catch(IOException e) {throw new UncheckedIOException(e);}
        return new Letters(letters);
    }
    /** null if there is no picture of it */
    Letter get(String text) {return letters.get(text);}

    /** Draws a letter with its origin at x0, y0 and sx by sy pixels to a font unit */
    static void draw(BufferedImage image,Letter letter,double x0,double y0,double sx,double sy,int rgb) {
        int left=Math.max(0,(int)Math.floor(x0+letter.left*sx)-1),right=Math.min(image.getWidth(),(int)Math.ceil(x0+(letter.left+letter.wide)*sx)+1);
        int top=Math.max(0,(int)Math.floor(y0+letter.top*sy)-1),bottom=Math.min(image.getHeight(),(int)Math.ceil(y0+(letter.top+letter.high)*sy)+1);
        for(int y=top;y<bottom;y++)for(int x=left;x<right;x++) {
            double ink=0;
            for(int i=0;i<16;i++)ink+=letter.at((x+(i%4+.5)/4-x0)/sx,(y+(i/4+.5)/4-y0)/sy);
            int alpha=(int)Math.round(ink/16);
            if(alpha>image.getRGB(x,y)>>>24)image.setRGB(x,y,alpha<<24|rgb&0xffffff);
        }
    }
}
