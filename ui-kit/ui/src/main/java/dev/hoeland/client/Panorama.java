package dev.hoeland.client;

import net.minecraft.client.gui.DrawContext;

/** Original pixel landscape at the menu's native GUI scale. */
final class Panorama {
    static void draw(DrawContext d,int x,int y,int w,int h,String world){
        boolean hot=world.contains("下界")||world.contains("nether"),end=world.contains("末地")||world.contains("the_end");
        int sky=hot?0xff752f31:end?0xff382853:0xff81c1ed;
        int horizon=y+h*2/3;
        d.fill(x,y,x+w,y+h,sky);
        d.fill(x+20,y+5,x+31,y+16,hot?0xffffb447:end?0xffcbb9ee:0xffffe6a1);
        for(int n=0;n<4;n++){
            int a=x+37+n*(w-70)/4,b=y+5+(n*7%9);
            d.fill(a,b,a+27,b+3,end?0xff766597:hot?0xffa84e42:0xffe6f2fc);
        }
        for(int j=0;j<2;j++)for(int k=0;k<w;k+=6){
            int amp=(int)(h*(0.13*Math.sin(k*.082+j*5)+.05*Math.cos(k*.21)));
            int top=horizon+amp+j*5-5;
            d.fill(x+k,top,x+Math.min(w,k+6),y+h,hot?(j==0?0xffa14030:0xff502737):end?(j==0?0xff71597b:0xffa79a80):(j==0?0xff6497ac:0xff3e7774));
        }
        d.fill(x,y+h-9,x+w,y+h,hot?0xffef752d:end?0xffd4c88f:0xff78a544);
        d.fill(x,y+h-5,x+w,y+h,hot?0xffa34429:end?0xff968863:0xff568342);
        for(int k:new int[]{9,40,52,w/2,w-12,w-24}){
            int base=y+h-5-(k%4),cx=x+k;
            d.fill(cx-1,base-16,cx+2,base,0xff674633);
            for(int i=0;i<4;i++){
                int t=base-8-i*4;
                d.fill(cx-7+i*2,t-4,cx+8-i*2,t+1,hot?0xffae473a:end?0xff704479:i%2==0?0xff215044:0xff2f6651);
            }
        }
        int l=x+w*7/10,b=y+h-5;
        d.fill(l,b-14,l+30,b,0xff754528);
        d.fill(l+2,b-13,l+28,b,0xffc28b4e);
        d.fill(l+21,b-24,l+25,b-14,0xff795e50);
        for(int n=0;n<6;n++)d.fill(l-5+n*2,b-13-n*2,l+35-n*2,b-10-n*2,n%2==0?0xff633427:0xff81402e);
        d.fill(l+12,b-9,l+18,b,0xff553827);
        for(int k:new int[]{4,21}){
            d.fill(l+k,b-8,l+k+5,b-3,0xffffe275);
            d.fill(l+k+2,b-8,l+k+3,b-3,0xffae693a);
        }
        d.drawStrokedRectangle(x,y,w,h,0xff343b35);
    }
}
