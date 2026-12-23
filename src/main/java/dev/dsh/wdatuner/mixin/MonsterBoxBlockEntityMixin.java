package dev.dsh.wdatuner.mixin;

import dev.dsh.wdatuner.WdaMonsterBoxHandler;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.violetmoon.quark.content.world.block.be.MonsterBoxBlockEntity", remap = false)
public abstract class MonsterBoxBlockEntityMixin {

    @Inject(method = "spawnMobs", at = @At("HEAD"), cancellable = true, remap = false)
    private void wdaTuner$handleCustomWdaBurst(CallbackInfo ci) {
        if (WdaMonsterBoxHandler.tryHandleCustomSpawn((BlockEntity) (Object) this)) {
            ci.cancel();
        }
    }
}
