package seraphim.hdmenus;

import legend.game.types.RenderableMetrics14;
import legend.game.android.Awt.*;
import legend.game.android.Awt.Path2D;
import legend.game.android.Awt.BufferedImage;
import legend.game.android.Awt.DataBufferInt;

/** Draw the pen strokes in the original TIM's coordinate system. The engine
 * still assembles the pieces, including mirrored rails and resized controls. */
final class Frames {
    private static final int SCALE = 12;

    // Some retail selectors expand a 16px middle slice around an integer
    // centre. On odd widths the end and middle then blend twice in one column.
    static void align(RenderableMetrics14[] m) {
        if(m.length != 5 || m[2] == null || m[3] == null || m[4] == null) return;
        var mid = m[3];
        if(m[2].u_00 != 176 || mid.u_00 != 192 || m[4].u_00 != 208 ||
           mid.v_01 != 64 || mid.width_08 != 16 || mid.clut_04 != 0xff29) return;
        int left = m[2].x_02 + m[2].width_08, width = m[4].x_02 - left;
        if(width <= 0) return;
        var aligned = new RenderableMetrics14(mid.u_00,mid.v_01,left,mid.y_03,
            mid.clut_04,mid.tpage_06,width,mid.height_0a,mid.textureWidth,mid.textureHeight,
            1,mid.heightScale_12);
        aligned.vertexStart = mid.vertexStart;
        m[3] = aligned;
    }

