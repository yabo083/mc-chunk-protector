package com.mcchunkprotector;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.io.IOException;

public final class CporCommand {
    private CporCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("cpor").requires(source -> source.hasPermission(2));
        root.then(Commands.literal("status")
                .executes(context -> status(context.getSource(), currentX(context.getSource()), currentZ(context.getSource())))
                .then(Commands.argument("chunkX", chunkArgument())
                        .then(Commands.argument("chunkZ", chunkArgument())
                                .executes(context -> status(context.getSource(),
                                        IntegerArgumentType.getInteger(context, "chunkX"),
                                        IntegerArgumentType.getInteger(context, "chunkZ"))))));
        root.then(Commands.literal("reload").executes(context -> reload(context.getSource())));
        root.then(editBranch("add", true));
        root.then(editBranch("remove", false));
        root.then(debugBranch());
        dispatcher.register(root);
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> debugBranch() {
        return Commands.literal("debug")
                .then(Commands.literal("farm")
                        .then(Commands.literal("here")
                                .executes(context -> debugFarm(context.getSource(),
                                        currentX(context.getSource()), currentZ(context.getSource()),
                                        currentY(context.getSource())))
                                .then(Commands.argument("y", yArgument())
                                        .executes(context -> debugFarm(context.getSource(),
                                                currentX(context.getSource()), currentZ(context.getSource()),
                                                IntegerArgumentType.getInteger(context, "y")))))
                        .then(Commands.argument("chunkX", chunkArgument())
                                .then(Commands.argument("chunkZ", chunkArgument())
                                        .then(Commands.argument("y", yArgument())
                                                .executes(context -> debugFarm(context.getSource(),
                                                        IntegerArgumentType.getInteger(context, "chunkX"),
                                                        IntegerArgumentType.getInteger(context, "chunkZ"),
                                                        IntegerArgumentType.getInteger(context, "y")))))))
                .then(Commands.literal("ticks")
                        .then(Commands.literal("here")
                                .then(Commands.argument("rounds", roundsArgument())
                                        .executes(context -> debugTicks(context.getSource(),
                                                currentX(context.getSource()), currentZ(context.getSource()),
                                                IntegerArgumentType.getInteger(context, "rounds"), 0))
                                        .then(Commands.argument("speed", speedArgument())
                                                .executes(context -> debugTicks(context.getSource(),
                                                        currentX(context.getSource()), currentZ(context.getSource()),
                                                        IntegerArgumentType.getInteger(context, "rounds"),
                                                        IntegerArgumentType.getInteger(context, "speed"))))))
                        .then(Commands.argument("chunkX", chunkArgument())
                                .then(Commands.argument("chunkZ", chunkArgument())
                                        .then(Commands.argument("rounds", roundsArgument())
                                                .executes(context -> debugTicks(context.getSource(),
                                                        IntegerArgumentType.getInteger(context, "chunkX"),
                                                        IntegerArgumentType.getInteger(context, "chunkZ"),
                                                        IntegerArgumentType.getInteger(context, "rounds"), 0))
                                                .then(Commands.argument("speed", speedArgument())
                                                        .executes(context -> debugTicks(context.getSource(),
                                                                IntegerArgumentType.getInteger(context, "chunkX"),
                                                                IntegerArgumentType.getInteger(context, "chunkZ"),
                                                                IntegerArgumentType.getInteger(context, "rounds"),
                                                                IntegerArgumentType.getInteger(context, "speed"))))))))
                .then(Commands.literal("report")
                        .then(Commands.literal("here")
                                .executes(context -> debugReport(context.getSource(),
                                        currentX(context.getSource()), currentZ(context.getSource()))))
                        .then(Commands.argument("chunkX", chunkArgument())
                                .then(Commands.argument("chunkZ", chunkArgument())
                                        .executes(context -> debugReport(context.getSource(),
                                                IntegerArgumentType.getInteger(context, "chunkX"),
                                                IntegerArgumentType.getInteger(context, "chunkZ"))))));
    }

    private static IntegerArgumentType yArgument() {
        return IntegerArgumentType.integer(-64, 320);
    }

