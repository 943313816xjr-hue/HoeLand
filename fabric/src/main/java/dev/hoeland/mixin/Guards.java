package dev.hoeland.mixin;

// Minecraft 1.21.10 intermediary selectors. The build remaps class references with TinyRemapper.
import dev.hoeland.Protection;
import java.util.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import net.minecraft.block.*;
import net.minecraft.entity.*;
import net.minecraft.entity.effect.*;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.fluid.*;
import net.minecraft.item.*;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.*;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.*;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.*;
import net.minecraft.world.explosion.ExplosionImpl;

@Mixin(ServerWorld.class)
abstract class Spawn {
    @Inject(method="method_8649", at=@At("HEAD"), cancellable=true,remap=false)
    private void hoeland$spawn(Entity entity, CallbackInfoReturnable<Boolean> ci) {
        if(!Protection.spawn((ServerWorld)(Object)this,entity))ci.setReturnValue(false);
    }
}

@Mixin(ExplosionImpl.class)
abstract class Blast {
    @Inject(method="method_61740",at=@At("RETURN"),cancellable=true,remap=false)
    private void hoeland$blast(CallbackInfoReturnable<List<BlockPos>> ci) {
        var world=((ExplosionImpl)(Object)this).getWorld();
        ArrayList<BlockPos> list=new ArrayList<>(ci.getReturnValue());
        list.removeIf(pos->!Protection.explosion(world,pos));
        ci.setReturnValue(list);
    }
}

@Mixin(FireBlock.class)
abstract class Fire {
    @Inject(method="method_10196",at=@At("HEAD"),cancellable=true,remap=false)
    private void hoeland$burn(World world,BlockPos pos,int factor,Random random,int age,CallbackInfo ci) {
        if(!Protection.burn(world,pos))ci.cancel();
    }
    @WrapOperation(method="method_9588",at=@At(value="INVOKE",target="Lnet/minecraft/class_3218;method_8652(Lnet/minecraft/class_2338;Lnet/minecraft/class_2680;I)Z",ordinal=1),remap=false)
    private boolean hoeland$spread(ServerWorld w,BlockPos pos,BlockState state,int flags,Operation<Boolean> op) {
        return Protection.spread(w,pos) && op.call(w,pos,state,flags);
    }
    @WrapOperation(method="method_10196",at=@At(value="INVOKE",target="Lnet/minecraft/class_1937;method_8652(Lnet/minecraft/class_2338;Lnet/minecraft/class_2680;I)Z"),remap=false)
    private boolean hoeland$replace(World w,BlockPos pos,BlockState state,int flags,Operation<Boolean> op) {
        return Protection.spread(w,pos) ? op.call(w,pos,state,flags) : w.removeBlock(pos,false);
    }
}

@Mixin(LavaFluid.class)
abstract class Lava {
    @WrapOperation(method="method_15792",at=@At(value="INVOKE",target="Lnet/minecraft/class_3218;method_8501(Lnet/minecraft/class_2338;Lnet/minecraft/class_2680;)Z"),remap=false)
    private boolean hoeland$ignite(ServerWorld w,BlockPos pos,BlockState state,Operation<Boolean> op) {
        return Protection.spread(w,pos) && op.call(w,pos,state);
    }
}

@Mixin({FlowableFluid.class,LavaFluid.class})
abstract class Flow {
    @Inject(method="method_15745",at=@At("HEAD"),cancellable=true,remap=false)
    private void hoeland$flow(WorldAccess w,BlockPos pos,BlockState state,Direction dir,FluidState fluid,CallbackInfo ci) {
        if(!Protection.flow(w,pos,dir))ci.cancel();
    }
}

@Mixin(PistonBlock.class)
abstract class Piston {
    @Inject(method="method_11481",at=@At("HEAD"),cancellable=true,remap=false)
    private void hoeland$piston(World w,BlockPos base,Direction dir,boolean extend,CallbackInfoReturnable<Boolean> ci) {
        if(!Protection.piston(w,base,dir,extend))ci.setReturnValue(false);
    }
}

