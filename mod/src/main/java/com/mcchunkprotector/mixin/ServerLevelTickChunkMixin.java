package com.mcchunkprotector.mixin;

import com.mcchunkprotector.FrozenRegionManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 随机刻冻结（模式 C）：在区块随机刻回合的入口短路。
 *
 * ServerLevel.tickChunk 依次执行雷击、降水（积雪/结冰）和每个区块 section 的随机刻；
 * 这里按目标区块判断，命中即整回合跳过。因此作物、农田湿度、植被蔓延、树叶腐烂、
 * 火焰、冰雪等所有随机刻驱动的变化一起停止，且每个区块每 tick 只有一次 O(1) 查询，
 * 不需要按方块类型枚举（对 mod 作物同样生效）。scheduled/fluid/block-entity tick 不在本模式内。
 */
@Mixin(ServerLevel.class)
public class ServerLevelTickChunkMixin {

    @Inject(method = "tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V",
            at = @At("HEAD"), cancellable = true)
    private void mcchunkprotector$skipRandomTicks(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        var mgr = FrozenRegionManager.get();
        if (mgr == null) return;

        var level = (ServerLevel) (Object) this;
        var pos = chunk.getPos();
        if (mgr.isRandomTickFrozen(level.dimension().location(), pos.x, pos.z)) {
            ci.cancel();
        }
    }
}
