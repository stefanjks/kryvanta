package net.kryvanta.survival.prof;

import io.papermc.paper.event.player.PlayerTradeEvent;
import net.kryvanta.survival.KSPlugin;
import net.kryvanta.survival.core.KS;
import net.kryvanta.survival.quest.QuestType;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.SmithItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * Игровые действия → опыт профессий и прогресс заданий.
 * Учитываются только природные блоки (см. PlacedBlocks) и мобы не из спавнеров.
 */
public final class GameplayListener implements Listener {
    private static final Set<Material> CROPS = EnumSet.of(Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS,
            Material.NETHER_WART, Material.COCOA, Material.TORCHFLOWER_CROP, Material.PITCHER_CROP);
    private static final Set<Material> SOFT_CROPS = EnumSet.of(Material.MELON, Material.PUMPKIN, Material.SUGAR_CANE, Material.CACTUS, Material.BAMBOO);
    private static final Set<Material> FISH = EnumSet.of(Material.COD, Material.SALMON, Material.TROPICAL_FISH, Material.PUFFERFISH);
    private static final Set<Material> TREASURE = EnumSet.of(Material.BOW, Material.ENCHANTED_BOOK, Material.FISHING_ROD, Material.NAME_TAG,
            Material.NAUTILUS_SHELL, Material.SADDLE);

    private final KSPlugin plugin;

    public GameplayListener(KSPlugin plugin) { this.plugin = plugin; }

    private long cfg(String path, long def) { return plugin.getConfig().getLong("professions.xp." + path, def); }

