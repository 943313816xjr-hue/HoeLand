package dev.hoeland.client;

import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.*;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.screen.sync.ItemStackHash;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import java.util.*;

/** Presentation only. Slots, permission checks and changes are all server-owned. */
public final class HomeScreen extends GenericContainerScreen {
    static final int BG=0xffc6c8c4, INK=0xff222b29, WHITE=0xfffafbf3, DARK=0xff525853, GREEN=0xff38782b;
    private final List<Hit> hits=new ArrayList<>();
    private int mx,my,hover;
    private long renameConfirmSince;
    private TextFieldWidget renameField;
    private String renameToken, renamePending;
    private int renameWait;
    private record Hit(int index,int x,int y,int w,int h,ItemStack item) {
        boolean inside(double u,double v){return u>=x && u<x+w && v>=y && v<y+h;}
    }
    HomeScreen(GenericContainerScreenHandler menu, PlayerInventory inv, Text title) {
        super(menu,inv,title);
    }
    private ItemStack item(int i){return handler.getSlot(i).getStack();}
    private String clean(Text t){return Formatting.strip(t.getString()).trim();}
    private String name(int i){
        var t=item(i).get(DataComponentTypes.CUSTOM_NAME);
        return t==null?"":clean(t);
    }
    private List<Text> lore(int i){
        var data=item(i).get(DataComponentTypes.LORE);
        return data==null?List.of():data.lines();
    }
    private String line(int i,int n){var l=lore(i);return l.size()>n?clean(l.get(n)):"";}
    private String fit(String s,int width){
        return textRenderer.getWidth(s)<=width?s:textRenderer.trimToWidth(s,Math.max(1,width-7))+"…";
    }
    private void label(DrawContext d,String s,int x,int y,int w,int color){
        d.drawText(textRenderer,fit(s,w),x,y,color,false);
    }
    static void panel(DrawContext d,int x,int y,int w,int h,int shade,boolean active){
        d.fill(x,y,x+w,y+h,active?0xffd8ff91:INK);
        d.fill(x+1,y+1,x+w-1,y+h-1,shade==GREEN?0xff214d19:0xff747a75);
        d.fill(x+1,y+1,x+w-3,y+h-3,shade==GREEN?0xff91c967:WHITE);
        d.fill(x+3,y+3,x+w-3,y+h-3,shade);
    }
    private boolean hit(int i,int x,int y,int w,int h){
        Hit r=new Hit(i,x,y,w,h,item(i).copy());
        hits.add(r);
        if(r.inside(mx,my)){hover=i;return true;}
        return false;
    }
    private void button(DrawContext d,int i,int x,int y,int w,int h,String text,boolean main){
        if(name(i).isEmpty())return;
        boolean over=hit(i,x,y,w,h);
        boolean danger = text.contains("删除") || text.contains("移除") || text.contains("确认撤销");
        int color=main?GREEN:danger?(over?0xffffe2ce:0xffebc4b9):over?0xffe9f5d7:0xffd7d9d4;
        panel(d,x,y,w,h,color,over);
        boolean icon=w>=textRenderer.getWidth(text)+28 && h>=20 && !name(4).equals("输入上限");
        int size=icon?19:0;
        String visible=fit(text,w-size-7);
        int left=x+(w-textRenderer.getWidth(visible)-size)/2;
        if(icon)d.drawItem(item(i),left,y+h/2-8);
        label(d,visible,left+size,y+h/2-4,w-size-5,main?WHITE:INK);
    }
    // The panel can be smaller than the hidden vanilla six-row chest.
    @Override protected void drawBackground(DrawContext d,float delta,int mx,int my){}
    @Override public void render(DrawContext d,int mouseX,int mouseY,float delta){
        hits.clear();mx=mouseX;my=mouseY;hover=-1;
        int w=Math.min(396,width-8),h=Math.min(236,height-6),x=(width-w)/2,y=(height-h)/2;
        d.fill(0,0,width,height,0x82141e20);
        if(pluginRename()){
            renderPluginRename(d,mouseX,mouseY,delta);
            return;
        }
        dropRenameField();
        if(name(4).equals("确认改名") && lore(4).size()>=3 && !name(21).isEmpty() && !name(23).isEmpty()){
            if(renameConfirmSince==0)renameConfirmSince=System.nanoTime();
            int left=(width-RenameForm.W)/2, top=(height-RenameForm.H)/2;
            RenameForm.frame(d,textRenderer,left,top,"确认改名",line(4,2).replaceFirst("^编号 *",""),
                    line(4,0).replaceFirst("^旧名称 *",""),line(4,3));
            label(d,"新名称",left+13,top+89,220,DARK);
            d.fill(left+12,top+101,left+RenameForm.W-12,top+126,0xff88a47a);
            d.fill(left+13,top+102,left+RenameForm.W-13,top+125,0xffe5f6d7);
            label(d,line(4,1).replaceFirst("^新名称 *",""),left+20,top+110,RenameForm.W-40,GREEN);
            label(d,"仅更改名称，范围、权限和落点保持不变。",left+13,top+133,RenameForm.W-26,DARK);
            button(d,21,left+12,top+151,99,26,"取消",false);
            button(d,23,left+116,top+151,RenameForm.W-128,26,"确认改名",true);
            return;
        }
        renameConfirmSince=0;
        panel(d,x,y,w,h,BG,false);
        x+=6;y+=5;w-=12;h-=10;
        boolean main=name(4).equals("我的领地");
        d.drawItem(item(4),x+2,y+2);
        label(d,name(4),x+22,y+6,w-80,INK);
        hit(4,x,y,w-56,20);
        if(main)label(d,line(4,0),x+84,y+6,w-145,DARK);
        button(d,53,x+w-50,y,50,20,"关闭",false);
        d.fill(x,y+22,x+w,y+23,0xff808880);
        if(main)overview(d,x,y+26,w,h-26);
        else submenu(d,x,y+26,w,h-26);
        if(hover>=0) {
            List<Text> lines=new ArrayList<>();
            lines.add(Text.literal(name(hover)).formatted(Formatting.YELLOW));
            for(Text line:lore(hover)){
                String value=clean(line);
                if(item(hover).isOf(Items.NAME_TAG) && name(hover).equals("领地改名")){
                    if(value.startsWith("点击右侧纸张"))continue;
                    if(value.startsWith("在铁砧中输入"))value="点击输入新名称";
                    if(RenameBridge.supported() && value.contains("在聊天中输入新名称"))value="点击输入新名称";
                    if(RenameBridge.supported() && (value.contains("可放弃") || (value.contains("输入") && value.contains("取消"))))continue;
                }
                lines.add(Text.literal(value).formatted(Formatting.WHITE));
            }
            if(!name(4).equals("玩家领地管理") && (lines.size()>1 || (!main && name(hover).length()>8 && !name(4).startsWith("确认"))))d.drawTooltip(textRenderer,lines,mx,my);
        }
    }
    // Slot 29 is reserved for Show even on the fourth row.
    private static final int[] DELETE_SLOTS={2,11,20,30,38};
    private void rowActions(DrawContext d,int row,int x,int top,int height){
        int tag=9*row+1,split=height/2;
        boolean deleteOver=hit(DELETE_SLOTS[row],x,top,16,split);
        boolean renameOver=hit(tag,x,top+split,16,height-split);
        int cx=x+7,cy=top+split/2;
        if(deleteOver)d.fill(x,top+1,x+15,top+split,0xffffd0c6);
        int red=deleteOver?0xffa6100c:0xffb3352b;
        for(int t=-3;t<=3;t++){
            d.fill(cx+t-1,cy+t,cx+t+1,cy+t+1,red);
            d.fill(cx-t-1,cy+t,cx-t+1,cy+t+1,red);
        }
        if(renameOver)d.fill(x,top+split,x+15,top+height-1,0xffffecad);
        var pose=d.getMatrices();
        pose.pushMatrix();
        pose.translate((float)(x+1),(float)(top+split+(height-split-12)/2-1));
        pose.scale(.75f,.75f);
        d.drawItem(item(tag),0,0);
        pose.popMatrix();
    }
    private void overview(DrawContext d,int x,int y,int w,int h){
        int side=Math.max(95,w*29/100),rx=x+side+5,rw=w-side-5,foot=y+h-22;
        int bottom=foot-5;
        d.fill(x,y,x+side,bottom,0xff878e89);
        d.fill(x+1,y+1,x+side-1,bottom-1,0xffa2aaa3);
        label(d,"选择领地",x+6,y+5,side-10,INK);
        int step=(bottom-y-17)/5;
        for(int n=0;n<5;n++){
            int i=9*n,top=y+16+n*step;
            if(name(i).isEmpty())continue;
            boolean chosen=item(i).isOf(Items.LIME_WOOL);
            boolean actions=item(i+1).isOf(Items.NAME_TAG) && item(DELETE_SLOTS[n]).isOf(Items.BARRIER);
            int reserved=actions?16:0;
            boolean over=hit(i,x+3,top,side-6-reserved,step-2);
            panel(d,x+3,top,side-6,step-2,chosen?0xffc4e6aa:over?0xffedf3e3:0xffd1d5ce,over);
            if(chosen)d.fill(x+4,top+1,x+7,top+step-3,GREEN);
            d.drawItem(item(i),x+8,top+step/2-9);
            label(d,name(i).replaceFirst("^领地 #","#"),x+26,top+5,side-32-reserved,INK);
            label(d,world(line(i,0)),x+26,top+16,side-32-reserved,DARK);
            if(actions)rowActions(d,n,x+side-19,top,step-2);
        }
        int start=bottom-85;
        String dim=world(line(13,0));
        Panorama.draw(d,rx,y,rw,start-y-27,dim);
        if(name(0).isEmpty()){
            label(d,"还没有领地",rx+3,start-20,rw-6,INK);
            label(d,"手持木锄，左键选起点，右键选对角。",rx+3,start+2,rw-6,DARK);
            label(d,"选好两点后自动保存领地。",rx+3,start+17,rw-6,DARK);
        }else{

            hit(13,rx,start-26,rw,25);
            String id=line(13,5).replaceFirst("^编号\\s*","");
            String suffix=id.isEmpty() || name(13).contains(id)?"":"  "+id;
            label(d,name(13)+"  ·  "+dim+suffix,rx+2,start-23,rw-4,INK);
            label(d,line(13,1)+"  "+line(13,2).replace(", ",","),rx+2,start-12,rw-4,DARK);
            int a=rw*56/100;
            button(d,21,rx,start,a,27,"传送回领地",true);
            button(d,24,rx+a+3,start,rw-a-3,27,"设置落点",false);
            String[] names={"显示边界","信任玩家","领地规则","访客权限"};
            for(int k=0;k<4;k++){
                int i=29+2*k,bx=rx+k*(rw+3)/4,bw=rx+(k+1)*(rw+3)/4-bx-3;
                boolean over=hit(i,bx,start+30,bw,33);
                panel(d,bx,start+30,bw,33,over?0xffedf6de:0xffd7d9d4,over);
                d.drawItem(item(i),bx+bw/2-8,start+33);
                label(d,names[k],bx+(bw-textRenderer.getWidth(names[k]))/2,start+51,bw-3,INK);
            }
            int extra=name(40).isEmpty()?0:70;
            label(d,line(13,3)+"  "+line(13,4),rx+2,start+72,rw-extra-4,DARK);
            if(extra>0)button(d,40,rx+rw-68,start+66,68,19,name(40),false);
        }
        boolean pages=!name(45).isEmpty() || !name(46).isEmpty();
        int lead=pages?42:0;
        button(d,45,x,foot,19,22,"<",false);
        button(d,46,x+20,foot,19,22,">",false);
        String[] names={"脚下领地","取消选点","撤销圈地","圈地帮助",name(52)};
        for(int k=0;k<5;k++){
            int a=x+lead+k*(w-lead+3)/5,b=x+lead+(k+1)*(w-lead+3)/5;
            button(d,48+k,a,foot,b-a-3,22,names[k],false);
        }
    }
    static String world(String s){
        return s.replace("minecraft:overworld","主世界").replace("minecraft:the_nether","下界")
                .replace("minecraft:the_end","末地").replaceFirst("^世界[：: ]+","").trim();
    }
    private void adminPlayer(DrawContext d,int x,int y,int w,int h){
        d.drawItem(item(4),x+3,y+1);
        label(d,line(4,0),x+24,y+5,w-28,INK);
        label(d,line(4,1),x+4,y+20,w-8,DARK);
        int gap=4;
        for(int k=0;k<3;k++){
            int i=19+k*2, left=x+k*(w+gap)/3, bw=x+(k+1)*(w+gap)/3-gap-left;
            int top=y+36;
            boolean over=hit(i,left,top,bw,69);
            boolean custom=line(i,2).contains("自定义");
            panel(d,left,top,bw,69,over?0xffeef6e5:custom?0xffd9eacb:0xffd7d9d4,over);
            d.drawItem(item(i),left+6,top+6);
            label(d,name(i),left+26,top+10,bw-31,INK);
            String amount=line(i,0).replace("（禁止新建）","");
            String shown=(i==19 && amount.equals("0"))?"暂停新建":amount+(i==19?" 块":" 格");
            label(d,shown,left+8,top+30,bw-15,custom?GREEN:INK);
            label(d,line(i,1),left+8,top+49,bw-15,DARK);
        }
        label(d,"选择上限即可修改，仅对新圈地生效。",x+4,y+115,w-8,DARK);
        button(d,29,x,y+h-60,(w-4)/2,29,"查看领地",true);
        button(d,33,x+(w+4)/2,y+h-60,(w-4)/2,29,"恢复默认上限",false);
        button(d,45,x,y+h-23,80,23,"返回",false);
    }
    private void adminPad(DrawContext d,int x,int y,int w,int h){
        int side=w*45/100,rx=x+side+9,rw=w-side-9;
        label(d,line(4,0),x+2,y+9,side-4,INK);
        panel(d,x,y+27,side,35,0xffedf3e7,false);
        label(d,line(4,1),x+9,y+40,side-14,GREEN);
        label(d,line(4,2).replace(" .. "," - "),x+2,y+72,side-3,DARK);
        if(line(4,0).contains("领地数量"))label(d,"设为 0 可暂停新建",x+2,y+90,side-4,INK);
        label(d,"提交后需再次确认",x+2,y+114,side-4,DARK);
        int[] slots={12,13,14,21,22,23,30,31,32,39,40,41};
        for(int k=0;k<slots.length;k++){
            int i=slots[k],a=rx+(k%3)*(rw+3)/3,b=rx+(k%3+1)*(rw+3)/3;
            button(d,i,a,y+3+k/3*34,b-a-3,31,name(i),false);
        }
        button(d,45,x,y+h-28,side/3,28,"返回",false);
        button(d,47,x+side/3+3,y+h-28,side-side/3-3,28,"恢复此项默认",false);
        button(d,51,rx,y+h-28,rw,28,"提交",true);
    }
    private void adminClaim(DrawContext d,int x,int y,int w,int h){
        label(d,name(13),x+4,y+6,w-8,INK);
        for(int i=0;i<Math.min(5,lore(13).size());i++)
            label(d,world(line(13,i)),x+4,y+23+14*i,w-8,DARK);
        button(d,29,x,y+96,(w-4)/2,28,"显示边界",false);
        button(d,33,x+(w+4)/2,y+96,(w-4)/2,28,"删除领地",false);
        button(d,45,x,y+h-23,80,23,"返回",false);
    }
    private void submenu(DrawContext d,int x,int y,int w,int h){
        String heading=name(4);
        if(heading.equals("玩家领地管理")){adminPlayer(d,x,y,w,h);return;}
        if(heading.equals("输入上限")){adminPad(d,x,y,w,h);return;}
        if(heading.equals("管理领地")){adminClaim(d,x,y,w,h);return;}
        if(heading.startsWith("确认") && !name(21).isEmpty() && !name(23).isEmpty()){
            int mid=x+w/2,top=y+11;
            d.drawItem(item(4),mid-8,top);
            List<Text> lines=new ArrayList<>(lore(4));
            if(!name(13).isEmpty())lines.addAll(lore(13));
            for(int n=0;n<Math.min(6,lines.size());n++){
                String t=fit(world(clean(lines.get(n))),w-24);
                label(d,t,mid-textRenderer.getWidth(t)/2,top+21+n*12,w-20,INK);
            }
            int by=y+h-68;
            button(d,21,x+12,by,w/2-16,30,"取消",false);
            button(d,23,mid+4,by,w/2-16,30,heading,heading.contains("传送") || heading.contains("改名") || heading.equals("确认修改上限"));
            if(!name(45).isEmpty())button(d,45,x,y+h-22,79,22,"返回",false);
            return;
        }
        label(d,fit(String.join("   ",lore(4).stream().map(this::clean).toList()),w-6),x+3,y+3,w-6,DARK);
        boolean switches=item(28).isOf(Items.LIME_WOOL)||item(28).isOf(Items.RED_WOOL)||item(28).isOf(Items.ORANGE_WOOL);
        List<Integer> cells=new ArrayList<>(),footer=new ArrayList<>();
        for(int i=0;i<53;i++){
            if(i==4 || name(i).isEmpty())continue;
            if(i>=45)footer.add(i);
            else if(!switches || i<19 || i>34 || (i>25 && i<28))cells.add(i);
        }
        if(switches){
            for(int k=0;k<7;k++){
                int bx=x+(k%2)*((w+4)/2),by=y+17+k/2*33,bw=(w-4)/2;
                int i=19+k;
                boolean over=hit(i,bx,by,bw,29);
                boolean yes=item(28+k).isOf(Items.LIME_WOOL),locked=item(28+k).isOf(Items.ORANGE_WOOL);
                panel(d,bx,by,bw,29,over?0xffeef4e1:0xffd7d9d4,over);
                d.drawItem(item(i),bx+6,by+6);
                String status=locked?"锁定":yes?"允许":"禁止";
                label(d,name(i).split("  ")[0],bx+26,by+10,bw-59,INK);
                label(d,status,bx+bw-28,by+10,26,locked?0xff955100:yes?GREEN:0xff9e3021);
            }
            if(!cells.isEmpty())button(d,cells.get(0),x+(w+4)/2,y+116,(w-4)/2,29,name(cells.get(0)),false);
        }else{
            int cols=heading.equals("按编号查询")?4:cells.size()>20?5:cells.size()>12?4:cells.size()>8?3:2;
            int rows=Math.max(1,(cells.size()+cols-1)/cols),step=Math.min(43,(h-45)/rows);
            int sy=y+17+(h-45-step*rows)/2;
            for(int n=0;n<cells.size();n++){
                int i=cells.get(n),a=x+(w+4)*(n%cols)/cols,b=x+(w+4)*(n%cols+1)/cols;
                button(d,i,a,sy+n/cols*step,b-a-4,step-3,name(i),heading.equals("领地详情") && i==33);
            }
        }
        for(int n=0;n<footer.size();n++){
            int i=footer.get(n),a=x+(w+4)*n/footer.size(),b=x+(w+4)*(n+1)/footer.size();
            button(d,i,a,y+h-23,b-a-4,23,name(i),false);
        }
    }
    @Override public boolean mouseClicked(Click click,boolean doubled){
        if(click.button()!=0 || client==null || client.player==null || client.player.currentScreenHandler!=handler)return true;
        if(pluginRename())return clickPluginRename(click,doubled);
        for(Hit hit:hits)if(hit.inside(click.x(),click.y())){
            if(!ItemStack.areEqual(item(hit.index),hit.item) || !handler.getCursorStack().isEmpty())return true;
            // Next and Confirm share a position. A double-click must stop at preview.
            if(hit.index==23 && renameConfirmSince!=0 && System.nanoTime()-renameConfirmSince<300_000_000L)return true;
            if(RenameBridge.supported() && renameButton(hit.index)){
                RenameBridge.open(hit.index);
                break;
            }
            // Server menu buttons never move stacks. Avoid vanilla's predicted cursor pickup.
            client.player.networkHandler.sendPacket(new ClickSlotC2SPacket(handler.syncId,handler.getRevision(),
                    (short)hit.index,(byte)0,SlotActionType.PICKUP,Int2ObjectMaps.emptyMap(),ItemStackHash.EMPTY));
            break;
        }
        return true;
    }
    @Override public boolean mouseDragged(Click click,double x,double y){return true;}
    @Override public boolean mouseReleased(Click click){return true;}
    @Override public boolean keyPressed(net.minecraft.client.input.KeyInput input){
        if(pluginRename()){
            if(input.key()==256)clickMenu(21);
            else if(input.key()==257 || input.key()==335)submitPluginRename();
            else if(renamePending==null && renameField!=null)renameField.keyPressed(input);
            return true;
        }
        if(input.key()==256 && renameConfirmSince!=0){
            for(Hit cancel:hits)if(cancel.index==21)
                return mouseClicked(new Click(cancel.x+2,cancel.y+2,new net.minecraft.client.input.MouseInput(0,0)),false);
        }
        if(input.key()==256 || client.options.inventoryKey.matchesKey(input))close();
        return true;
    }
    @Override public boolean charTyped(net.minecraft.client.input.CharInput input){
        if(pluginRename() && renamePending==null && renameField!=null)renameField.charTyped(input);
        return true;
    }
    @Override protected void init(){
        super.init();
        if(pluginRename())ensureRenameField();
        else dropRenameField();
    }
    @Override protected void handledScreenTick(){
        super.handledScreenTick();
        if(!pluginRename()){
            dropRenameField();
            renamePending=null;
            return;
        }
        ensureRenameField();
        if(renamePending!=null && (backendResponded() || pluginIssue()!=null || ++renameWait>=100))renamePending=null;
    }

