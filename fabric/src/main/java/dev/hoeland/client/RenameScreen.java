package dev.hoeland.client;

import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket;
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket;
import net.minecraft.screen.AnvilScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.screen.sync.ItemStackHash;
import net.minecraft.text.Text;

/** Keep the server's virtual anvil open. No inventory interaction or chat input. */
final class RenameScreen extends HandledScreen<AnvilScreenHandler> {
    static final int W=RenameForm.W, H=RenameForm.H;
    private final String id, current, dimension;
    private TextFieldWidget field;
    private String pending;
    private int waitTicks;

    static void upgrade(MinecraftClient client, AnvilScreen anvil){
        AnvilScreenHandler handler=anvil.getScreenHandler();
        if(handler!=client.player.currentScreenHandler || !anvil.getTitle().getString().equals("领地改名"))return;
        ItemStack input=handler.getSlot(0).getStack();
        var lore=input.get(DataComponentTypes.LORE);
        if(!input.isOf(Items.PAPER) || lore==null || lore.lines().size()!=3)return;
        String marker=lore.lines().get(0).getString();
        if(!marker.matches("领地编号 #[0-9a-fA-F]{8}"))return;
        client.setScreen(new RenameScreen(client,handler,marker.substring(marker.indexOf('#')),
                lore.lines().get(1).getString(),lore.lines().get(2).getString()));
    }

    private RenameScreen(MinecraftClient client,AnvilScreenHandler handler,String id,String current,String dimension){
        super(handler,client.player.getInventory(),Text.literal("领地改名"));
        this.id=id;
        this.current=current;
        this.dimension=dimension;
        backgroundWidth=W;
        backgroundHeight=H;
    }

    @Override protected void init(){
        super.init();
        boolean fresh=field==null;
        String value=fresh?(current.equals("领地 "+id)?"":current):field.getText();
        field=addSelectableChild(RenameForm.create(textRenderer,x,y,value,fresh));
        setInitialFocus(field);
    }

    static void frame(DrawContext d,TextRenderer font,int x,int y,String title,String id,String current,String world){
        RenameForm.frame(d,font,x,y,title,id,current,world);
    }

    private String issue(){
        String reason=RenameForm.localIssue(field.getText(),current);
        if(reason!=null)return reason;
        String value=field.getText().trim();
        ItemStack output=handler.getSlot(2).getStack();
        var lore=output.get(DataComponentTypes.LORE);
        if(lore!=null && !lore.lines().isEmpty() && output.getName().getString().equals(value))
            return lore.lines().get(0).getString();
        return null;
    }

    @Override public void render(DrawContext d,int mx,int my,float delta){
        d.fill(0,0,width,height,0x98141e20);
        RenameForm.frame(d,textRenderer,x,y,"领地改名",id,current,dimension);
        RenameForm.render(d,textRenderer,field,x,y,current,issue(),pending!=null,mx,my,delta);
    }

    private void submit(){
        if(pending!=null || issue()!=null || client.player==null || client.player.currentScreenHandler!=handler
                || !handler.getCursorStack().isEmpty())return;
        pending=field.getText().trim();
        waitTicks=0;
        var connection=client.player.networkHandler;
        connection.sendPacket(new RenameItemC2SPacket(pending));
        connection.sendPacket(new ClickSlotC2SPacket(handler.syncId,handler.getRevision(),(short)2,(byte)0,
                SlotActionType.PICKUP,Int2ObjectMaps.emptyMap(),ItemStackHash.EMPTY));
    }

    @Override protected void handledScreenTick(){
        if(pending!=null && (issue()!=null || ++waitTicks>=100))pending=null;
    }

    @Override public boolean keyPressed(KeyInput key){
        if(key.key()==256)close();
        else if(key.key()==257 || key.key()==335)submit();
        else if(pending==null)field.keyPressed(key);
        return true;
    }

    @Override public boolean charTyped(net.minecraft.client.input.CharInput input){
        if(pending==null)field.charTyped(input);
        return true;
    }

    @Override public boolean mouseClicked(Click click,boolean doubled){
        if(click.button()!=0)return true;
        if(RenameForm.inside(click.x(),click.y(),x,y,12,99))close();
        else if(RenameForm.inside(click.x(),click.y(),x,y,116,W-128))submit();
        else RenameForm.clickField(field,click,doubled,x,y);
        return true;
    }
    @Override public boolean mouseDragged(Click click,double dx,double dy){return true;}
    @Override public boolean mouseReleased(Click click){return true;}
    @Override protected void drawBackground(DrawContext d,float delta,int mx,int my){}
}
