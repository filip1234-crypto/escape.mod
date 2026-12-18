package com.example.gorillaescape;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

import java.util.*;

public class GorillaGameManager {
    private static final int MAP_HALF_SIZE = 18; // Duza mapa: 37x37 blokow
    private static final String[] MAP_POOL = {"jungle", "snow", "ruins"};

    private ServerWorld world = null;
    private BlockPos origin = null; // Srodek podlogi areny
    private String currentMapName = "jungle";

    private boolean running = false;
    private String currentMode = "classic";
    private int roundTicks = 0;
    private int maxRoundTicks = 20 * 90; // 90 sekund
    private int hudTick = 0;

    private final Random random = new Random();
    private final Set<UUID> participants = new LinkedHashSet<>();
    private final Set<UUID> monsters = new LinkedHashSet<>();
    private final Set<UUID> runners = new LinkedHashSet<>();
    private final Map<UUID, Integer> points = new HashMap<>();
    private final Map<UUID, String> cosmetics = new HashMap<>();
    private final Map<UUID, Set<String>> friends = new HashMap<>();
    private final Map<UUID, ItemStack[]> savedArmor = new HashMap<>();

    public void buildRandomMap(ServerWorld targetWorld, BlockPos playerPos, ServerPlayerEntity actor) {
        String picked = MAP_POOL[random.nextInt(MAP_POOL.length)];
        buildSpecificMap(targetWorld, playerPos, picked, actor);
    }