    private static IntegerArgumentType roundsArgument() {
        return IntegerArgumentType.integer(1, 2000);
    }

    private static IntegerArgumentType speedArgument() {
        return IntegerArgumentType.integer(1, 1000);
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> editBranch(
            String name, boolean adding) {
        return Commands.literal(name)
                .then(modeBranch("place", FrozenRegionManager.PLACE_BLOCK, adding))
                .then(modeBranch("freeze", FrozenRegionManager.FREEZE_UPDATES, adding))
                .then(modeBranch("random", FrozenRegionManager.FREEZE_RANDOM_TICKS, adding));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> modeBranch(
            String name, String mode, boolean adding) {
        return Commands.literal(name)
                .then(Commands.literal("here").executes(context -> edit(context.getSource(), mode, adding,
                        currentX(context.getSource()), currentZ(context.getSource()),
                        currentX(context.getSource()), currentZ(context.getSource()))))
                .then(Commands.literal("rect")
                        .then(Commands.argument("x1", chunkArgument())
                                .then(Commands.argument("z1", chunkArgument())
                                        .then(Commands.argument("x2", chunkArgument())
                                                .then(Commands.argument("z2", chunkArgument())
                                                        .executes(context -> edit(context.getSource(), mode, adding,
                                                                IntegerArgumentType.getInteger(context, "x1"),
                                                                IntegerArgumentType.getInteger(context, "z1"),
                                                                IntegerArgumentType.getInteger(context, "x2"),
                                                                IntegerArgumentType.getInteger(context, "z2"))))))));
    }

    private static IntegerArgumentType chunkArgument() {
        return IntegerArgumentType.integer(FrozenRegionManager.MIN_CHUNK, FrozenRegionManager.MAX_CHUNK);
    }

    private static int edit(CommandSourceStack source, String mode, boolean adding,
                            int x1, int z1, int x2, int z2) {
        FrozenRegionManager manager = FrozenRegionManager.get();
        if (manager == null) return fail(source, "管理器尚未初始化");
        var area = new FrozenRegionManager.Fence(
                Math.min(x1, x2), Math.min(z1, z2), Math.max(x1, x2), Math.max(z1, z2));
        try {
            var editor = new RegionConfigEditor(manager);
            var result = adding
                    ? editor.add(source.getLevel().dimension().location(), mode, area)
                    : editor.remove(source.getLevel().dimension().location(), mode, area);
            String action = adding ? "添加" : "移除";
            source.sendSuccess(() -> Component.literal("[CPOR] " + action + (result.changed() ? "成功" : "无变化")
                    + "，当前矩形数=" + result.fenceCount()), true);
            return result.changed() ? 1 : 0;
        } catch (IOException | RuntimeException e) {
            ChunkProtectorMod.LOG.warn("[ChunkProtector] command edit failed", e);
            return fail(source, "修改失败：" + safeMessage(e));
        }
    }

    private static int status(CommandSourceStack source, int chunkX, int chunkZ) {
        FrozenRegionManager manager = FrozenRegionManager.get();
        if (manager == null) return fail(source, "管理器尚未初始化");
        var dimension = source.getLevel().dimension().location();
        boolean place = manager.isPlaceBlocked(dimension, chunkX, chunkZ);
        boolean freeze = manager.isFrozen(dimension, chunkX, chunkZ);
        boolean random = manager.isRandomTickFrozen(dimension, chunkX, chunkZ);
        int placeFences = manager.fenceCount(dimension, FrozenRegionManager.PLACE_BLOCK);
        int freezeFences = manager.fenceCount(dimension, FrozenRegionManager.FREEZE_UPDATES);
        int randomFences = manager.fenceCount(dimension, FrozenRegionManager.FREEZE_RANDOM_TICKS);
        source.sendSuccess(() -> Component.literal("[CPOR] " + dimension + " chunk(" + chunkX + "," + chunkZ
                + ") place=" + place + " freeze=" + freeze + " random=" + random
                + "；矩形 place=" + placeFences + " freeze=" + freezeFences + " random=" + randomFences), false);
        return 1;
    }

    private static int debugFarm(CommandSourceStack source, int chunkX, int chunkZ, int y) {
        try {
            var result = DebugProbe.plant(source, chunkX, chunkZ, y);
            int minX = chunkX << 4;
            int minZ = chunkZ << 4;
            int maxX = minX + 14;
            int maxZ = minZ + 14;
            source.sendSuccess(() -> Component.literal("[CPOR] debug farm chunk(" + chunkX + "," + chunkZ + ") y=" + y
                    + "：种下 " + result.planted() + " 种方块，放置失败或失效 " + result.vanished()
                    + "，稳定性剔除 " + result.unstable() + "，超出 64 格跳过 " + result.skipped()
                    + "；范围 x=" + minX + ".." + maxX + " z=" + minZ + ".." + maxZ + "（隔一格），可 /tp "
                    + (minX + 7) + " " + (y + 1) + " " + (minZ + 7)), false);
            return 1;
        } catch (RuntimeException e) {
            ChunkProtectorMod.LOG.warn("[ChunkProtector] debug farm failed", e);
            return fail(source, "生成调试农田失败：" + safeMessage(e));
        }
    }

    private static int debugTicks(CommandSourceStack source, int chunkX, int chunkZ, int rounds, int speed) {
        try {
            int attempts = DebugProbe.forceTicks(source, chunkX, chunkZ, rounds, speed);
            source.sendSuccess(() -> Component.literal("[CPOR] debug ticks chunk(" + chunkX + "," + chunkZ + ")："
                    + rounds + " 回合 × " + attempts + " 次随机刻尝试"), false);
            return 1;
        } catch (RuntimeException e) {
            ChunkProtectorMod.LOG.warn("[ChunkProtector] debug ticks failed", e);
            return fail(source, "强制随机刻失败：" + safeMessage(e));
        }
    }

    private static int debugReport(CommandSourceStack source, int chunkX, int chunkZ) {
        var report = DebugProbe.report(source, chunkX, chunkZ);
        if (report == null) return fail(source, "该区块没有调试农田，先执行 /cpor debug farm");
        var dimension = source.getLevel().dimension().location();
        var manager = FrozenRegionManager.get();
        boolean random = manager != null && manager.isRandomTickFrozen(dimension, chunkX, chunkZ);
        String examples = report.examples().isEmpty() ? "" : "；变化 " + String.join("，", report.examples());
        int minX = chunkX << 4;
        int minZ = chunkZ << 4;
        source.sendSuccess(() -> Component.literal("[CPOR] debug report chunk(" + chunkX + "," + chunkZ
                + ") x=" + minX + ".." + (minX + 14) + " z=" + minZ + ".." + (minZ + 14) + " y=" + report.y()
                + " random=" + random + " changed=" + report.changed() + "/" + report.planted()
                + (report.removedToAir() > 0 ? " (air=" + report.removedToAir() + ")" : "") + examples), false);
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        FrozenRegionManager manager = FrozenRegionManager.get();
        if (manager == null) return fail(source, "管理器尚未初始化");
        try {
            manager.reload();
            source.sendSuccess(() -> Component.literal("[CPOR] 配置已重新加载"), true);
            return 1;
        } catch (IOException | RuntimeException e) {
            ChunkProtectorMod.LOG.warn("[ChunkProtector] command reload failed", e);
            return fail(source, "重载失败，继续使用旧配置：" + safeMessage(e));
        }
    }

    private static int currentX(CommandSourceStack source) {
        return FrozenRegionManager.chunkOf((int) Math.floor(source.getPosition().x));
    }

    private static int currentZ(CommandSourceStack source) {
        return FrozenRegionManager.chunkOf((int) Math.floor(source.getPosition().z));
    }

    private static int currentY(CommandSourceStack source) {
        return (int) Math.floor(source.getPosition().y);
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal("[CPOR] " + message));
        return 0;
    }

    private static String safeMessage(Exception error) {
        if (error instanceof IllegalArgumentException) {
            String message = error.getMessage();
            if (message != null && !message.isBlank()) return message;
        }
        return "操作失败，请查看服务器日志";
    }
}