    private boolean pluginRename(){
        return item(4).isOf(Items.NAME_TAG) && name(4).equals("输入领地名") && lore(4).size()>=4;
    }
    private boolean renameButton(int slot){
        if(!item(slot).isOf(Items.NAME_TAG) || !name(slot).equals("领地改名"))return false;
        for(Text line:lore(slot))if(clean(line).contains("在聊天中输入新名称"))return true;
        return false;
    }
    private void clickMenu(int slot){
        if(client==null || client.player==null || client.player.currentScreenHandler!=handler)return;
        client.player.networkHandler.sendPacket(new ClickSlotC2SPacket(handler.syncId,handler.getRevision(),
                (short)slot,(byte)0,SlotActionType.PICKUP,Int2ObjectMaps.emptyMap(),ItemStackHash.EMPTY));
    }
    private void ensureRenameField(){
        String token=line(4,0);
        boolean reset=renameField==null || renameToken==null || !renameToken.equals(token);
        String keep=renameField==null?null:renameField.getText();
        int left=(width-RenameForm.W)/2, top=(height-RenameForm.H)/2;
        if(renameField!=null && children().contains(renameField) && !reset){
            RenameForm.place(renameField,left,top);
            return;
        }
        String current=line(4,2), id=line(4,1);
        String value=reset?(current.equals("领地 "+id) || current.equals("领地 #"+id.replace("#",""))?"":current):keep;
        if(renameField!=null && children().contains(renameField)){
            RenameForm.place(renameField,left,top);
            renameField.setText(value==null?"":value);
            if(reset)renameField.setSelectionEnd(0);
        }else{
            renameField=addSelectableChild(RenameForm.create(textRenderer,left,top,value,true));
            setInitialFocus(renameField);
        }
        renameToken=token;
        if(reset)renamePending=null;
    }
    private void dropRenameField(){
        if(renameField!=null){
            remove(renameField);
            renameField=null;
        }
        renameToken=null;
    }
    private boolean backendResponded(){
        return renamePending!=null && lore(4).size()>=6 && renamePending.equals(line(4,5));
    }
    private String pluginIssue(){
        if(renameField==null)return "名称不能为空。";
        String value=renameField.getText().trim();
        String reason=RenameForm.localIssue(value,line(4,2));
        if(reason!=null)return reason;
        if(lore(4).size()>=6 && !line(4,4).isEmpty() && value.equals(line(4,5)))return line(4,4);
        return null;
    }
    private void renderPluginRename(DrawContext d,int mx,int my,float delta){
        ensureRenameField();
        int left=(width-RenameForm.W)/2, top=(height-RenameForm.H)/2;
        d.fill(0,0,width,height,0x98141e20);
        RenameForm.frame(d,textRenderer,left,top,"领地改名",line(4,1),line(4,2),world(line(4,3)));
        RenameForm.render(d,textRenderer,renameField,left,top,line(4,2),pluginIssue(),renamePending!=null,mx,my,delta);
    }
    private boolean clickPluginRename(Click click,boolean doubled){
        ensureRenameField();
        int left=(width-RenameForm.W)/2, top=(height-RenameForm.H)/2;
        if(RenameForm.inside(click.x(),click.y(),left,top,12,99))clickMenu(21);
        else if(RenameForm.inside(click.x(),click.y(),left,top,116,RenameForm.W-128))submitPluginRename();
        else RenameForm.clickField(renameField,click,doubled,left,top);
        return true;
    }
    private void submitPluginRename(){
        if(renamePending!=null || pluginIssue()!=null || renameField==null || client.player==null
                || client.player.currentScreenHandler!=handler || !handler.getCursorStack().isEmpty())return;
        int token;
        try{token=Integer.parseInt(line(4,0));}
        catch(NumberFormatException ex){return;}
        renamePending=renameField.getText().trim();
        renameWait=0;
        RenameBridge.submit(token,renamePending);
    }
}