    static BufferedImage draw(int u,int v,int w,int h,int cx,int cy,int[] palette) {
        if(cx != 144) return null;
        boolean tint = cy == 497 && u >= 128 && v < 16;
        boolean frame = cy == 496 && u < 128 && v >= 96 && v < 160;
        boolean bracket = cy == 496 && u >= 240 && v >= 48 && v < 76;
        boolean button = cy == 508 && u >= 176 && u < 224 && v >= 64 && v < 80;
        boolean panel = (cy == 496 || cy == 508) && u >= 128 && u < 224 &&
                        v >= 48 && v < (u < 176 ? 80 : 64);
        boolean subtle = (cy == 496 || cy == 498) && u >= 240 && v >= 16 && v < 32;
        if(!(tint || frame || bracket || button || panel || subtle)) return null;
        if(tint && u >= 176) {
            var solid = new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB);
            solid.setRGB(0,0,palette[14]);
            return solid;
        }
        var image = new BufferedImage(w*SCALE,h*SCALE,BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
            g.scale(SCALE,SCALE);
            g.translate(-u,-v);
            var f = new Frames(g,palette);
            if(tint) f.tint(u);
            if(frame && !f.frame(u,v,w)) return null;
            if(bracket) f.bracket(u,v);
            if(button) f.button(v,h);
            if(panel || subtle) f.panel(u,v,subtle);
        } finally {
            g.dispose();
        }
        // The PSX shader uses zero RGB as a hole. A set high bit requests
        // the active blend operation, even on otherwise fully opaque ink.
        int pass = tint || cy == 508 ? 0xff000000 : 0;
        int[] pixels = ((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        for(int i = 0; i < pixels.length; i++)
            pixels[i] = (pixels[i] >>> 24) < 128 ? 0 : pass | (pixels[i] & 0xffffff);
        return image;
    }

    private final Graphics2D g;
    private final Color[] c = new Color[16];

    private Frames(Graphics2D graphics,int[] palette) {
        g = graphics;
        for(int i=1;i<16;i++) c[i] = new Color(palette[i]);
    }

    private static Path2D.Double path(double x,double y) {
        var p = new Path2D.Double();
        p.moveTo(x,y);
        return p;
    }
    private void stroke(Shape p,double width,Paint ink) {
        g.setPaint(ink);
        g.setStroke(new BasicStroke((float)width,BasicStroke.CAP_BUTT,BasicStroke.JOIN_ROUND));
        g.draw(p);
    }
    private void fill(Shape p,Paint ink) {
        g.setPaint(ink);
        g.fill(p);
    }
    private void rail(Shape p) {
        stroke(p,2,c[4]);
        stroke(p,1.65,c[9]);
        stroke(p,1.21,c[7]);
        stroke(p,.84,c[5]);
        stroke(p,.35,c[4]);
    }

    // The angled cut and the S-shaped notch are used twice, once in ink and
    // once to clip the translucent backing. Both are local to a 16x16 tile.
    private static Path2D.Double cut() {
        var p = path(17,1);
        p.lineTo(15.8,1);
        p.quadTo(14.5,1,13.5,2);
        p.lineTo(2,13.5);
        p.quadTo(1,14.5,1,15.8);
        p.lineTo(1,17);
        return p;
    }
    private static Path2D.Double notch() {
        var p = path(-1,1);
        p.lineTo(7.2,1);
        p.curveTo(11.1,1,11.7,3.7,9.2,5.3);
        p.curveTo(6.1,7.4,3.3,9.1,3.3,12.0);
        p.curveTo(3.3,14.9,5.2,17,8.2,17);
        p.lineTo(17,17);
        return p;
    }
    private void tint(int u) {
        g.translate(u,0);
        Path2D.Double p;
        if(u == 128) {
            p = cut();
            p.lineTo(17,17);
        } else if(u == 144) {
            p = path(0,0);
            p.lineTo(0,10);
            p.curveTo(0,13.4,2.6,16,6,16);
            p.lineTo(16,16);
            p.lineTo(16,0);
        } else {
            p = notch();
            p.lineTo(-1,17);
        }
        fill(p,c[14]);
        if(u != 144) stroke(p,1.94,c[14]);
    }

    private void ornament() {
        // Two small inward scrolls sit inside the folded triangular cap.
        var plate = path(0,13.8);
        plate.lineTo(0,3.4);
        plate.curveTo(0,1.35,1.35,0,3.4,0);
        plate.lineTo(13.8,0);
        plate.closePath();
        fill(plate,new GradientPaint(1,1,c[6],6,6,c[2]));
        var lip = path(.38,11.9);
        lip.lineTo(.38,3.46);
        lip.curveTo(.38,1.6,1.6,.38,3.46,.38);
        lip.lineTo(11.9,.38);
        stroke(lip,.32,c[2]);
        var curl = path(.85,10.6);
        curl.curveTo(2.8,7.9,1.3,7.2,1.05,5.35);
        curl.curveTo(.74,2.5,3.48,2.65,3.43,4.68);
        curl.curveTo(3.41,6.25,1.84,5.81,2.33,4.64);
        curl.curveTo(1.49,4.86,2.57,6.28,3.21,6.71);
        curl.curveTo(4.18,7.64,2.56,9.52,.85,10.6);
        var leaf = path(3.54,4.42);
        leaf.curveTo(4.37,5.12,5.13,5.33,5.04,6.53);
        leaf.curveTo(4.17,6.41,3.62,5.62,3.54,4.42);
        for(int k=0;k<2;k++) {
            stroke(curl,.35,c[7]);
            fill(curl,c[1]);
            fill(leaf,c[2]);
            g.transform(new legend.game.android.Awt.AffineTransform(0,1,1,0,0,0));
        }
        var fold = path(-2,14.3);
        fold.lineTo(14.3,-2);
        stroke(fold,2.5,c[9]);
        stroke(fold,1.8,c[13]);
        stroke(fold,.68,c[15]);
        rail(cut());
    }

    private boolean frame(int u,int v,int w) {
        if(v == 96) {
            g.translate(0,96);
            if(u == 0) ornament();
            else {
                var p = path(0,1);
                p.lineTo(120,1);
                p.curveTo(123.87,1,127,4.13,127,8);
                p.lineTo(127,10);
                rail(p);
            }
        } else if(v == 152 || (u == 0 || u == 120) && v >= 104) {
            var p = path(1,103);
            p.lineTo(1,153);
            p.curveTo(1,156.32,3.68,159,7,159);
            p.lineTo(127,159);
            p.lineTo(127,103);
            rail(p);
        } else if(u == 32 && v == 128) {
            g.translate(32,128);
            rail(notch());
        } else if((v == 104 || v == 112) && u >= 16 && u+w <= 112) {
            // The other half of the menu separator is drawn by queueLine.
            g.setPaint(new GradientPaint(0,v+3,c[11],0,v+4,c[12]));
            g.fillRect(u,v+3,w,1);
            g.setColor(c[15]);
            g.fillRect(u,v+4,w,1);
        } else if(v == 120 && u == 56) {
            var p = path(55,121);
            p.lineTo(81,121);
            rail(p);
        } else if(u == 48 && (v == 120 || v == 128)) {
            var p = path(49,153);
            p.lineTo(49,121);
            p.lineTo(81,121);
            rail(p);
        } else if(u == 16 && v >= 120 && v <= 144) {
            // The long diagonal is stored as four staggered strips.
            // Each one sits 8px lower and 8px further left on the card,
            // except that the last one starts at the card's edge.
            g.translate(Math.min(v-120,16),120);
            var p = path(34,1);
            p.lineTo(30.8,1);
            p.quadTo(29.4,1,28.4,2);
            p.lineTo(2,28.4);
            p.quadTo(1,29.4,1,30.8);
            p.lineTo(1,34);
            rail(p);
        } else return false;
        return true;
    }

    private void bracket(int u,int v) {
        // The right bracket's source is seven pixels wide. Its nine-slice
        // counterpart starts one unit farther right than the yellow fill.
        g.translate(u >= 248 ? 255 : 240, v >= 64 ? 64 : 48);
        if(u >= 248) g.scale(-1,1);
        double half = v < 64 ? 8 : 6;
        var p = path(0,0);
        p.lineTo(4.9,0);
        p.curveTo(2.6,half*.18,1.2,half*.58,1.2,half);
        p.curveTo(1.2,half*1.42,2.6,half*1.82,4.9,half*2);
        p.lineTo(0,half*2);
        p.closePath();
        fill(p,c[8]);
        stroke(p,.32,c[4]);
        g.clip(p);
        g.translate(-.43,0);
        fill(p,new GradientPaint(0,0,c[2],2,2,c[1]));
    }

    private void button(int v,int h) {
        // Highlight uses 5px corner strips with a variable-height middle.
        // The older retail bars use full 16px-high end caps.
        boolean compact = h < 16;
        double H = compact ? 10 : 16;
        g.translate(176,compact && v >= 74 ? 69 : 64);
        if(compact && v == 70) g.translate(0,1.5);
        var p = new legend.game.android.Awt.RoundRectangle2D.Double(.3,.1,47.4,H-.2,12,H-.2);
        fill(p,new LinearGradientPaint(0,0,0,(float)H,
            new float[]{0,.12f,.4f,.6f,.88f,1},
            new Color[]{c[9],c[5],c[1],c[1],c[4],c[8]}));
        g.clip(p);
        stroke(p,1.1,c[7]);
        stroke(p,.48,c[11]);
    }

    private void panel(int u,int v,boolean subtle) {
        if(subtle) g.translate(240,16);
        else if(u >= 176) g.translate(176,32);
        else g.translate(128,v < 64 ? 48 : 32);
        int size = subtle ? 16 : 48;
        var p = new legend.game.android.Awt.RoundRectangle2D.Double(.18,.18,size-.36,size-.36,14,14);
        if(!subtle) fill(p,c[15]);
        g.clip(p);
        if(subtle) {
            stroke(p,3.55,c[1]);
            stroke(p,1.52,c[7]);
        } else {
            stroke(p,13,c[14]);
            stroke(p,10,c[12]);
            stroke(p,7.55,c[8]);
            stroke(p,5,c[11]);
            stroke(p,2.6,c[13]);
            stroke(p,.75,c[15]);
        }
    }
}
