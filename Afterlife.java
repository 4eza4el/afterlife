package mod.afterlife;

import java.nio.file.Path;
import java.util.*;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;

public class Afterlife implements ModInitializer {
    private static final String OTHER = "afterlife:otherworld";
    private Store.Config config;
    private Store.State state;
    private Path stateFile;
    private int ticks;

    public static boolean inOtherworld(Entity e) {
        return e.level().dimension().identifier().toString().equals(OTHER);
    }

    @Override
    public void onInitialize() {
        Gray.register();
        Path configFile = FabricLoader.getInstance().getConfigDir().resolve("afterlife.json");
        config = Store.load(configFile, Store.Config.class, new Store.Config());
        Store.save(configFile, config);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            stateFile = server.getWorldPath(LevelResource.ROOT).resolve("afterlife.json");
            state = Store.load(stateFile, Store.State.class, new Store.State());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> save());

        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer player)) return true;
            MinecraftServer server = player.level().getServer();
            if (config.onlyHardcore && !server.isHardcore()) return true;
            Store.Soul soul = state.souls.get(player.getUUID());
            if (soul == null) firstDeath(server, player);
            else if (inOtherworld(player)) {
                heal(player);
                rise(server, player, "zombie");
            } else {
                heal(player);
                // Перенос мог не сработать в прошлый раз: пробуем снова
                if (soul.mode == Store.Mode.OTHERWORLD) sendToOtherworld(server, player);
            }
            return false;
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof TamableAnimal pet && pet.getOwnerReference() != null) {
                Store.Pet saved = new Store.Pet();
                saved.type = BuiltInRegistries.ENTITY_TYPE.getKey(pet.getType()).toString();
                saved.name = pet.hasCustomName() ? pet.getCustomName().getString() : null;
                state.pets.computeIfAbsent(pet.getOwnerReference().getUUID(), k -> new ArrayList<>()).add(saved);
                save();
            }
            // Оболочку убили: душа уходит обратно в потусторонний мир
            state.souls.forEach((id, soul) -> {
                if (entity.getUUID().equals(soul.mob)) {
                    ServerPlayer p = entity.level().getServer().getPlayerList().getPlayer(id);
                    soul.mode = Store.Mode.OTHERWORLD;
                    soul.mob = null;
                    if (p != null) sendToOtherworld(entity.level().getServer(), p);
                }
            });
        });

        UseEntityCallback.EVENT.register((user, level, hand, target, hit) -> {
            if (level.isClientSide() || !(user instanceof ServerPlayer helper)) return InteractionResult.PASS;
            ItemStack stack = helper.getItemInHand(hand);
            String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            for (var entry : state.souls.entrySet()) {
                Store.Soul soul = entry.getValue();
                ServerPlayer dead = helper.level().getServer().getPlayerList().getPlayer(entry.getKey());
                if (dead == null || dead == helper) continue;
                boolean cured = false;
                if (soul.mode == Store.Mode.UNDEAD && target.getUUID().equals(soul.mob)
                        && target instanceof LivingEntity mob) {
                    Store.Cure cure = config.cures.get(soul.mobType);
                    cured = cure != null && item.equals(cure.item) && mob.getActiveEffects().stream()
                            .anyMatch(e -> e.getEffect().getRegisteredName().equals(cure.effect));
                } else if (soul.mode == Store.Mode.STATUE && target.getUUID().equals(soul.statue)) {
                    cured = item.equals(config.statueReviveItem);
                }
                if (cured) {
                    stack.shrink(1);
                    revive(helper.level().getServer(), dead, target);
                    return InteractionResult.SUCCESS;
                }
            }
            return InteractionResult.PASS;
        });

        ServerTickEvents.END_SERVER_TICK.register(this::tick);

        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> {
            var rise = Commands.literal("rise");
            for (String type : List.of("zombie", "skeleton", "creeper")) {
                rise.then(Commands.literal(type).executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    Store.Soul soul = state.souls.get(p.getUUID());
                    if (soul == null || !inOtherworld(p)) return 0;
                    rise(ctx.getSource().getServer(), p, type);
                    return 1;
                }));
            }
            var pet = Commands.literal("pet").executes(ctx -> {
                ServerPlayer p = ctx.getSource().getPlayerOrException();
                List<Store.Pet> list = state.pets.getOrDefault(p.getUUID(), List.of());
                ItemStack stack = p.getMainHandItem();
                if (list.isEmpty() || !BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()
                        .equals(config.statueReviveItem)) {
                    p.sendSystemMessage(Component.literal("Нужен погибший питомец и тотем в руке"));
                    return 0;
                }
                Store.Pet saved = list.remove(list.size() - 1);
                UUID id = UUID.randomUUID();
                String name = saved.name == null ? "" : ",CustomName:'" + saved.name.replace("\\", "\\\\").replace("'", "\\'") + "'";
                run(ctx.getSource().getServer(), "execute at " + p.getScoreboardName() + " run summon "
                        + saved.type + " ~ ~ ~ {UUID:" + ints(id) + name + "}");
                if (p.level().getEntity(id) instanceof TamableAnimal animal) {
                    animal.tame(p);
                    stack.shrink(1);
                } else list.add(saved);
                save();
                return 1;
            });
            dispatcher.register(Commands.literal("afterlife").then(rise).then(pet));
        });
    }

    private void firstDeath(MinecraftServer server, ServerPlayer p) {
        p.getInventory().dropAll();
        run(server, "execute in " + dim(p) + " run summon minecraft:item " + p.getX() + " " + p.getY() + " " + p.getZ()
                + " {Item:{id:\"minecraft:player_head\",count:1,components:{\"minecraft:profile\":{name:\""
                + p.getScoreboardName() + "\",id:" + ints(p.getUUID()) + "}}}}");
        Store.Soul soul = new Store.Soul();
        soul.diedAt = server.overworld().getGameTime();
        state.souls.put(p.getUUID(), soul);
        heal(p);
        sendToOtherworld(server, p);
        p.sendSystemMessage(Component.literal("Ты умер. /afterlife rise zombie|skeleton|creeper, чтобы вернуться нежитью"));
        save();
    }

    private void sendToOtherworld(MinecraftServer server, ServerPlayer p) {
        p.setCamera(p);
        p.setGameMode(GameType.SURVIVAL);
        // Земля там ровная, поверхность на высоте 0
        run(server, "execute in " + OTHER + " run tp " + p.getScoreboardName() + " 0.5 0 0.5");
        if (!inOtherworld(p)) {
            p.sendSystemMessage(Component.literal("Afterlife: перенос не удался, пришли разработчику logs/latest.log"));
        }
    }

    private void rise(MinecraftServer server, ServerPlayer p, String type) {
        Store.Soul soul = state.souls.get(p.getUUID());
        ServerLevel world = server.overworld();
        var spawn = world.getRespawnData().pos();
        p.getInventory().dropAll();
        p.setGameMode(GameType.SPECTATOR);
        run(server, "execute in minecraft:overworld run tp " + p.getScoreboardName() + " "
                + spawn.getX() + " " + spawn.getY() + " " + spawn.getZ());
        soul.mode = Store.Mode.UNDEAD;
        soul.mobType = type;
        soul.mob = UUID.randomUUID();
        soul.dim = "minecraft:overworld";
        soul.x = spawn.getX(); soul.y = spawn.getY(); soul.z = spawn.getZ();
        // Шлем, чтобы оболочка не сгорела на солнце
        run(server, "execute in minecraft:overworld run summon minecraft:" + type + " " + soul.x + " " + soul.y + " " + soul.z
                + " {UUID:" + ints(soul.mob) + ",PersistenceRequired:1b,CustomName:'" + p.getScoreboardName()
                + "',equipment:{head:{id:\"minecraft:leather_helmet\",count:1}},drop_chances:{head:0.0f}}");
        save();
    }

    private void revive(MinecraftServer server, ServerPlayer p, Entity shell) {
        String where = dim(shell) + " run tp " + p.getScoreboardName() + " " + shell.getX() + " " + shell.getY() + " " + shell.getZ();
        state.souls.remove(p.getUUID());
        p.setCamera(p);
        p.setGameMode(GameType.SURVIVAL);
        run(server, "execute in " + where);
        shell.discard();
        heal(p);
        save();
    }

    private void tick(MinecraftServer server) {
        ticks++;
        Otherworld.tick(server, state.decorated, ticks);
        if (ticks % 10 != 0) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Store.Soul soul = state.souls.get(p.getUUID());
            if (soul == null) continue;
            if (soul.mode == Store.Mode.UNDEAD) followShell(server, p, soul);
            else if (soul.mode == Store.Mode.STATUE) stayAtStatue(server, p, soul);
            else lookForStatue(server, p, soul);
        }
    }

    private void followShell(MinecraftServer server, ServerPlayer p, Store.Soul soul) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity mob = level.getEntity(soul.mob);
            if (mob == null) continue;
            soul.dim = dim(mob);
            soul.x = mob.getX(); soul.y = mob.getY(); soul.z = mob.getZ();
            if (p.getCamera() != mob) {
                run(server, "execute in " + soul.dim + " run tp " + p.getScoreboardName() + " " + soul.x + " " + soul.y + " " + soul.z);
                p.setCamera(mob);
            }
            return;
        }
        // Чанк выгружен: переносим игрока к последнему месту оболочки, чтобы загрузить его
        run(server, "execute in " + soul.dim + " run tp " + p.getScoreboardName() + " " + soul.x + " " + soul.y + " " + soul.z);
    }

    private void lookForStatue(MinecraftServer server, ServerPlayer dead, Store.Soul soul) {
        if (server.overworld().getGameTime() - soul.diedAt > config.statueMinutes * 1200L) return;
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (other == dead || state.souls.containsKey(other.getUUID())) continue;
            for (ArmorStand stand : other.level().getEntitiesOfClass(ArmorStand.class,
                    other.getBoundingBox().inflate(8))) {
                var profile = stand.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.PROFILE);
                if (profile == null || !dead.getUUID().equals(profile.partialProfile().id())) continue;
                soul.mode = Store.Mode.STATUE;
                soul.statue = stand.getUUID();
                soul.dim = dim(stand);
                soul.x = stand.getX(); soul.y = stand.getY(); soul.z = stand.getZ();
                dead.setGameMode(GameType.SPECTATOR);
                run(server, "execute in " + soul.dim + " run tp " + dead.getScoreboardName() + " " + soul.x + " " + soul.y + " " + soul.z);
                save();
                return;
            }
        }
    }

    private void stayAtStatue(MinecraftServer server, ServerPlayer p, Store.Soul soul) {
        p.setCamera(p);
        boolean near = dim(p).equals(soul.dim) && p.distanceToSqr(soul.x, soul.y, soul.z) <= (double) config.statueRadius * config.statueRadius;
        if (!near) {
            run(server, "execute in " + soul.dim + " run tp " + p.getScoreboardName() + " " + soul.x + " " + soul.y + " " + soul.z);
        } else if (p.level().getEntity(soul.statue) == null) {
            // Статую сломали
            soul.mode = Store.Mode.OTHERWORLD;
            soul.statue = null;
            soul.diedAt = 0;
            sendToOtherworld(server, p);
            save();
        }
    }

    private static void heal(ServerPlayer p) {
        p.removeAllEffects();
        p.clearFire();
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);
        p.fallDistance = 0;
    }

    private static String dim(Entity e) {
        return e.level().dimension().identifier().toString();
    }

    private static String ints(UUID id) {
        long a = id.getMostSignificantBits(), b = id.getLeastSignificantBits();
        return "[I;" + (int) (a >> 32) + "," + (int) a + "," + (int) (b >> 32) + "," + (int) b + "]";
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private void save() {
        if (state != null) Store.save(stateFile, state);
    }
}