    public void buildSpecificMap(ServerWorld targetWorld, BlockPos playerPos, String mapName, ServerPlayerEntity actor) {
        stopRound(targetWorld.getServer(), false);

        String normalized = mapName.toLowerCase(Locale.ROOT);
        if (!Arrays.asList(MAP_POOL).contains(normalized)) {
            normalized = MAP_POOL[random.nextInt(MAP_POOL.length)];
        }
        this.currentMapName = normalized;
        this.world = targetWorld;
        this.origin = new BlockPos(playerPos.getX(), playerPos.getY() - 1, playerPos.getZ());

        BlockState floorA;
        BlockState floorB;
        BlockState pillar;
        BlockState accent;

        if ("snow".equals(currentMapName)) {
            floorA = Blocks.SNOW_BLOCK.getDefaultState();
            floorB = Blocks.PACKED_ICE.getDefaultState();
            pillar = Blocks.SPRUCE_LOG.getDefaultState();
            accent = Blocks.LANTERN.getDefaultState();
        } else if ("ruins".equals(currentMapName)) {
            floorA = Blocks.MOSSY_STONE_BRICKS.getDefaultState();
            floorB = Blocks.CRACKED_STONE_BRICKS.getDefaultState();
            pillar = Blocks.CHISELED_STONE_BRICKS.getDefaultState();
            accent = Blocks.SOUL_LANTERN.getDefaultState();
        } else {
            floorA = Blocks.MOSS_BLOCK.getDefaultState();
            floorB = Blocks.JUNGLE_PLANKS.getDefaultState();
            pillar = Blocks.JUNGLE_LOG.getDefaultState();
            accent = Blocks.GLOWSTONE.getDefaultState();
        }

        // Wyczysc przestrzen i zbuduj duza arene 37x37 ze scianami oraz przeszkodami
        for (int dx = -MAP_HALF_SIZE - 2; dx <= MAP_HALF_SIZE + 2; dx++) {
            for (int dz = -MAP_HALF_SIZE - 2; dz <= MAP_HALF_SIZE + 2; dz++) {
                boolean inside = Math.abs(dx) <= MAP_HALF_SIZE && Math.abs(dz) <= MAP_HALF_SIZE;
                boolean border = Math.abs(dx) == MAP_HALF_SIZE + 1 || Math.abs(dz) == MAP_HALF_SIZE + 1;

                for (int dy = -2; dy <= 10; dy++) {
                    BlockPos p = origin.add(dx, dy, dz);
                    if (dy == -1 && inside) {
                        BlockState tile = ((Math.abs(dx) + Math.abs(dz)) % 2 == 0) ? floorA : floorB;
                        targetWorld.setBlockState(p, tile);
                    } else if (border && dy >= 0 && dy <= 5) {
                        targetWorld.setBlockState(p, dy == 5 ? accent : pillar);
                    } else {
                        targetWorld.setBlockState(p, Blocks.AIR.getDefaultState());
                    }
                }
            }
        }

        // Przeszkody, wieze i kryjowki na duzej mapie (bez zasłaniania środka)
        int[][] towers = {{-10, -10}, {10, -10}, {-10, 10}, {10, 10}, {-12, 0}, {12, 0}, {0, -12}, {0, 12}};
        for (int[] t : towers) {
            int tx = t[0];
            int tz = t[1];
            targetWorld.setBlockState(origin.add(tx, 0, tz), pillar);
            targetWorld.setBlockState(origin.add(tx, 1, tz), pillar);
            targetWorld.setBlockState(origin.add(tx, 2, tz), accent);
            // Podwyzszony stopien do ucieczki
            targetWorld.setBlockState(origin.add(tx + 1, 0, tz), floorB);
        }

        // Podesty w srodkowej strefie
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) == 2 && Math.abs(dz) == 2) {
                    targetWorld.setBlockState(origin.add(dx, 1, dz), floorB);
                }
            }
        }

        // Postaw od razu tablice informacyjna na brzegu areny
        placeBoard(targetWorld, origin.add(0, 1, -MAP_HALF_SIZE + 1));

        actor.sendMessage(Text.literal("🗺 Wylosowano i zbudowano dużą mapę: ")
                .formatted(Formatting.GREEN, Formatting.BOLD)
                .append(Text.literal(currentMapName.toUpperCase(Locale.ROOT)).formatted(Formatting.AQUA, Formatting.BOLD))
                .append(Text.literal(" (37x37)").formatted(Formatting.GRAY)), false);
    }

    public void startRound(MinecraftServer server, String mode, ServerPlayerEntity initiator) {
        if (world == null || origin == null) {
            buildRandomMap(initiator.getServerWorld(), initiator.getBlockPos(), initiator);
        }
        stopRound(server, false);

        String m = mode.toLowerCase(Locale.ROOT);
        if (!Arrays.asList("classic", "infection", "blitz").contains(m)) {
            m = "classic";
        }
        this.currentMode = m;
        this.running = true;
        this.roundTicks = 0;
        this.maxRoundTicks = "blitz".equals(m) ? 20 * 50 : 20 * 90;

        participants.clear();
        monsters.clear();
        runners.clear();

        // Zbierz graczy z pobliza (w tym znajomych)
        for (ServerPlayerEntity p : world.getPlayers()) {
            if (p.getBlockPos().isWithinDistance(origin.up(), 60.0)) {
                participants.add(p.getUuid());
                points.putIfAbsent(p.getUuid(), 0);
            }
        }
        if (participants.isEmpty()) {
            participants.add(initiator.getUuid());
            points.putIfAbsent(initiator.getUuid(), 0);
        }

        // Losuj potwora (malpe)
        List<UUID> list = new ArrayList<>(participants);
        Collections.shuffle(list, random);
        UUID chosenMonster = list.get(0);
        monsters.add(chosenMonster);
        for (int i = 1; i < list.size(); i++) {
            runners.add(list.get(i));
        }

        // Rozstaw graczy i nadaj role ("malpa bez rak" / uciekinier)
        int idx = 0;
        for (UUID uuid : participants) {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(uuid);
            if (p == null) continue;
            double angle = (idx * 2.0 * Math.PI) / Math.max(1, participants.size());
            int sx = origin.getX() + (int) Math.round(Math.cos(angle) * 8.0);
            int sz = origin.getZ() + (int) Math.round(Math.sin(angle) * 8.0);
            p.teleport(world, sx + 0.5, origin.getY() + 1.0, sz + 0.5, 0.0f, 0.0f);
            idx++;

            if (monsters.contains(uuid)) {
                applyMonkeyNoArmsState(p);
                p.sendMessage(Text.literal("🐒 JESTEŚ POTWOREM (MAŁPĄ BEZ RĄK)! Łap uciekinierów!")
                        .formatted(Formatting.RED, Formatting.BOLD), false);
            } else {
                clearMonsterState(p);
                applyCosmetic(p);
                p.sendMessage(Text.literal("🏃 UCIEKAJ! Potworem został gracz: ")
                        .formatted(Formatting.YELLOW, Formatting.BOLD)
                        .append(Text.literal(getNameByUuid(server, chosenMonster)).formatted(Formatting.RED, Formatting.BOLD)), false);
            }
            p.playSoundToPlayer(SoundEvents.ENTITY_EVOKER_PREPARE_WOLOLO, SoundCategory.PLAYERS, 1.0f, 1.0f);
        }

        broadcast(Text.literal("▶ Start trybu [" + currentMode.toUpperCase(Locale.ROOT) + "] na mapie " + currentMapName.toUpperCase(Locale.ROOT) + "! Potwór: " + getNameByUuid(server, chosenMonster))
                .formatted(Formatting.GOLD, Formatting.BOLD));
    }

    public void stopRound(MinecraftServer server, boolean announce) {
        if (running && announce) {
            broadcast(Text.literal("■ Runda została zakończona.").formatted(Formatting.RED));
        }
        running = false;
        if (server != null) {
            for (UUID uuid : participants) {
                ServerPlayerEntity p = server.getPlayerManager().getPlayer(uuid);
                if (p != null) {
                    clearMonsterState(p);
                    applyCosmetic(p);
                }
            }
        }
        monsters.clear();
        runners.clear();
    }

    public void tick(MinecraftServer server) {
        if (!running || world == null || origin == null) return;
        roundTicks++;

        // Utrzymuj "malpe bez rak" (brak mieczy/narzedzi w lapie, szybkie skoki, lekki efekt potwora)
        for (UUID mId : monsters) {
            ServerPlayerEntity m = server.getPlayerManager().getPlayer(mId);
            if (m == null || m.getServerWorld() != world) continue;
            m.getInventory().selectedSlot = 8; // pusty slot bez broni
            m.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 40, 1, false, false));
            m.addStatusEffect(new StatusEffectInstance(StatusEffects.JUMP_BOOST, 40, 1, false, false));

            // Sprawdzanie zlapania uciekinierow w zasiegu 2.2 kratki
            Iterator<UUID> it = runners.iterator();
            while (it.hasNext()) {
                UUID rId = it.next();
                ServerPlayerEntity r = server.getPlayerManager().getPlayer(rId);
                if (r == null || r.getServerWorld() != world) {
                    it.remove();
                    continue;
                }
                if (m.squaredDistanceTo(r) <= 4.8) {
                    points.put(mId, points.getOrDefault(mId, 0) + 25);
                    m.playSoundToPlayer(SoundEvents.ENTITY_PLAYER_ATTACK_STRONG, SoundCategory.PLAYERS, 1.0f, 1.2f);
                    r.playSoundToPlayer(SoundEvents.ENTITY_PLAYER_HURT, SoundCategory.PLAYERS, 1.0f, 0.9f);

                    if ("infection".equals(currentMode)) {
                        it.remove();
                        monsters.add(rId);
                        applyMonkeyNoArmsState(r);
                        broadcast(Text.literal("🐒 " + r.getName().getString() + " został zarażony i też jest małpą bez rąk!")
                                .formatted(Formatting.RED));
                    } else {
                        it.remove();
                        r.teleport(world, origin.getX() + 0.5, origin.getY() + 1.0, origin.getZ() + 0.5, 0.0f, 0.0f);
                        r.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, 40, 0, false, false));
                        broadcast(Text.literal("✖ " + m.getName().getString() + " złapał gracza " + r.getName().getString() + "!")
                                .formatted(Formatting.GOLD));
                    }
                }
            }
        }

        // Punkty za przetrwanie co 5 sekund
        if (roundTicks % 100 == 0) {
            for (UUID rId : runners) {
                ServerPlayerEntity r = server.getPlayerManager().getPlayer(rId);
                if (r != null) {
                    points.put(rId, points.getOrDefault(rId, 0) + 10);
                }
            }
        }

        // Odswiezanie paska HUD nad ekwipunkiem
        hudTick++;
        if (hudTick >= 10) {
            hudTick = 0;
            int secLeft = Math.max(0, (maxRoundTicks - roundTicks) / 20);
            for (UUID uuid : participants) {
                ServerPlayerEntity p = server.getPlayerManager().getPlayer(uuid);
                if (p == null) continue;
                String roleLabel = monsters.contains(uuid) ? "MAŁPA BEZ RĄK" : "UCIEKINIER";
                int pts = points.getOrDefault(uuid, 0);
                p.sendMessage(Text.literal("Mapa: " + currentMapName.toUpperCase(Locale.ROOT)
                        + " | Rola: " + roleLabel
                        + " | Uciekinierzy: " + runners.size()
                        + " | Czas: " + secLeft + "s"
                        + " | Punkty: " + pts).formatted(Formatting.AQUA), true);
            }
        }

        if (roundTicks >= maxRoundTicks || runners.isEmpty()) {
            finishRound(server);
        }
    }

    private void finishRound(MinecraftServer server) {
        running = false;
        if (runners.isEmpty()) {
            for (UUID mId : monsters) {
                points.put(mId, points.getOrDefault(mId, 0) + 40);
            }
            broadcast(Text.literal("🏆 KONIEC RUNDY! Małpy wygrały!")
                    .formatted(Formatting.RED, Formatting.BOLD));
        } else {
            for (UUID rId : runners) {
                points.put(rId, points.getOrDefault(rId, 0) + 35);
            }
            broadcast(Text.literal("🏆 KONIEC RUNDY! Uciekinierzy przetrwali (" + runners.size() + ")!")
                    .formatted(Formatting.GREEN, Formatting.BOLD));
        }

        for (UUID uuid : participants) {
            ServerPlayerEntity p = server.getPlayerManager().getPlayer(uuid);
            if (p != null) {
                clearMonsterState(p);
                applyCosmetic(p);
            }
        }
        monsters.clear();
        runners.clear();
    }

    private void applyMonkeyNoArmsState(ServerPlayerEntity player) {
        if (!savedArmor.containsKey(player.getUuid())) {
            savedArmor.put(player.getUuid(), new ItemStack[]{
                    player.getEquippedStack(EquipmentSlot.HEAD).copy(),
                    player.getEquippedStack(EquipmentSlot.CHEST).copy(),
                    player.getEquippedStack(EquipmentSlot.LEGS).copy(),
                    player.getEquippedStack(EquipmentSlot.FEET).copy()
            });
        }
        // Bez rek / bez trzymanych przedmiotow + brazowy "małpi" hełm/glowa i brak zbroi na rekach
        player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, ItemStack.EMPTY);
        player.setStackInHand(net.minecraft.util.Hand.OFF_HAND, ItemStack.EMPTY);
        ItemStack monkeyHead = new ItemStack(Items.BROWN_CONCRETE);
        monkeyHead.set(net.minecraft.component.DataComponentTypes.CUSTOM_NAME, Text.literal("Łeb Małpy").formatted(Formatting.GOLD));
        player.equipStack(EquipmentSlot.HEAD, monkeyHead);
        player.equipStack(EquipmentSlot.CHEST, ItemStack.EMPTY);
        player.equipStack(EquipmentSlot.LEGS, ItemStack.EMPTY);
        player.equipStack(EquipmentSlot.FEET, ItemStack.EMPTY);
        player.setCustomName(Text.literal("🐒 " + player.getName().getString()).formatted(Formatting.RED));
        player.setCustomNameVisible(true);
    }

    private void clearMonsterState(ServerPlayerEntity player) {
        player.removeStatusEffect(StatusEffects.SPEED);
        player.removeStatusEffect(StatusEffects.JUMP_BOOST);
        player.removeStatusEffect(StatusEffects.BLINDNESS);
        ItemStack[] prev = savedArmor.remove(player.getUuid());
        if (prev != null) {
            player.equipStack(EquipmentSlot.HEAD, prev[0]);
            player.equipStack(EquipmentSlot.CHEST, prev[1]);
            player.equipStack(EquipmentSlot.LEGS, prev[2]);
            player.equipStack(EquipmentSlot.FEET, prev[3]);
        }
        player.setCustomName(null);
        player.setCustomNameVisible(false);
    }

    public void setCosmetic(ServerPlayerEntity player, String style) {
        String s = style.toLowerCase(Locale.ROOT);
        cosmetics.put(player.getUuid(), s);
        if (!monsters.contains(player.getUuid())) {
            applyCosmetic(player);
        }
        player.sendMessage(Text.literal("✨ Ustawiono dekorację skina: ")
                .formatted(Formatting.LIGHT_PURPLE)
                .append(Text.literal(s).formatted(Formatting.GOLD, Formatting.BOLD)), false);
    }

    private void applyCosmetic(ServerPlayerEntity player) {
        String style = cosmetics.getOrDefault(player.getUuid(), "none");
        ItemStack hat = ItemStack.EMPTY;
        switch (style) {
            case "crown" -> {
                hat = new ItemStack(Items.GOLDEN_HELMET);
                hat.set(net.minecraft.component.DataComponentTypes.CUSTOM_NAME, Text.literal("Korona").formatted(Formatting.GOLD));
            }
            case "santa" -> {
                hat = new ItemStack(Items.RED_WOOL);
                hat.set(net.minecraft.component.DataComponentTypes.CUSTOM_NAME, Text.literal("Czapka Mikołaja").formatted(Formatting.RED));
            }
            case "horns" -> {
                hat = new ItemStack(Items.BONE_BLOCK);
                hat.set(net.minecraft.component.DataComponentTypes.CUSTOM_NAME, Text.literal("Rogi").formatted(Formatting.WHITE));
            }
            case "halo" -> {
                hat = new ItemStack(Items.GLOWSTONE);
                hat.set(net.minecraft.component.DataComponentTypes.CUSTOM_NAME, Text.literal("Aura").formatted(Formatting.YELLOW));
            }
            default -> hat = ItemStack.EMPTY;
        }
        player.equipStack(EquipmentSlot.HEAD, hat);
    }

    public void addFriend(ServerPlayerEntity player, String friendNick) {
        friends.computeIfAbsent(player.getUuid(), k -> new LinkedHashSet<>()).add(friendNick);
        player.sendMessage(Text.literal("👥 Dodano znajomego: ")
                .formatted(Formatting.GREEN)
                .append(Text.literal(friendNick).formatted(Formatting.AQUA, Formatting.BOLD)), false);
    }

    public void listFriends(ServerPlayerEntity player) {
        Set<String> list = friends.getOrDefault(player.getUuid(), Collections.emptySet());
        if (list.isEmpty()) {
            player.sendMessage(Text.literal("👥 Brak znajomych na liście. Użyj: /gorilla friend add <nick>").formatted(Formatting.GRAY), false);
            return;
        }
        player.sendMessage(Text.literal("👥 Twoi znajomi: " + String.join(", ", list)).formatted(Formatting.AQUA), false);
    }

    public void placeBoard(ServerWorld targetWorld, BlockPos pos) {
        // Tablica z blokow kwarcu i tabliczek/latarni informacyjnych
        for (int x = -2; x <= 2; x++) {
            for (int y = 0; y <= 2; y++) {
                BlockState b = (y == 2) ? Blocks.SEA_LANTERN.getDefaultState() : Blocks.SMOOTH_QUARTZ.getDefaultState();
                targetWorld.setBlockState(pos.add(x, y, 0), b);
            }
        }
        // TOP graczy na czacie przy postawieniu tablicy
        List<Map.Entry<UUID, Integer>> sorted = new ArrayList<>(points.entrySet());
        sorted.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        for (ServerPlayerEntity p : targetWorld.getPlayers()) {
            if (p.getBlockPos().isWithinDistance(pos, 40.0)) {
                p.sendMessage(Text.literal("=== TABLICA WYNIKÓW (Mapa: " + currentMapName.toUpperCase(Locale.ROOT) + ") ===").formatted(Formatting.GOLD, Formatting.BOLD), false);
                int rank = 1;
                for (Map.Entry<UUID, Integer> entry : sorted) {
                    if (rank > 5) break;
                    ServerPlayerEntity sp = targetWorld.getServer() != null ? targetWorld.getServer().getPlayerManager().getPlayer(entry.getKey()) : null;
                    String nick = sp != null ? sp.getName().getString() : entry.getKey().toString().substring(0, 8);
                    p.sendMessage(Text.literal("#" + rank + " " + nick + " — " + entry.getValue() + " pkt").formatted(Formatting.YELLOW), false);
                    rank++;
                }
            }
        }
    }

    private String getNameByUuid(MinecraftServer server, UUID uuid) {
        ServerPlayerEntity p = server.getPlayerManager().getPlayer(uuid);
        return p != null ? p.getName().getString() : "Gracz";
    }

    private void broadcast(Text text) {
        if (world == null || origin == null) return;
        for (ServerPlayerEntity p : world.getPlayers()) {
            if (p.getBlockPos().isWithinDistance(origin.up(), 60.0)) {
                p.sendMessage(text, false);
            }
        }
    }
}
