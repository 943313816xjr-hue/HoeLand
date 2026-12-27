package dev.hoeland.client;

import dev.hoeland.NameRules;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import static dev.hoeland.client.HomeScreen.*;

/** Shared rename popup chrome for the Fabric anvil flow and the plugin menu flow. */
final class RenameForm {
    static final int W=274, H=189;
    static final int ERROR=0xff9c3024;
    private static final ItemStack TAG=new ItemStack(Items.NAME_TAG);

    private RenameForm() {}

    static TextFieldWidget create(TextRenderer font, int x, int y, String value, boolean fresh){
        TextFieldWidget field=new TextFieldWidget(font,x+21,y+110,W-42,12,Text.literal("新名称"));
        field.setDrawsBackground(false);
        field.setEditableColor(INK);
        field.setTextShadow(false);
        field.setMaxLength(50);
        field.setText(value==null?"":value);
        field.setFocusUnlocked(false);
        if(fresh)field.setSelectionEnd(0);
        return field;
    }

    static void place(TextFieldWidget field, int x, int y){
        if(field==null)return;
        field.setX(x+21);
        field.setY(y+110);
    }

    static void frame(DrawContext d,TextRenderer font,int x,int y,String title,String id,String current,String world){
        d.fill(x+3,y+3,x+W+3,y+H+3,0x65000000);
        panel(d,x,y,W,H,BG,false);
        d.drawItem(TAG,x+11,y+7);
        d.drawText(font,title,x+32,y+11,INK,false);
        d.drawText(font,id,x+W-13-font.getWidth(id),y+11,DARK,false);
        Panorama.draw(d,x+11,y+28,W-22,53,world);
        String caption="当前名称  "+current;
        int cap=Math.min(W-48,font.getWidth(caption));
        d.fill(x+18,y+57,x+30+cap,y+75,0xde192923);
        d.drawText(font,font.trimToWidth(caption,cap),x+24,y+62,WHITE,false);
    }

    static void render(DrawContext d,TextRenderer font,TextFieldWidget field,int x,int y,String current,String reason,boolean pending,int mx,int my,float delta){
        String value=field.getText().trim();
        boolean warn=reason!=null && !field.getText().isEmpty() && !value.equals(current);
        String count=value.codePointCount(0,value.length())+" / 12";
        d.drawText(font,"新名称",x+13,y+89,INK,false);
        d.drawText(font,count,x+W-13-font.getWidth(count),y+89,warn?ERROR:DARK,false);
        d.fill(x+12,y+101,x+W-12,y+126,warn?ERROR:GREEN);
        d.fill(x+14,y+103,x+W-14,y+124,0xfff9fbf4);
        if(field.getText().isEmpty())d.drawText(font,"输入领地名称",x+23,y+110,0xff838b83,false);
        field.render(d,mx,my,delta);
        String hint=warn?reason:value.equals(current)?"直接输入可替换当前名称。":
                value.isEmpty()?"可用文字、数字、空格、下划线和短横线。":"按 Enter 核对名称，按 Esc 取消。";
        d.drawText(font,font.trimToWidth(hint,W-26),x+13,y+133,warn?ERROR:DARK,false);
        action(d,font,x,y,12,99,"取消",false,true,mx,my);
        action(d,font,x,y,116,W-128,pending?"正在核对…":"下一步",true,reason==null && !pending,mx,my);
    }

    static void action(DrawContext d,TextRenderer font,int x,int y,int left,int w,String title,boolean main,boolean enabled,int mx,int my){
        boolean over=enabled && inside(mx,my,x,y,left,w);
        int shade=!enabled?0xffb4b9b4:main?GREEN:over?0xffe9f5d7:0xffd7d9d4;
        panel(d,x+left,y+151,w,26,shade,over);
        d.drawText(font,title,x+left+(w-font.getWidth(title))/2,y+160,!enabled?DARK:main?WHITE:INK,false);
    }

    static boolean inside(double mx,double my,int x,int y,int left,int w){
        return mx>=x+left && mx<x+left+w && my>=y+151 && my<y+177;
    }

    static boolean fieldHit(double mx,double my,int x,int y){
        return mx>=x+12 && mx<x+W-12 && my>=y+101 && my<y+126;
    }

    static String localIssue(String raw,String current){
        String value=raw==null?"":raw.trim();
        String reason=NameRules.rejectName(value);
        if(reason!=null)return reason;
        if(value.equals(current))return "请输入不同的新名称。";
        return null;
    }

    static boolean clickField(TextFieldWidget field, Click click, boolean doubled, int x, int y){
        if(field!=null && fieldHit(click.x(),click.y(),x,y)){
            field.onClick(click,doubled);
            return true;
        }
        return false;
    }
}
