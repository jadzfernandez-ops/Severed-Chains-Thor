package seraphim.hdmenus;

import legend.game.android.Awt.BufferedImage;
import legend.game.Menus;

/** Resolve the retail tile after the engine applies icon remaps and palette overrides. */
final class ItemArt {
    private ItemArt() {}

    static BufferedImage draw(int u,int v,int w,int h,int cx,int cy) {
        if(h!=16 || (u&15)!=0 || (v&15)!=0 || u<0 || u>240)return null;
        // The spirits share UI space with labels, and Divine is only 15 units wide.
        boolean spirit=cx==144 && v==112 && u>=128;
        if(!spirit && (cx!=160 || v<192 || v>240))return null;
        int id=spirit ? 13+(u-128)/16 : v-192+u/16;
        var ui=Menus.uiFile_800bdc3c;
        var entries=(spirit ? ui.uiElements_0000() : ui.itemIcons_c6a4()).entries_08;
        if(id>=entries.length)return null;
        var parts=entries[id].metrics_00();
        if(parts.length!=1)return null;
        var m=parts[0];
        // Keep the original paletted renderer for nonstandard colour variants.
        if(m.u_00!=u || m.v_01!=v || m.textureWidth!=w || m.textureHeight!=h ||
           (m.clut_04&0x7fff)!=((cy<<6)|((cx+512)>>4)))return null;
        try {
            String file="items/"+(spirit?"spirit":"")+id+".png";
            BufferedImage icon;
            try(var stream=Res.open(file)){
                if(stream==null)return null;
                icon=legend.game.android.Awt.ImageIO.read(stream);
            }
            if(icon!=null)System.out.println("HD menus: "+(spirit?"spirit ":"item ")+id);
            if(icon==null)return null;
            // Equipment rows are 14 units apart but draw a 16-unit tile.
            var padded=new BufferedImage(256,256,BufferedImage.TYPE_INT_ARGB);
            var g=padded.createGraphics();
            g.setRenderingHint(legend.game.android.Awt.RenderingHints.KEY_INTERPOLATION,legend.game.android.Awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            int side=spirit ? 176 : id==27 ? 160 : id==57 ? 192 : 212;
            int inset=(256-side)/2;
            g.drawImage(icon,spirit?32:inset,spirit?80:inset,side,side,null);
            g.dispose();
            return padded;
        } catch(java.io.IOException | RuntimeException | LinkageError e) {
            System.err.println("HD menus: using original icon "+id+" ("+e+")");
            return null;
        }
    }

}

