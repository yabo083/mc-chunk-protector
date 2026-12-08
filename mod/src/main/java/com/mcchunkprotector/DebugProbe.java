package com.mcchunkprotector;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.SeagrassBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OP 调试探针：在指定区块生成农田并种下当前加载的全部“可增长”作物，
 * 然后通过真实入口 {@code ServerLevel.tickChunk} 强制推进随机刻，最后对比初始状态。
 *
 * 它不是运行时逻辑的一部分：不持有 Level 引用，记录按区块键限额保存，服务器重启即清空。
 * 随机刻冻结是否生效在这里是可直接判定的事实：受保护区块的强制回合必须一个字节都不变，
 * 对照区块必须发生变化；否则说明注入没挂上。
 */
final class DebugProbe {
    // 隔一格放置：相邻方块之间的形状更新会连锁删掉不匹配基质的方块，间隔一格才能得到稳定的探针场。
    static final int MAX_CELLS = 8 * 8;
    private static final int MAX_FARMS = 8;
    private static final int MAX_EXAMPLES = 8;
    // 普通放置：能在此基质上存活的方块留下，活不下来的当场自毁并被跳过（不伪造非法状态）。
    private static final int PLACE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS;

    private static final Map<FarmKey, Farm> FARMS = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<FarmKey, Farm> eldest) {
            return size() > MAX_FARMS;
        }
    };

    private DebugProbe() {}

    static void reset() {
        FARMS.clear();
    }

    record FarmKey(ResourceLocation dimension, int chunkX, int chunkZ) {}

    private static final class Farm {
        private final long[] positions;
        private final BlockState[] initialStates;
        private final int y;

        private Farm(long[] positions, BlockState[] initialStates, int y) {
            this.positions = positions;
            this.initialStates = initialStates;
            this.y = y;
        }
    }

    record PlantResult(int planted, int skipped, int vanished, int unstable) {}

    record TickReport(int planted, int changed, int removedToAir, int y, List<String> examples) {}

    static PlantResult plant(CommandSourceStack source, int chunkX, int chunkZ, int y) {
        ServerLevel level = source.getLevel();
        LevelChunk chunk = level.getChunk(chunkX, chunkZ);
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();

        BlockState farmland = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int index = 0; index < MAX_CELLS; index++) {
            BlockPos ground = new BlockPos(minX + (index & 7) * 2, y - 1, minZ + (index >> 3) * 2);
            BlockPos crop = ground.above();
            level.setBlock(ground, farmland, PLACE_FLAGS);
            level.setBlock(crop, air, PLACE_FLAGS);
        }

        List<Block> candidates = candidates();
        int planted = 0;
        int skipped = 0;
        int vanished = 0;
        long[] positions = new long[MAX_CELLS];
        BlockState[] initialStates = new BlockState[MAX_CELLS];
        for (Block block : candidates) {
            if (planted >= MAX_CELLS) {
                skipped++;
                continue;
            }
            BlockPos pos = new BlockPos(minX + (planted & 7) * 2, y, minZ + (planted >> 3) * 2);
            BlockState state = block.defaultBlockState();
            level.setBlock(pos, state, PLACE_FLAGS);
            BlockState readBack = level.getBlockState(pos);
            if (readBack != state) {
                vanished++;
                continue;
            }
            positions[planted] = pos.asLong();
            initialStates[planted] = state;
            planted++;
        }

        int stable = 0;
        int unstable = 0;
        for (int i = 0; i < planted; i++) {
            BlockPos pos = BlockPos.of(positions[i]);
            BlockState initial = initialStates[i];
            if (level.getBlockState(pos) != initial) continue;
            // 只留下在当前基质上实际能存活的探针，并再模拟一次向下邻居更新：
            // 例如种在耕地上的仙人掌/甘蔗/下界疣本来就不合法，会在之后的任意一次外部更新里变成空气，
            // 把这类"环境杀"算进随机刻统计就会产生假阳性。
            if (!initial.canSurvive(level, pos)
                    || initial.updateShape(Direction.DOWN, level.getBlockState(pos.below()), level, pos, pos.below()) != initial) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), PLACE_FLAGS);
                unstable++;
                continue;
            }
            positions[stable] = positions[i];
            initialStates[stable] = initial;
            stable++;
        }
        int lost = planted - stable - unstable;
        FARMS.remove(new FarmKey(level.dimension().location(), chunkX, chunkZ));
        FARMS.put(new FarmKey(level.dimension().location(), chunkX, chunkZ),
                new Farm(java.util.Arrays.copyOf(positions, stable),
                        java.util.Arrays.copyOf(initialStates, stable), y));
        return new PlantResult(stable, skipped, vanished + lost, unstable);
    }

    static int forceTicks(CommandSourceStack source, int chunkX, int chunkZ, int rounds, int speed) {
        ServerLevel level = source.getLevel();
        LevelChunk chunk = level.getChunk(chunkX, chunkZ);
        int attempts = speed > 0 ? speed : level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        for (int round = 0; round < rounds; round++) {
            level.tickChunk(chunk, attempts);
        }
        return attempts;
    }

    static TickReport report(CommandSourceStack source, int chunkX, int chunkZ) {
        ServerLevel level = source.getLevel();
        Farm farm = FARMS.get(new FarmKey(level.dimension().location(), chunkX, chunkZ));
        if (farm == null) return null;

        int changed = 0;
        int removedToAir = 0;
        List<String> examples = new ArrayList<>(MAX_EXAMPLES);
        for (int i = 0; i < farm.positions.length; i++) {
            BlockState initial = farm.initialStates[i];
            if (initial == null) continue;
            BlockState current = level.getBlockState(BlockPos.of(farm.positions[i]));
            if (current != initial) {
                changed++;
                if (current.isAir()) removedToAir++;
                if (examples.size() < MAX_EXAMPLES) {
                    examples.add(BlockPos.of(farm.positions[i]).toShortString() + " "
                            + initial.getBlock() + "\u2192" + current.getBlock());
                }
            }
        }
        return new TickReport(farm.positions.length, changed, removedToAir, farm.y, List.copyOf(examples));
    }

    /**
     * 作物优先：CropBlock（原版与大多数 mod 作物的共同父类）和 StemBlock 排在最前，
     * 其次是甘蔗/竹子/仙人掌/下界疣/可可豆/藤蔓/海带等非 BushBlock 的可增长方块。
     * 只按类判断、不按 id 枚举，所以 mod 作物在模组包里自动被包含。
     */
    private static List<Block> candidates() {
        List<Block> crops = new ArrayList<>();
        List<Block> others = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            if (!state.isRandomlyTicking()) continue;
            if (block instanceof CropBlock || block instanceof StemBlock) {
                crops.add(block);
            } else if (isGrowablePlant(block)) {
                others.add(block);
            }
        }
        crops.addAll(others);
        return crops;
    }

    private static boolean isGrowablePlant(Block block) {
        return block instanceof SugarCaneBlock
                || block instanceof BambooStalkBlock
                || block instanceof CactusBlock
                || block instanceof NetherWartBlock
                || block instanceof CocoaBlock
                || block instanceof GrowingPlantBlock
                || block instanceof KelpBlock
                || block instanceof SeagrassBlock
                || block instanceof VineBlock
                || block instanceof MultifaceBlock
                || block instanceof ChorusFlowerBlock;
    }
}
