package mod.afterlife;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Озёра, бледные деревья, урон от серой воды и пустота без мобов. */
public final class Otherworld {
    public static void tick(MinecraftServer server, Set<String> done, int ticks) {
        for (ServerLevel level : server.getAllLevels()) {
            if (!level.dimension().identifier().toString().equals("afterlife:otherworld")) continue;
            for (ServerPlayer p : level.players()) {
                decorateAround(level, p, done);
                if (ticks % 20 == 0 && p.isAlive() && level.getBlockState(p.blockPosition()).is(Gray.WATER)) {
                    p.hurtServer(level, level.damageSources().magic(), 1.0F);
                }
            }
            List<Entity> mobs = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e instanceof Mob) mobs.add(e);
            }
            mobs.forEach(Entity::discard);
        }
    }

    private static void decorateAround(ServerLevel level, ServerPlayer p, Set<String> done) {
        int px = p.blockPosition().getX() >> 4, pz = p.blockPosition().getZ() >> 4;
        int budget = 4; // не больше четырёх чанков за тик
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                int cx = px + dx, cz = pz + dz;
                String key = cx + "," + cz;
                if (done.contains(key) || !level.hasChunk(cx, cz)) continue;
                decorate(level, cx, cz);
                done.add(key);
                if (--budget == 0) return;
            }
        }
    }

    private static void decorate(ServerLevel level, int cx, int cz) {
        Random random = new Random(level.getSeed() ^ (cx * 341873128712L + cz * 132897987541L));
        int x = cx << 4, z = cz << 4;
        int roll = random.nextInt(20);
        boolean isLake = roll <= 1;
        hills(level, x, z);
        if (isLake) lake(level, x + 7, z + 7, 3 + random.nextInt(4));
        else if (roll == 2 || roll == 3) {
            int trees = 3 + random.nextInt(3);
            for (int i = 0; i < trees; i++) tree(level, x + 3 + random.nextInt(10), z + 3 + random.nextInt(10), random);
        }
    }

    /** Пологие холмы высотой до 4 блоков; у точки появления ровно. */
    private static int heightAt(int x, int z) {
        if (x * x + z * z < 100) return 0;
        double wave = Math.sin(x / 13.0) + Math.sin(z / 17.0) + Math.sin((x + z) / 23.0)
                + Math.sin((x - z) / 9.0) * 0.5;
        return Math.max(0, Math.min(4, (int) Math.round(wave * 1.6)));
    }

    private static void hills(ServerLevel level, int startX, int startZ) {
        for (int x = startX; x < startX + 16; x++) {
            for (int z = startZ; z < startZ + 16; z++) {
                int height = heightAt(x, z);
                for (int y = 0; y < height; y++) set(level, x, y, z, Gray.DIRT.defaultBlockState());
            }
        }
    }

    // Под холмами земля ровная: верхний блок на высоте -1
    private static void lake(ServerLevel level, int x, int z, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                for (int y = -2; y <= -1; y++) set(level, x + dx, y, z + dz, Gray.WATER.defaultBlockState());
                // убираем холм над озером
                for (int y = 0; y <= 4; y++) set(level, x + dx, y, z + dz, Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static void tree(ServerLevel level, int x, int z, Random random) {
        int base = heightAt(x, z);
        int height = base + 5 + random.nextInt(3);
        BlockState leaves = Blocks.PALE_OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int y = height - 2; y <= height; y++) {
                    if (Math.abs(dx) + Math.abs(dz) + (y == height ? 1 : 0) <= 3) set(level, x + dx, y, z + dz, leaves);
                }
            }
        }
        for (int y = base; y < height; y++) set(level, x, y, z, Blocks.PALE_OAK_LOG.defaultBlockState());
    }

    private static void set(ServerLevel level, int x, int y, int z, BlockState state) {
        level.setBlock(new BlockPos(x, y, z), state, 2);
    }
}
