package seraphim.hdmenus;

import legend.game.android.Awt.BufferedImage;
import legend.game.android.Awt.DataBufferInt;

/** Samples each tile in isolation. Transparent pixels have no colour weight. */
final class Resample {
    private static int clip(int x,int n){return x<0 ? 0 : Math.min(n-1,x);}
    private static int byteVal(double v){return clip((int)(v+.5),256);}
    private static double ramp(double x){return x<0?0:x>1?1:x*x*(3-2*x);}
    private static double luma(int p){return (p>>16&255)*.28+(p>>8&255)*.56+(p&255)*.16;}
    private static double noise(int x,int y) {
        int z=x*0x3d20adea+y*0x9e3779b9;
        z=(z^(z>>>16))*0x7feb352d;
        z=(z^(z>>>15))*0x846ca68b;
        return (z^(z>>>16))/2147483648.0;
    }

    // Smooth the colour quantization, retain the varying perimeter and add only
    // fine-grain contrast, without enlarging the retail checkerboard dither.
    private static int[] lowpass(int[] data,int w,int h) {
        int[] smooth=new int[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
            int r=0,g=0,b=0;
            for(int j=-2;j<=2;j++)for(int i=-2;i<=2;i++) {
                int p=data[clip(x+i,w)+clip(y+j,h)*w];
                int wt=(3-Math.abs(i))*(3-Math.abs(j));
                r+=(p>>16&255)*wt;
                g+=(p>>8&255)*wt;
                b+=(p&255)*wt;
            }
            smooth[x+y*w]=0xff000000 | r/81<<16 | g/81<<8 | b/81;
        }
        return smooth;
    }

    // On portraits and item icons use the local gradient tensor to sample
    // along fine details rather than averaging across the edges of the eyes.
    private static double[][] orientation(int[] data,int w,int h) {
        double[][] values=new double[w*h][3];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
            double xx=0,xy=0,yy=0;
            for(int j=-1;j<=1;j++)for(int i=-1;i<=1;i++) {
                int p=clip(x+i,w),q=clip(y+j,h);
                double dx=luma(data[clip(p+1,w)+q*w])-luma(data[clip(p-1,w)+q*w]);
                double dy=luma(data[p+clip(q+1,h)*w])-luma(data[p+clip(q-1,h)*w]);
                double weight=(2-Math.abs(i))*(2-Math.abs(j));
                xx+=dx*dx*weight;xy+=dx*dy*weight;yy+=dy*dy*weight;
            }
            double scale=1/(xx+yy+3000);
            double[] a=values[x+y*w];
            a[0]=(xx-yy)*scale;a[1]=2*xy*scale;
            a[2]=Math.hypot(a[0],a[1]);
        }
        return values;
    }

    static BufferedImage enlarge(int[] data,int w,int h,int factor,boolean paper,boolean semi,boolean art) {
        int W=w*factor,H=h*factor;
        var result=new BufferedImage(W,H,BufferedImage.TYPE_INT_ARGB);
        int[] pixels=((DataBufferInt)result.getRaster().getDataBuffer()).getData();
        if(paper)data=lowpass(data,w,h);
        double[][] direction=art ? orientation(data,w,h):null;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++) {
            double sx=(x+.5)/factor-.5,sy=(y+.5)/factor-.5;
            int ix=(int)Math.floor(sx),iy=(int)Math.floor(sy);
            double fx=sx-ix,fy=sy-iy;
            double sum=0,coverage=0,r=0,g=0,b=0,stp=0;
            double gx=0,gy=0,coherence=0;
            if(art)for(int j=0;j<2;j++)for(int i=0;i<2;i++) {
                double[] dir=direction[clip(ix+i,w)+clip(iy+j,h)*w];
                double q=(i==0?1-fx:fx)*(j==0?1-fy:fy);
                gx+=q*dir[0];gy+=q*dir[1];coherence+=q*dir[2];
            }
            for(int j=art?-1:0;j<=(art?2:1);j++)for(int i=art?-1:0;i<=(art?2:1);i++) {
                int p=data[clip(ix+i,w)+clip(iy+j,h)*w];
                double wt;
                if(art) {
                    double dx=i-fx,dy=j-fy;
                    double d=(dx*dx+dy*dy)*(2.68-.12*coherence)+1.98*((dx*dx-dy*dy)*gx+2*dx*dy*gy);
                    wt=Math.exp(-d);
                } else wt=(i==0?1-fx:fx)*(j==0?1-fy:fy);
                sum+=wt;
                if(p==0)continue;
                coverage+=wt;
                if(p<0)stp+=wt;
                r+=wt*(p>>16&255);g+=wt*(p>>8&255);b+=wt*(p&255);
            }
            if(coverage<.001)continue;
            double a=coverage/sum;
            // Brush the raised edge onto subpixel boundaries while keeping
            // each original horizontal/vertical rule at its exact thickness.
            if(!art && !paper && !semi) {
                double cov=0;
                for(int j=-1;j<=2;j++)for(int i=-1;i<=2;i++){
                    double dx=i-fx,dy=j-fy;
                    double wt=Math.max(0,1.22-dx*dx-dy*dy);
                    if(data[clip(ix+i,w)+clip(iy+j,h)*w]!=0)cov+=wt;
                }
                a=.45*a+.55*cov/2.44;
            }
            if(semi && a<.5)continue;
            int alpha=semi ? (stp>coverage*.5 ? 255:0):byteVal(255*ramp((a-.29)/.42));
            
            double grain=paper ? noise(x,y)*5.9+noise(x/4,y/2)*2.4+noise(x/15,y/3)*1.6:0;
            pixels[x+y*W]=(alpha<<24) | byteVal(r/coverage+grain)<<16 | byteVal(g/coverage+grain)<<8 | byteVal(b/coverage+grain);
        }
        return result;
    }
}

