package dev.hoeland;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.util.math.*;
import net.minecraft.block.Blocks;
import net.minecraft.client.gui.Click;
import net.minecraft.client.input.MouseInput;
import net.minecraft.client.MinecraftClient;
import net.minecraft.server.network.ServerPlayerEntity;
import java.io.File;
import java.util.*;
import dev.hoeland.client.HomeScreen;
public class Host implements ClientModInitializer {
    int ticks,elapsed;
    volatile BlockPos target;
    Object screen;
    int sync;
    static void check(boolean b,String message){
        if(!b)throw new AssertionError(message);
        System.out.println("HLTEST PASS "+message);
    }
    void press(MinecraftClient c,int slot)throws Exception{screen=c.currentScreen;sync=c.player.currentScreenHandler.syncId;
        check(screen==c.currentScreen&&sync==c.player.currentScreenHandler.syncId,"same screen before "+slot);
        var f=HomeScreen.class.getDeclaredField("hits"); f.setAccessible(true);
        for(Object hit:(List<?>)f.get(screen)){
            int[] a=new int[3];int k=0;
            for(String key:List.of("index","x","y")){var field=hit.getClass().getDeclaredField(key);field.setAccessible(true);a[k++]=field.getInt(hit);}
            if(a[0]==slot){c.currentScreen.mouseClicked(new Click(a[1]+4,a[2]+4,new MouseInput(0,0)),false);return;}
        }
        throw new AssertionError("missing button "+slot);
    }
    String title(MinecraftClient c,int slot){
        return c.player.currentScreenHandler.getSlot(slot).getStack().getName().getString();
    }
    void shot(MinecraftClient c,String file){
        ScreenshotRecorder.saveScreenshot(new File("."),file+".png",c.getFramebuffer(),1,t->{});
    }
    net.minecraft.client.gui.widget.TextFieldWidget field(MinecraftClient c){
        for(var widget:c.currentScreen.children())
            if(widget instanceof net.minecraft.client.gui.widget.TextFieldWidget f)return f;
        throw new AssertionError(c.currentScreen);
    }
    void key(MinecraftClient c,int key){c.currentScreen.keyPressed(new net.minecraft.client.input.KeyInput(key,0,0));}
    void type(MinecraftClient c,String text){text.codePoints().forEach(cp->c.currentScreen.charTyped(new net.minecraft.client.input.CharInput(cp,0)));}
    void click(MinecraftClient c,int dx){
        var s=c.currentScreen;
        s.mouseClicked(new Click(s.width/2+dx,s.height/2+69,new MouseInput(0,0)),false);
    }
    Object original;
    String newName;
    public void onInitializeClient(){
        ClientTickEvents.END_CLIENT_TICK.register(c->{
            try{
                if(++elapsed>850)throw new AssertionError("timeout "+c.currentScreen);
                if(c.player==null||c.world==null)return;
                int n=++ticks-220;
                if(n==35)c.getNetworkHandler().sendChatCommand("home");
                if(n==58){
                    original=c.currentScreen;
                    System.out.println("CHANNELS "+net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.getSendable());
                    check(c.getServer()==null && original instanceof HomeScreen && title(c,0).contains("云杉小屋"),"real plugin server with enhanced UI");
                    newName=title(c,9).contains("松林小筑")?"河畔农场":"松林小筑";
                    press(c,10);
                }
                if(n==76){
                    check(c.currentScreen==original && title(c,4).contains("输入领地名") && field(c).isFocused(),"second row opens popup inside same inventory");
                    field(c).setText("");type(c,"云杉小屋");key(c,257);
                }
                if(n==91){
                    var lore=c.player.currentScreenHandler.getSlot(4).getStack().get(net.minecraft.component.DataComponentTypes.LORE);
                    check(lore!=null && lore.lines().size()>=6 && lore.lines().get(4).getString().contains("同名"),"inline duplicate response");
                    shot(c,"error");
                }
                if(n==98){field(c).setText("");type(c,newName);}
                if(n==107){check(field(c).getText().equals(newName),"Chinese retry preserved");shot(c,"plugin");}
                if(n==115){key(c,257);key(c,257);}
                if(n==131){check(c.currentScreen==original && title(c,4).contains("确认改名"),"confirm requires separate click");shot(c,"confirm");}
                if(n==141)press(c,23);
                if(n==161){
                    check(title(c,0).contains("云杉小屋") && title(c,9).contains(newName) && title(c,13).contains(newName),"only second claim changed and selected");
                    shot(c,"home");
                }
                if(n==170)press(c,1);
                if(n==187){
                    check(field(c).getSelectedText().equals("云杉小屋"),"existing name selected");
                    key(c,69); type(c,"e家");
                    check(field(c).getText().equals("e家"),"inventory key types instead of closing");
                    key(c,256);
                }
                if(n==201){
                    check(c.currentScreen==original && title(c,13).contains("云杉小屋"),"Esc returns to matching row");
                    press(c,10);
                }
                if(n==218){type(c,"取消测试");click(c,50);}
                if(n==234){check(title(c,4).contains("确认改名"),"next button works");press(c,21);}
                if(n==253){
                    check(c.currentScreen==original && title(c,13).contains(newName) && c.player.currentScreenHandler.getCursorStack().isEmpty(),"cancel preserves name and cursor, no window switch");
                    c.scheduleStop();
                }
            }catch(Throwable t){t.printStackTrace();c.scheduleStop();}
        });
    }
}
