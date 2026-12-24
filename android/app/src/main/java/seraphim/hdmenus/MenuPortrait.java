package seraphim.hdmenus;

import legend.game.android.Awt.RenderingHints;
import legend.game.android.Awt.BufferedImage;
import java.io.IOException;
import legend.game.android.Awt.ImageIO;
import legend.core.renderer.Texture;
import static legend.core.GameEngine.RENDERER;

final class MenuPortrait {
    // The engine's bilinear texture sampler has no mipmaps. Pre-filter a
    // single level near the actual 48-unit on-screen size to avoid shimmer.
    static Texture load(String name) {
        try(var stream=Res.open("portraits/"+name+".png")) {
            if(stream==null)return null;
            BufferedImage image=ImageIO.read(stream);
            if(image==null || image.getWidth()<1024 || image.getHeight()!=image.getWidth())
                throw new IOException("Expected square HD portrait");
            int target=Math.max(256,RENDERER.getRenderHeight()/5);
            while(image.getWidth()/2>=target){
                int side=image.getWidth()/2;
                BufferedImage mip=new BufferedImage(side,side,BufferedImage.TYPE_INT_ARGB_PRE);
                var g=mip.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image,0,0,side,side,null);
                g.dispose();
                image=mip;
            }
            System.out.println("HD menus: "+name+" HD portrait, sampled at "+image.getWidth());
            return HDMenus.upload("HD portrait "+name,image);
        } catch(IOException | RuntimeException | LinkageError | OutOfMemoryError e) {
            System.err.println("HD menus: portrait unavailable "+name+" "+e);
            return null;
        }
    }
}

