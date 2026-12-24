package seraphim.hdmenus;
import legend.game.android.Awt.*;
import legend.game.android.Awt.*;
import legend.game.android.Awt.BufferedImage;
import legend.core.renderer.Texture;
import static legend.core.GameEngine.CONFIG;
import static legend.game.modding.coremod.CoreMod.REDUCE_MOTION_FLASHING_CONFIG;

final class NavArt {
    private static final int PERIOD=88;
    private static final Texture[][] frames=new Texture[5][PERIOD];
    private static int phase;
    static void advance(){phase=CONFIG.getConfig(REDUCE_MOTION_FLASHING_CONFIG.get())?0:(phase+1)%PERIOD;}
    static int kind(int id,int part){
        if(id>=53 && id<=68)return 0;
        if(id>=108 && id<=111)return part==0?3:4;
        if(id>=37 && id<=52 || id>=162 && id<=177)
            return part==0?(id<=52?id<45?1:2:id<170?1:2):4;
        return -1;
    }
    static Texture get(int kind){
        int i=kind>=3?0:phase;
        Texture tex=frames[kind][i];
        if(tex==null)frames[kind][i]=tex=HDMenus.upload("Menu navigation "+kind+" "+i,draw(kind,i));
        return tex;
    }
    private static BufferedImage draw(int kind,int i){
        if(kind==4)return new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB);
        boolean orb=kind!=0;
        int w=orb?160:80;
        var b=new BufferedImage(w,160,BufferedImage.TYPE_INT_ARGB);
        var g=b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.translate(w/2,80);
        if(orb){
            g.setPaint(new RadialGradientPaint(new Point2D.Float(0,0),66,new Point2D.Float(-26,-29),
                new float[]{0,.38f,.75f,.93f,1},new Color[]{new Color(0x83dbff),new Color(0x4989de),new Color(0x293d83),new Color(0x536db0),new Color(0x122551)},MultipleGradientPaint.CycleMethod.NO_CYCLE));
            g.fillOval(-66,-66,132,132);
            g.setStroke(new BasicStroke(3));
            g.setColor(new Color(0x99c8f2ff,true));g.drawArc(-64,-64,128,128,33,121);
            g.setColor(new Color(0x8186ddff,true));g.drawArc(-59,-59,118,118,228,82);
            if(kind==1)g.rotate(-Math.PI/2);else g.rotate(Math.PI/2);
        }
        if(kind!=3){
            double a=i*Math.PI*2/PERIOD;
            double span=Math.hypot(33*Math.cos(a),10*Math.sin(a));
            if(orb)g.scale(.91,.77);
            double top=orb?-41:-53,tip=orb?53:58;
            var edge=new Path2D.Double();
            edge.moveTo(-span,top);edge.lineTo(span,top);edge.lineTo(0,tip);edge.closePath();
            g.setColor(new Color(0x071a42));
            g.setStroke(new BasicStroke(4,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(edge);
            g.setPaint(new GradientPaint(0,(float)top,new Color(0xbdefff),0,(float)tip,new Color(0x409deb)));g.fill(edge);
            double s=span*.77, ridge=s*Math.sin(a)*.92;
            for(int side:new int[]{-1,1}){
                var face=new Path2D.Double();
                face.moveTo(side*s,top+6);face.lineTo(ridge,top+6);face.lineTo(0,tip-17);face.closePath();
                int light=(int)(36*(1-side*Math.sin(a)));
                g.setPaint(new GradientPaint(0,(float)top,new Color(10,65+light,163+light),0,(float)tip,new Color(6,23,86)));
                g.fill(face);
            }
        }
        if(orb){
            g.setTransform(new AffineTransform());
            g.setPaint(new RadialGradientPaint(51,43,23,new float[]{0,.32f,1},new Color[]{Color.WHITE,new Color(0xe5ffffff,true),new Color(0x00d6faff,true)}));
            g.fillOval(28,20,46,46);
        }
        g.dispose();return b;
    }
}

