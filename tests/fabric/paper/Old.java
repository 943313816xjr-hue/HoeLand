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
public class Old implements ClientModInitializer {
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
    public void onInitializeClient(){
        ClientTickEvents.END_CLIENT_TICK.register(c->{
            try{
                if(++elapsed>800)throw new AssertionError("timeout");
                if(c.player==null||c.world==null)return;
                int n=++ticks;
                if(n==38)c.getNetworkHandler().sendChatCommand("home");
                if(n==61){check(c.currentScreen instanceof HomeScreen,"beta 5 home");press(c,10);}
                if(n==85){check(c.currentScreen==null,"beta 5 chat input fallback");c.getNetworkHandler().sendChatMessage("旧版访客");}
                if(n==108){check(c.currentScreen instanceof HomeScreen && title(c,4).contains("确认改名"),"beta 5 confirmation");press(c,21);}
                if(n==134){check(title(c,13).contains("枫叶庭院"),"beta 5 cancel preserved");c.scheduleStop();}
            }catch(Throwable t){t.printStackTrace();c.scheduleStop();}
        });
    }
}
