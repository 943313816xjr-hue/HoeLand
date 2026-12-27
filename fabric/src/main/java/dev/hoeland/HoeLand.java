package dev.hoeland;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.world.World;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import java.io.*;

public final class HoeLand implements ModInitializer {
    static final org.slf4j.Logger STATUS = org.slf4j.LoggerFactory.getLogger("HoeLand");
    static final Logger LOG = Logger.getLogger("HoeLand");
    private static final Map<String, UUID> dimensionIds = new ConcurrentHashMap<>();
    static volatile HoeLand active;
    final Queue<Runnable> tasks=new ArrayDeque<>();
    Settings cfg;
    Claims claims;
    Selector selector;
    Menu menu;
    Protection guard;
    Set<String> allowed,admins;
    MinecraftServer server;
    int tick;

    public static String name(World world) {return world.getRegistryKey().getValue().toString();}
    public static UUID dimension(World world) {
        return dimensionIds.computeIfAbsent(name(world),key->UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)));
    }
    static boolean admin(ServerPlayerEntity p) {
        return p.hasPermissionLevel(2) || (active!=null && active.admins.contains(p.getUuidAsString()));
    }
    private void load(MinecraftServer instance) {
        server=instance;
        try {
            Path config=FabricLoader.getInstance().getConfigDir().resolve("hoeland.json");
            if(Files.notExists(config)) try(InputStream in=HoeLand.class.getResourceAsStream("/hoeland-defaults.json")){
                Files.copy(Objects.requireNonNull(in),config);
            }
            Data data=new Data();
            data.load(config.toFile());
            cfg=new Settings(data);
            allowed=Set.copyOf(data.getStringList("claim-players"));
            admins=Set.copyOf(data.getStringList("extra-admins"));
            claims=new Claims(server.getSavePath(WorldSavePath.ROOT).resolve("hoeland/claims"));
            menu=new Menu(server,claims,cfg,LOG,tasks::add);
            selector=new Selector(server,claims,cfg,LOG,menu);
            menu.bind(selector);
            guard=new Protection(this);
            active=this;
            STATUS.info("[HoeLand] READY 2.0.0-beta.6 | /home | claims="+claims.count()+" | protection="+cfg.protection);
        }catch(Exception e){
            STATUS.error("[HoeLand] 数据读取失败，保护未启用。请检查配置和存档。",e);
        }
    }
    private boolean hoe(PlayerEntity p,World world) {
        return !p.isSneaking() && !p.isSpectator() && p.getMainHandStack().isOf(Items.WOODEN_HOE)
            && (cfg.worlds.isEmpty() || cfg.worlds.contains(name(world)))
            && (allowed.isEmpty() || allowed.contains(p.getUuidAsString()) || (p instanceof ServerPlayerEntity sp && admin(sp)));
    }
    private int run(ServerPlayerEntity p) {
        if(active==null || active.menu==null || p==null) return 0;
        active.menu.home(p,0);
        return 1;
    }
    private int runAdmin(ServerPlayerEntity p) {
        if(active==null || active.menu==null || p==null || !admin(p)) return 0;
        active.menu.admin(p);
        return 1;
    }
    @Override public void onInitialize() {
        STATUS.info("[HoeLand] Fabric 1.21.10 initializing");
        ServerLifecycleEvents.SERVER_STARTING.register(s->new HoeLand().load(s));
        ServerLifecycleEvents.SERVER_STOPPED.register(s->{ if(active!=null && active.server==s) active=null; });
        ServerTickEvents.END_SERVER_TICK.register(s->{
            HoeLand mod=active;
            if(mod==null || mod.server!=s)return;
            for(int n=mod.tasks.size();n>0;n--) mod.tasks.remove().run();
            if(++mod.tick%mod.cfg.interval==0) mod.selector.tick();
            mod.guard.tick();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler,s)->{
            if(active!=null){active.selector.quit(handler.player);active.guard.leave(handler.player);}
        });
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((p,from,to)->{
            if(active!=null){active.selector.clearSelection(p);active.guard.leave(p);}
        });
        CommandRegistrationCallback.EVENT.register((dispatcher,registry,environment)->{
            dispatcher.register(CommandManager.literal("home").executes(ctx->run(ctx.getSource().getPlayer())));
            dispatcher.register(CommandManager.literal("homeadmin")
                .requires(source -> source.getEntity() instanceof ServerPlayerEntity player && admin(player))
                .executes(ctx -> runAdmin(ctx.getSource().getPlayer())));
        });
        AttackBlockCallback.EVENT.register((player,world,hand,pos,side)->{
            HoeLand mod=active;
            if(mod==null || player.isSpectator()) return ActionResult.PASS;
            if(hand==Hand.MAIN_HAND && mod.hoe(player,world)) {
                if(player instanceof ServerPlayerEntity p) mod.selector.select(p,pos,true);
                return ActionResult.SUCCESS;
            }
            if(player instanceof ServerPlayerEntity p && !mod.guard.mayBreak(p,pos))return ActionResult.FAIL;
            return ActionResult.PASS;
        });
        PlayerBlockBreakEvents.BEFORE.register((w,player,pos,state,blockEntity)->
            active==null || !(player instanceof ServerPlayerEntity p) || (!active.hoe(p,w) && active.guard.mayBreak(p,pos)));
        UseBlockCallback.EVENT.register((player,world,hand,hit)->{
            HoeLand mod=active;
            if(mod==null || player.isSpectator()) return ActionResult.PASS;
            if(player instanceof ServerPlayerEntity p && mod.guard.locked(p,hit.getBlockPos())) return ActionResult.FAIL;
            if(mod.hoe(player,world)) {
                if(hand==Hand.MAIN_HAND && player instanceof ServerPlayerEntity p) mod.selector.select(p,hit.getBlockPos(),false);
                return ActionResult.SUCCESS;
            }
            if(player instanceof ServerPlayerEntity p && !mod.guard.useBlock(p,hand,hit))return ActionResult.FAIL;
            return ActionResult.PASS;
        });
        UseItemCallback.EVENT.register((player,w,hand)->{
            if(active!=null && player instanceof ServerPlayerEntity p && !active.guard.useItem(p,hand))return ActionResult.FAIL;
            return ActionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player,w,hand,entity,hit)->
            active!=null && player instanceof ServerPlayerEntity p && active.guard.locked(p,entity.getBlockPos()) ? ActionResult.FAIL : ActionResult.PASS);
        AttackEntityCallback.EVENT.register((p,w,hand,target,hit)->
            Protection.duel(p,target)?ActionResult.FAIL:ActionResult.PASS);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim,damage,amount)->
            !(victim instanceof ServerPlayerEntity p) || !Protection.duel(damage.getAttacker(),p));
    }
}
