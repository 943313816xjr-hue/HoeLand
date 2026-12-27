package dev.hoeland;

import dev.hoeland.Claims.Claim;
import dev.hoeland.Rules.Flag;
import net.minecraft.block.*;
import net.minecraft.block.enums.ChestType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.*;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.*;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.block.piston.PistonHandler;
import java.util.*;
import static dev.hoeland.Right.*;

public final class Protection {
    private final HoeLand mod;
    private final Map<UUID,Long> notices=new HashMap<>();
    private record Opened(ServerPlayerEntity player,BlockPos pos,ScreenHandler handler) {}
    private final Map<UUID,Opened> storage=new HashMap<>();
    Protection(HoeLand mod){this.mod=mod;}

    static Claim at(World world,BlockPos pos) {
        HoeLand data=HoeLand.active;
        if(data==null || !data.cfg.protection || !(world instanceof ServerWorld sw) || sw.getServer()!=data.server)return null;
        return data.claims.at(HoeLand.dimension(world),pos.getX(),pos.getY(),pos.getZ());
    }
    static boolean disabled(World world,BlockPos pos,Flag flag) {
        Claim c=at(world,pos);
        return c!=null && !c.rules().enabled(flag);
    }
    private static void message(ServerPlayerEntity p,Claim c,String reason) {
        Protection g=HoeLand.active.guard;
        long now=System.currentTimeMillis();
        if(now-g.notices.getOrDefault(p.getUuid(),0L)>1500) {
            g.notices.put(p.getUuid(),now);
            Selector.tell(p,"§c"+c.shown()+" "+reason);
        }
    }
    private static boolean allowed(ServerPlayerEntity p,BlockPos pos,Right right) {
        Claim c=at(p.getEntityWorld(),pos);
        if(c==null || c.allows(p.getUuid(),right) || HoeLand.admin(p))return true;
        message(p,c,"未授权「"+right.title+"」。");
        return false;
    }
    boolean locked(ServerPlayerEntity p,BlockPos pos) {
        Claim c=at(p.getEntityWorld(),pos);
        if(c==null || !c.locked(p.getUuid())) c=at(p.getEntityWorld(),p.getBlockPos());
        if(c==null || !c.locked(p.getUuid()) || HoeLand.admin(p))return false;
        message(p,c,"禁止陌生玩家使用右键。");
        return true;
    }
    private static Right category(World w,BlockPos pos) {
        BlockState state=w.getBlockState(pos);
        Block b=state.getBlock();
        if(b instanceof DoorBlock || b instanceof TrapdoorBlock || b instanceof FenceGateBlock) return DOOR;
        if(b instanceof ButtonBlock || b instanceof LeverBlock || b instanceof AbstractPressurePlateBlock) return SWITCH;
        if(b instanceof ChestBlock || b instanceof EnderChestBlock || b instanceof ShulkerBoxBlock ||
           b instanceof LecternBlock || b instanceof DecoratedPotBlock || b instanceof ChiseledBookshelfBlock ||
           (state.hasBlockEntity() && w.getBlockEntity(pos) instanceof Inventory))return STORAGE;
        return USE;
    }
    private static boolean container(ServerPlayerEntity p,BlockPos pos) {
        if(!allowed(p,pos,STORAGE)) return false;
        BlockState state=p.getEntityWorld().getBlockState(pos);
        return !(state.getBlock() instanceof ChestBlock) || state.get(ChestBlock.CHEST_TYPE)==ChestType.SINGLE
                || allowed(p,pos.offset(ChestBlock.getFacing(state)),STORAGE);
    }
    boolean mayBreak(ServerPlayerEntity p,BlockPos pos) {
        return allowed(p,pos,BREAK) && (category(p.getEntityWorld(),pos)!=STORAGE || container(p,pos));
    }
    boolean useBlock(ServerPlayerEntity p,Hand hand,BlockHitResult hit) {
        if(!mod.cfg.protection || mod.claims.count()==0)return true;
        BlockPos pos=hit.getBlockPos();
        ItemStack stack=p.getStackInHand(hand);
        World w=p.getEntityWorld();
        Right r=category(w,pos);
        boolean place=stack.getItem() instanceof BlockItem;
        boolean bucket=stack.getItem() instanceof BucketItem;
        if((place || bucket) && (p.isSneaking() || (r==USE && !w.getBlockState(pos).hasBlockEntity() &&
                w.getBlockState(pos).createScreenHandlerFactory(w,pos)==null && !(w.getBlockState(pos).getBlock() instanceof BedBlock)))) {
            if(!allowed(p,pos,place?PLACE:BUCKET))return false;
            if(place && !canPlace(new ItemPlacementContext(p,hand,stack,hit))) return false;
            return true;
        }
        if(r!=STORAGE) return allowed(p,pos,r);
        if(!container(p,pos))return false;
        ScreenHandler prior=p.currentScreenHandler;
        mod.tasks.add(()->{
            if(!p.isDisconnected() && prior!=p.currentScreenHandler && p.currentScreenHandler!=p.playerScreenHandler)
                storage.put(p.getUuid(),new Opened(p,pos.toImmutable(),p.currentScreenHandler));
        });
        return true;
    }
    void tick() {
        storage.values().removeIf(record->{
            ServerPlayerEntity p=record.player();
            if(p.isDisconnected() || p.currentScreenHandler!=record.handler())return true;
            if(container(p,record.pos()))return false;
            p.closeHandledScreen();
            return true;
        });
    }
    void leave(ServerPlayerEntity p){storage.remove(p.getUuid());notices.remove(p.getUuid());}
    boolean useItem(ServerPlayerEntity p,Hand hand) {
        if(locked(p,p.getBlockPos()))return false;
        if(p.getStackInHand(hand).getItem() instanceof BucketItem) {
            HitResult ray=p.raycast(p.getBlockInteractionRange(),1f,true);
            if(ray instanceof BlockHitResult b && ray.getType()==HitResult.Type.BLOCK)
                return allowed(p,b.getBlockPos(),BUCKET);
        }
        return true;
    }
    public static boolean canPlace(ItemPlacementContext ctx) {
        if(!(ctx.getPlayer() instanceof ServerPlayerEntity p))return true;
        BlockPos pos=ctx.getBlockPos();
        if(!allowed(p,pos,PLACE))return false;
        if(ctx.getStack().getItem() instanceof BlockItem item) {
            Block b=item.getBlock();
            if((b instanceof DoorBlock || b instanceof TallPlantBlock) && !allowed(p,pos.up(),PLACE))return false;
            if(b instanceof BedBlock && !allowed(p,pos.offset(ctx.getHorizontalPlayerFacing()),PLACE))return false;
        }
        return true;
    }
    public static boolean bucket(Entity user,BlockPos pos) {
        return !(user instanceof ServerPlayerEntity p) || allowed(p,pos,BUCKET);
    }
    public static boolean physical(Entity e,BlockPos pos,boolean plate) {
        return !(e instanceof ServerPlayerEntity p) || allowed(p,pos,plate?SWITCH:USE);
    }
    public static boolean duel(Entity a,Entity b) {
        return a!=b && a instanceof ServerPlayerEntity && b instanceof ServerPlayerEntity &&
            (disabled(a.getEntityWorld(),a.getBlockPos(),Flag.PVP) || disabled(b.getEntityWorld(),b.getBlockPos(),Flag.PVP));
    }
    public static boolean spawn(World w, Entity e) {
        return !(e instanceof Monster) || !disabled(w,e.getBlockPos(),Flag.MONSTERS);
    }
    public static boolean mob(World w,BlockPos pos){return !disabled(w,pos,Flag.MOB_CHANGE);}
    public static boolean burn(World w,BlockPos pos){return !disabled(w,pos,Flag.BURN);}
    public static boolean spread(World w,BlockPos pos){return !disabled(w,pos,Flag.SPREAD);}
    public static boolean explosion(World w,BlockPos pos){return !disabled(w,pos,Flag.EXPLOSION);}
    public static boolean flow(WorldAccess w,BlockPos pos,Direction direction) {
        if(!(w instanceof ServerWorld world))return true;
        Claim c=at(world,pos);
        return c==null || c.rules().enabled(Flag.INFLOW) || c==at(world,pos.offset(direction.getOpposite()));
    }
    public static boolean piston(World w,BlockPos base,Direction dir,boolean extend) {
        if(!(w instanceof ServerWorld) || HoeLand.active==null || !HoeLand.active.cfg.protection || HoeLand.active.claims.count()==0)return true;
        Claim origin=at(w,base);
        if(extend && at(w,base.offset(dir))!=origin) return false;
        PistonHandler handler=new PistonHandler(w,base,dir,extend);
        if(!handler.calculatePush())return true;
        for(BlockPos pos:handler.getBrokenBlocks())if(at(w,pos)!=origin)return false;
        for(BlockPos pos:handler.getMovedBlocks())
            if(at(w,pos)!=origin || at(w,pos.offset(handler.getMotionDirection()))!=origin)return false;
        return true;
    }
}
