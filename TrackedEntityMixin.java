package mod.afterlife.mixin;

import mod.afterlife.Afterlife;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** В потустороннем мире игроки не получают друг друга от сервера, то есть не видят. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackedEntityMixin {
    @Shadow @Final Entity entity;

    @Shadow public abstract void removePlayer(ServerPlayer player);

    @Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true)
    private void afterlife$hide(ServerPlayer viewer, CallbackInfo ci) {
        if (entity != viewer && entity instanceof ServerPlayer
                && Afterlife.inOtherworld(entity) && Afterlife.inOtherworld(viewer)) {
            removePlayer(viewer);
            ci.cancel();
        }
    }
}
