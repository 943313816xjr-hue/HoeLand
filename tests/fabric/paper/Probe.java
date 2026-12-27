package trial;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.*;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.network.packet.c2s.play.RenameItemC2SPacket;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import java.io.File;
public class Probe implements ClientModInitializer {
    int elapsed,n,xp;
    static String name(MinecraftClient c,int i){
        Text t=c.player.currentScreenHandler.getSlot(i).getStack().get(DataComponentTypes.CUSTOM_NAME);
        return t==null?"":Formatting.strip(t.getString());
    }
    static void check(boolean ok,String msg){
        if(!ok)throw new AssertionError(msg);
        System.out.println("JOINTEST PASS "+msg);
    }
    static void hit(MinecraftClient c,int slot){
        System.out.println("JOINTEST click "+slot+" "+name(c,slot));
        c.interactionManager.clickSlot(c.player.currentScreenHandler.syncId,slot,0,SlotActionType.PICKUP,c.player);
    }
    public void onInitializeClient(){
        ClientTickEvents.END_CLIENT_TICK.register(c->{
            try{
                if(++elapsed>1100)throw new AssertionError("timeout: "+(c.currentScreen==null?"":c.currentScreen.getTitle().getString()));
                if(c.player==null||c.world==null)return;
                ++n;
                switch(n){
                case 20 -> {check(!FabricLoader.getInstance().isModLoaded("hoeland")&&c.getServer()==null,"joined via TCP without HoeLand");xp=c.player.experienceLevel;}
                case 48 -> c.getNetworkHandler().sendChatCommand("home");
                case 66 -> {
                    check(c.currentScreen instanceof GenericContainerScreen && name(c,4).equals("我的领地"),"vanilla chest home");
                    check(name(c,52).contains("编号"),"non-admin lookup");
                    ScreenshotRecorder.saveScreenshot(new File("."),"guest.png",c.getFramebuffer(),1,t->{});
                }
                case 77 -> hit(c,10);
                case 95 -> {check(c.currentScreen==null,"no mod: vanilla inventory closes for chat");c.getNetworkHandler().sendChatMessage("枫叶庭院");}
                case 118 -> {check(c.currentScreen instanceof GenericContainerScreen && name(c,4).contains("确认改名"),"chat rename confirmation");hit(c,23);}
                case 138 -> {check(name(c,0).contains("云杉小屋") && name(c,9).contains("枫叶庭院") && name(c,13).contains("枫叶庭院"),"chat confirmed and only target renamed");hit(c,1);}
                case 158 -> c.getNetworkHandler().sendChatMessage("取消");
                case 175 -> c.getNetworkHandler().sendChatCommand("home");
                case 195 -> {check(name(c,0).contains("云杉小屋"),"chat cancel preserved first");c.scheduleStop();}
                }
            }catch(Throwable e){e.printStackTrace();c.scheduleStop();}
        });
    }
}
