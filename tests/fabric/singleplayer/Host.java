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
    public void onInitializeClient(){
        ClientTickEvents.END_CLIENT_TICK.register(c->{
            try{
                if(++elapsed>1100){c.scheduleStop();return;}
                if(c.player==null||c.getServer()==null)return;
                int n=++ticks;
                if(n==40)c.getNetworkHandler().sendChatCommand("home");
                if(n==56)press(c,10);
                if(n==74){
                    check(c.currentScreen.getClass().getSimpleName().equals("RenameScreen") && field(c).isFocused() && field(c).getText().isEmpty(),"popup focused and empty for unnamed second claim");
                    shot(c,"blank");
                    key(c,257);
                }
                if(n==83){
                    check(field(c).getText().isEmpty(),"blank blocked");
                    type(c,"1234567890123");key(c,257);
                }
                if(n==92){
                    check(field(c).getText().length()==13,"overlong input not submitted or truncated");
                    field(c).setText("小屋!");click(c,50);
                }
                if(n==103){
                    check(field(c).getText().equals("小屋!"),"special punctuation blocked");
                    field(c).setText("");type(c,"云杉小屋");key(c,257);
                }
                if(n==120){
                    var lore=c.player.currentScreenHandler.getSlot(2).getStack().get(net.minecraft.component.DataComponentTypes.LORE);
                    check(lore!=null && lore.lines().get(0).getString().contains("同名"),"duplicate rejected inline by server");
                    shot(c,"duplicate");
                }
                if(n==126){field(c).setText("");type(c,"河畔农场");}
                if(n==133){check(field(c).getText().equals("河畔农场"),"Chinese input after retry");shot(c,"popup");}
                if(n==138){key(c,257);key(c,257);}
                if(n==154){
                    check(c.currentScreen instanceof HomeScreen && title(c,4).contains("确认改名"),"Enter opens confirmation, repeated press safe");
                    shot(c,"confirm");
                }
                if(n==162)press(c,23);
                if(n==177){
                    check(title(c,9).contains("河畔农场") && title(c,0).contains("云杉小屋") && title(c,13).contains("河畔农场"),"second renamed, first intact");
                    press(c,1);
                }
                if(n==193){
                    check(field(c).getSelectedText().equals("云杉小屋"),"existing name preselected");
                    type(c,"松林小筑");
                }
                if(n==202){
                    check(field(c).getText().equals("松林小筑"),"overwrite selection");
                    shot(c,"edit");
                }
                if(n==208)click(c,50);
                if(n==223){check(title(c,4).contains("确认改名"),"next button opens confirmation");shot(c,"confirm2");}
                if(n==228)press(c,21);
                if(n==244){check(title(c,13).contains("云杉小屋"),"confirmation cancellation preserves old name");press(c,1);}
                if(n==260){type(c,"测试e");check(field(c).getText().equals("测试e"),"inventory key types normally");key(c,256);}
                if(n==275){check(title(c,13).contains("云杉小屋"),"Esc returns to selected claim");press(c,10);}
                if(n==290)click(c,-71);
                if(n==305){
                    check(c.currentScreen instanceof HomeScreen && title(c,13).contains("河畔农场"),"cancel button returns to second claim");
                    c.scheduleStop();
                }
            }catch(Throwable t){t.printStackTrace();c.scheduleStop();}
        });
    }
}