    private static String oreKey(Material m) {
        String n = m.name();
        if (n.startsWith("DEEPSLATE_")) n = n.substring("DEEPSLATE_".length());
        return n;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (p.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
        Block b = e.getBlock();
        Material m = b.getType();
        boolean natural = plugin.placed().wasNatural(b);
        if (plugin.dungeons().isDungeonWorld(b.getWorld())) return;
        if (m.name().endsWith("_ORE") || m == Material.ANCIENT_DEBRIS) {
            if (!natural) return;
            plugin.quests().progress(p, QuestType.MINE, m.name().equals(oreKey(m)) ? m.name() : m.name() + "|" + oreKey(m), 1);
            plugin.professions().addXp(p, Profession.MINER, cfg("miner." + oreKey(m), defaultOre(oreKey(m))));
            return;
        }
        if (CROPS.contains(m) && b.getBlockData() instanceof Ageable a && a.getAge() >= a.getMaximumAge()) {
            plugin.quests().progress(p, QuestType.HARVEST, m.name(), 1);
            plugin.professions().addXp(p, Profession.FARMER, cfg("farmer.harvest", 1));
            return;
        }
        if (SOFT_CROPS.contains(m) && natural) {
            plugin.quests().progress(p, QuestType.HARVEST, m.name(), 1);
            plugin.professions().addXp(p, Profession.FARMER, cfg("farmer.harvest", 1));
        }
    }

    private static long defaultOre(String key) {
        return switch (key) {
            case "COAL_ORE", "COPPER_ORE", "NETHER_QUARTZ_ORE", "NETHER_GOLD_ORE" -> 1;
            case "IRON_ORE", "REDSTONE_ORE" -> 2;
            case "GOLD_ORE", "LAPIS_ORE" -> 3;
            case "DIAMOND_ORE" -> 10;
            case "EMERALD_ORE" -> 12;
            case "ANCIENT_DEBRIS" -> 20;
            default -> 1;
        };
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent e) {
        Player p = e.getPlayer();
        Material m = e.getBlockState().getType();
        if (!(m.name().endsWith("_ORE") || m == Material.ANCIENT_DEBRIS)) return;
        if (!plugin.placed().wasNatural(e.getBlock())) return;
        if (plugin.dungeons().isDungeonWorld(e.getBlock().getWorld())) return;
        for (Item it : e.getItems()) {
            ItemStack st = it.getItemStack();
            plugin.quests().progress(p, QuestType.COLLECT, st.getType().name(), st.getAmount());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent e) {
        if (!(e.getBreeder() instanceof Player p)) return;
        plugin.quests().progress(p, QuestType.BREED, e.getEntityType().name(), 1);
        plugin.professions().addXp(p, Profession.FARMER, cfg("farmer.breed", 3));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(e.getCaught() instanceof Item item)) return;
        Player p = e.getPlayer();
        Material m = item.getItemStack().getType();
        if (FISH.contains(m)) {
            plugin.quests().progress(p, QuestType.FISH, m.name(), 1);
            plugin.professions().addXp(p, Profession.FISHER, cfg("fisher.fish", 4));
        } else if (TREASURE.contains(m)) {
            plugin.quests().progress(p, QuestType.FISH, "TREASURE", 1);
            plugin.professions().addXp(p, Profession.FISHER, cfg("fisher.treasure", 8));
        } else {
            plugin.professions().addXp(p, Profession.FISHER, cfg("fisher.junk", 1));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        ItemStack res = e.getRecipe().getResult();
        if (res.getType().isAir()) return;
        int times = 1;
        if (e.isShiftClick()) {
            times = Integer.MAX_VALUE;
            for (ItemStack in : e.getInventory().getMatrix()) {
                if (in != null && !in.getType().isAir()) times = Math.min(times, in.getAmount());
            }
            if (times == Integer.MAX_VALUE) times = 1;
        }
        int amount = times * res.getAmount();
        plugin.quests().progress(p, QuestType.CRAFT, res.getType().name(), amount);
        long xp = smithXp(res.getType());
        if (xp > 0) plugin.professions().addXp(p, Profession.SMITH, xp * times);
    }

    private long smithXp(Material m) {
        boolean gear = Tag.ITEMS_PICKAXES.isTagged(m) || Tag.ITEMS_AXES.isTagged(m) || Tag.ITEMS_SHOVELS.isTagged(m) || Tag.ITEMS_HOES.isTagged(m)
                || Tag.ITEMS_SWORDS.isTagged(m) || m.name().endsWith("_HELMET") || m.name().endsWith("_CHESTPLATE")
                || m.name().endsWith("_LEGGINGS") || m.name().endsWith("_BOOTS") || m == Material.SHIELD || m == Material.ANVIL;
        if (!gear) return 0;
        String n = m.name();
        if (n.startsWith("DIAMOND_")) return cfg("smith.diamond", 8);
        if (n.startsWith("IRON_") || m == Material.ANVIL || m == Material.SHIELD) return cfg("smith.iron", 4);
        if (n.startsWith("GOLDEN_")) return cfg("smith.gold", 3);
        if (n.startsWith("CHAINMAIL_")) return cfg("smith.iron", 4);
        return 0;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSmith(SmithItemEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        ItemStack res = e.getInventory().getResult();
        if (res == null || res.getType().isAir()) return;
        plugin.quests().progress(p, QuestType.CRAFT, res.getType().name(), 1);
        if (res.getType().name().startsWith("NETHERITE_")) plugin.professions().addXp(p, Profession.SMITH, cfg("smith.netherite", 25));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAnvil(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (!(e.getInventory() instanceof AnvilInventory) || e.getSlotType() != InventoryType.SlotType.RESULT) return;
        ItemStack res = e.getCurrentItem();
        if (res == null || res.getType().isAir()) return;
        // Опыт за наковальню засчитываем после клика, если предмет действительно забран
        KS.later(1, () -> {
            if (e.getInventory().getItem(2) == null || e.getInventory().getItem(2).getType().isAir())
                plugin.professions().addXp(p, Profession.SMITH, cfg("smith.anvil", 5));
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent e) {
        plugin.quests().progress(e.getEnchanter(), QuestType.ENCHANT, e.getItem().getType().name(), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(PlayerTradeEvent e) {
        Player p = e.getPlayer();
        plugin.quests().progress(p, QuestType.TRADE, e.getTrade().getResult().getType().name(), 1);
        plugin.professions().addXp(p, Profession.TRADER, cfg("trader.trade", 3));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.SPAWNER) {
            e.getEntity().getPersistentDataContainer().set(KS.key("spawner"), PersistentDataType.BYTE, (byte) 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent e) {
        LivingEntity ent = e.getEntity();
        Player killer = ent.getKiller();
        if (killer == null || ent instanceof Player) return;
        if (isSpawnerMob(ent)) return;
        boolean monster = ent instanceof org.bukkit.entity.Enemy;
        String key = ent.getType().name().toUpperCase(Locale.ROOT) + (monster ? "|MONSTER" : "");
        plugin.quests().progress(killer, QuestType.KILL, key, 1);
    }

    public static boolean isSpawnerMob(Entity e) {
        return e.getPersistentDataContainer().has(KS.key("spawner"), PersistentDataType.BYTE);
    }
}