@Mixin(BlockItem.class)
abstract class Place {
    @Inject(method="method_7712",at=@At("HEAD"),cancellable=true,remap=false)
    private void hoeland$place(ItemPlacementContext context,CallbackInfoReturnable<ActionResult> ci) {
        if(!Protection.canPlace(context))ci.setReturnValue(ActionResult.FAIL);
    }
}

@Mixin(BucketItem.class)
abstract class Bucket {
    @Inject(method="method_7731",at=@At("HEAD"),cancellable=true,remap=false)
    private void hoeland$pour(LivingEntity user,World w,BlockPos pos,BlockHitResult hit,CallbackInfoReturnable<Boolean> ci) {
        if(!Protection.bucket(user,pos))ci.setReturnValue(false);
    }
}

@Mixin(FarmlandBlock.class)
abstract class Soil {
    @Inject(method="method_10125",at=@At("HEAD"),cancellable=true,remap=false)
    private static void hoeland$soil(Entity entity,BlockState state,World world,BlockPos pos,CallbackInfo ci) {
        if(!Protection.physical(entity,pos,false) || (entity instanceof Monster && !Protection.mob(world,pos)))ci.cancel();
    }
}

@Mixin(AbstractPressurePlateBlock.class)
abstract class Plate {
    @Inject(method="method_9548",at=@At("HEAD"),cancellable=true,remap=false)
    private void hoeland$plate(BlockState state,World world,BlockPos pos,Entity e,EntityCollisionHandler handler,boolean flag,CallbackInfo ci) {
        if(!Protection.physical(e,pos,true))ci.cancel();
    }
}

@Mixin(World.class)
abstract class Grief {
    @Inject(method="method_30093",at=@At("HEAD"),cancellable=true,remap=false)
    private void hoeland$grief(BlockPos pos,boolean drop,Entity entity,int depth,CallbackInfoReturnable<Boolean> ci) {
        if(entity instanceof Monster && !Protection.mob((World)(Object)this,pos))ci.setReturnValue(false);
    }
}

@Mixin(EnderDragonEntity.class)
abstract class Dragon {
    @WrapOperation(method="method_6821",at=@At(value="INVOKE",target="Lnet/minecraft/class_3218;method_8650(Lnet/minecraft/class_2338;Z)Z"),remap=false)
    private boolean hoeland$dragon(ServerWorld w,BlockPos pos,boolean move,Operation<Boolean> op) {
        return Protection.mob(w,pos) && op.call(w,pos,move);
    }
}

@Mixin(targets="net.minecraft.class_1560$class_1561",remap=false)
abstract class EnderPlace {
    @Inject(method="method_7033",at=@At("HEAD"),cancellable=true,remap=false)
    private void hoeland$place(World w,BlockPos pos,BlockState carried,BlockState above,BlockState below,BlockPos base,CallbackInfoReturnable<Boolean> ci) {
        if(!Protection.mob(w,pos))ci.setReturnValue(false);
    }
}

@Mixin(targets="net.minecraft.class_1560$class_1563",remap=false)
abstract class EnderPickup {
    @WrapOperation(method="method_6268",at=@At(value="INVOKE",target="Lnet/minecraft/class_1937;method_8320(Lnet/minecraft/class_2338;)Lnet/minecraft/class_2680;"),remap=false)
    private BlockState hoeland$check(World w,BlockPos pos,Operation<BlockState> op) {
        return Protection.mob(w,pos)?op.call(w,pos):Blocks.AIR.getDefaultState();
    }
}

@Mixin(LivingEntity.class)
abstract class Potions {
    @Inject(method="method_37222",at=@At("HEAD"),cancellable=true,remap=false)
    private void hoeland$effects(StatusEffectInstance effect,Entity source,CallbackInfoReturnable<Boolean> ci) {
        if(effect.getEffectType().value().getCategory()!=StatusEffectCategory.HARMFUL)return;
        if(source instanceof AreaEffectCloudEntity cloud)source=cloud.getOwner();
        if(source instanceof ProjectileEntity shot)source=shot.getOwner();
        if(Protection.duel(source,(LivingEntity)(Object)this))ci.setReturnValue(false);
    }
}
