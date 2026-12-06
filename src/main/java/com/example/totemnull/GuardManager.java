package com.example.totemnull;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public final class GuardManager {
    // --- Réglages ---
    public static final int MAX_GUARDS = 100;      // maximum de gardes par joueur
    public static final int PER_SUMMON = 10;       // gardes invoqués à chaque appui sur O
    public static final boolean REQUIRE_TOTEM = true; // false = marche sans tenir le totem

    enum Mode { PROTECT, FOLLOW, STAY, ATTACK_PLAYER, ATTACK_MOBS }

    record Guard(ServerLevel level, UUID id) {}

    static class Squad {
        final List<Guard> guards = new ArrayList<>();
        Mode mode = Mode.PROTECT;
        String targetName = null;
    }

    private static final Map<UUID, Squad> SQUADS = new HashMap<>();
    private static final Set<UUID> GUARD_IDS = new HashSet<>();
    private static final Set<UUID> LISTENING = new HashSet<>();

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(GuardManager::tick);

        // Après la touche I : le prochain message du chat devient l'ordre
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            if (LISTENING.remove(sender.getUUID())) {
                order(sender, message.decoratedContent().getString());
                return false; // le message n'apparaît pas dans le chat public
            }
            return true;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("totemnull")
                        .then(Commands.literal("summon").executes(ctx -> summon(ctx.getSource().getPlayerOrException())))
                        .then(Commands.literal("listen").executes(ctx -> listen(ctx.getSource().getPlayerOrException())))
                        .then(Commands.literal("dismiss").executes(ctx -> dismiss(ctx.getSource().getPlayerOrException())))
                        .then(Commands.literal("order").then(Commands.argument("text", StringArgumentType.greedyString())
                                .executes(ctx -> order(ctx.getSource().getPlayerOrException(),
                                        StringArgumentType.getString(ctx, "text")))))));
    }

    // ---------------- Messages ----------------
    private static void bar(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text), true);
    }

    private static void chat(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text));
    }

    private static boolean allowed(ServerPlayer p) {
        if (!REQUIRE_TOTEM) return true;
        if (p.getMainHandItem().is(ModItems.TOTEM) || p.getOffhandItem().is(ModItems.TOTEM)) return true;
        bar(p, "Tiens le Totem du Null en main !");
        return false;
    }

    // ---------------- O : invocation ----------------
    static int summon(ServerPlayer p) {
        if (!allowed(p)) return 0;
        Squad sq = SQUADS.computeIfAbsent(p.getUUID(), k -> new Squad());
        cleanup(sq);

        int room = MAX_GUARDS - sq.guards.size();
        if (room <= 0) {
            bar(p, "Limite atteinte : " + MAX_GUARDS + " gardes maximum");
            return 0;
        }
        int n = Math.min(PER_SUMMON, room);
        ServerLevel level = (ServerLevel) p.level();
        for (int i = 0; i < n; i++) spawnGuard(level, p, sq, i, n);
        bar(p, n + " gardes invoqués (" + sq.guards.size() + "/" + MAX_GUARDS + ")");
        return n;
    }

    private static void spawnGuard(ServerLevel level, ServerPlayer p, Squad sq, int i, int total) {
        Mob mob = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        if (mob == null) return;

        double a = Math.PI * 2 * i / total;
        double x = p.getX() + Math.cos(a) * 3, y = p.getY(), z = p.getZ() + Math.sin(a) * 3;
        BlockPos bp = BlockPos.containing(x, y, z);
        if (!level.getBlockState(bp).isAir() || !level.getBlockState(bp.above()).isAir()) {
            x = p.getX(); z = p.getZ(); // endroit bouché : on apparaît sur le joueur
        }
        mob.setPos(x, y, z);
        mob.setBaby(false);
        mob.setPersistenceRequired();
        mob.setCustomName(Component.literal("Garde du Null"));

        // Full netherite + arme (masse / épée / hache) + bouclier
        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
        mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
        mob.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
        mob.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
        ItemStack weapon = switch (i % 3) {
            case 0 -> new ItemStack(Items.MACE);
            case 1 -> new ItemStack(Items.NETHERITE_SWORD);
            default -> new ItemStack(Items.NETHERITE_AXE);
        };
        mob.setItemSlot(EquipmentSlot.MAINHAND, weapon);
        mob.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
            mob.setDropChance(s, 0.0f);
        }

        level.addFreshEntity(mob);
        sq.guards.add(new Guard(level, mob.getUUID()));
        GUARD_IDS.add(mob.getUUID());
    }

    // ---------------- I : donner un ordre ----------------
    static int listen(ServerPlayer p) {
        if (!allowed(p)) return 0;
        LISTENING.add(p.getUUID());
        bar(p, "Écris l'ordre dans le chat (T) : suis-moi, protège, attaque <joueur>, attaque les mobs, reste, renvoie");
        return 1;
    }

    static int order(ServerPlayer p, String raw) {
        Squad sq = SQUADS.get(p.getUUID());
        if (sq == null) { chat(p, "Tu n'as aucun garde. Appuie sur O pour en invoquer."); return 0; }
        cleanup(sq);
        if (sq.guards.isEmpty()) { chat(p, "Tu n'as aucun garde. Appuie sur O pour en invoquer."); return 0; }

        String s = raw.toLowerCase(Locale.ROOT).trim();
        MinecraftServer server = ((ServerLevel) p.level()).getServer();

        if (hasAny(s, "renvoi", "dismiss", "disparai", "supprime", "retire")) {
            return dismiss(p);
        }
        if (hasAny(s, "attaque", "attack", "tue ", "kill", "frappe")) {
            if (hasAny(s, "mob", "monstre", "zombie", "creeper", "squelette", "skeleton")) {
                sq.mode = Mode.ATTACK_MOBS;
                chat(p, "Ordre : les gardes attaquent les monstres.");
                return 1;
            }
            for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                if (other != p && s.contains(other.getName().getString().toLowerCase(Locale.ROOT))) {
                    sq.mode = Mode.ATTACK_PLAYER;
                    sq.targetName = other.getName().getString();
                    chat(p, "Ordre : les gardes attaquent " + sq.targetName + ".");
                    return 1;
                }
            }
            chat(p, "Joueur introuvable. Écris par ex. : attaque Steve  ou  attaque les mobs");
            return 0;
        }
        if (hasAny(s, "reste", "stay", "stop", "attends", "wait", "immobile")) {
            sq.mode = Mode.STAY;
            chat(p, "Ordre : les gardes restent sur place.");
            return 1;
        }
        if (hasAny(s, "suis", "suit", "follow", "viens", "come")) {
            sq.mode = Mode.FOLLOW;
            chat(p, "Ordre : les gardes te suivent.");
            return 1;
        }
        if (hasAny(s, "prot", "garde", "guard", "defend", "défend")) {
            sq.mode = Mode.PROTECT;
            chat(p, "Ordre : les gardes te protègent.");
            return 1;
        }
        chat(p, "Ordre non compris. Essaie : suis-moi / protège-moi / attaque <joueur> / attaque les mobs / reste / renvoie");
        return 0;
    }

    private static boolean hasAny(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    static int dismiss(ServerPlayer p) {
        Squad sq = SQUADS.remove(p.getUUID());
        if (sq == null) return 0;
        for (Guard g : sq.guards) {
            Entity e = g.level().getEntity(g.id());
            if (e != null) e.discard();
            GUARD_IDS.remove(g.id());
        }
        bar(p, "Gardes renvoyés");
        return 1;
    }

    // ---------------- IA des gardes ----------------
    private static void cleanup(Squad sq) {
        sq.guards.removeIf(g -> {
            Entity e = g.level().getEntity(g.id());
            boolean gone = e == null || !e.isAlive();
            if (gone) GUARD_IDS.remove(g.id());
            return gone;
        });
    }

    private static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        for (Map.Entry<UUID, Squad> entry : SQUADS.entrySet()) {
            Squad sq = entry.getValue();
            ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
            if (owner == null) continue;
            if (now % 20 == 0) cleanup(sq);
            for (Guard g : sq.guards) {
                Entity e = g.level().getEntity(g.id());
                if (e instanceof Mob mob && mob.isAlive()) control(server, owner, sq, mob, now);
            }
        }
    }

    private static void control(MinecraftServer server, ServerPlayer owner, Squad sq, Mob mob, int now) {
        // Jamais d'attaque contre son maître ni contre un autre garde
        LivingEntity cur = mob.getTarget();
        if (cur != null && (cur == owner || GUARD_IDS.contains(cur.getUUID()))) {
            mob.setTarget(null);
        }

        if (sq.mode == Mode.STAY) {
            mob.setTarget(null);
            mob.getNavigation().stop();
            return;
        }

        boolean sameLevel = mob.level() == owner.level();

        // Trop loin : on se téléporte près du maître
        if (sameLevel && mob.distanceTo(owner) > 40) {
            mob.setPos(owner.getX(), owner.getY(), owner.getZ());
            mob.getNavigation().stop();
        }

        if (sameLevel && (now + mob.getId()) % 5 == 0) {
            LivingEntity desired = null;
            ServerLevel level = (ServerLevel) mob.level();
            switch (sq.mode) {
                case PROTECT -> {
                    desired = valid(owner.getLastHurtByMob(), owner);
                    if (desired == null) desired = valid(owner.getLastHurtMob(), owner);
                    if (desired == null) desired = nearestMonster(level, owner.position(), 16);
                }
                case ATTACK_MOBS -> desired = nearestMonster(level, mob.position(), 32);
                case ATTACK_PLAYER -> {
                    ServerPlayer tp = sq.targetName == null ? null : server.getPlayerList().getPlayerByName(sq.targetName);
                    desired = valid(tp, owner);
                }
                case FOLLOW -> mob.setTarget(null);
                default -> { }
            }
            if (desired != null) mob.setTarget(desired);
        }

        // Sans cible : on suit le maître
        if (sameLevel && mob.getTarget() == null && (now + mob.getId()) % 10 == 0 && mob.distanceTo(owner) > 6) {
            mob.getNavigation().moveTo(owner, 1.1);
        }
    }

    private static LivingEntity valid(LivingEntity t, ServerPlayer owner) {
        if (t == null || !t.isAlive() || t == owner || GUARD_IDS.contains(t.getUUID())) return null;
        return t;
    }

    private static LivingEntity nearestMonster(ServerLevel level, Vec3 pos, double r) {
        AABB box = new AABB(pos.x - r, pos.y - r, pos.z - r, pos.x + r, pos.y + r, pos.z + r);
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Mob m : level.getEntitiesOfClass(Mob.class, box, e -> e.isAlive()
                && e.getType().getCategory() == MobCategory.MONSTER
                && !GUARD_IDS.contains(e.getUUID()))) {
            double d = m.position().distanceToSqr(pos);
            if (d < bestDist) { bestDist = d; best = m; }
        }
        return best;
    }
}
