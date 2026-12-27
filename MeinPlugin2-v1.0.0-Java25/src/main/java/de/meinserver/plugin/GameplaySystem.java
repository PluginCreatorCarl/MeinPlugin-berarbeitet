package de.meinserver.plugin;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Door;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

@SuppressWarnings("deprecation")
public class GameplaySystem implements CommandExecutor, TabCompleter, Listener {

    private static final long AFK_THRESHOLD_MS = 5L * 60L * 1000L;
    private static final long DAILY_COOLDOWN_MS = 24L * 60L * 60L * 1000L;
    private static final long TPA_EXPIRE_MS = 60L * 1000L;
    private static final long ELEVATOR_COOLDOWN_MS = 400L;
    private static final int MAX_ELEVATOR_DISTANCE = 64;
    private static final double DEFAULT_BALANCE = 1000.0;

    private static final int[] TRADE_P1_SLOTS = {0, 1, 2, 3, 9, 10, 11, 12, 18, 19, 20, 21};
    private static final int[] TRADE_P2_SLOTS = {5, 6, 7, 8, 14, 15, 16, 17, 23, 24, 25, 26};
    private static final int[] TRADE_DIVIDER_SLOTS = {4, 13, 22, 31};
    private static final int TRADE_P1_READY_SLOT = 27;
    private static final int TRADE_P2_READY_SLOT = 35;

    private final JavaPlugin plugin;
    private final RankSystem rankSystem;
    private final ClaimAndPerksSystem claimSystem;
    private final File dataFile;
    private final Random random = new Random();

    private final Map<UUID, Map<String, Location>> homes = new HashMap<>();
    private final Map<UUID, Long> playtimeSeconds = new ConcurrentHashMap<>();
    private final Map<UUID, Long> dailyCooldowns = new HashMap<>();
    private final Map<UUID, Double> balances = new HashMap<>();

    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();
    private final Set<UUID> afkPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> elevatorCooldowns = new ConcurrentHashMap<>();

    private final Map<UUID, UUID> tradeRequests = new HashMap<>();
    private final Map<UUID, Long> tradeRequestTimes = new HashMap<>();
    private final Map<UUID, TradeSession> activeTrades = new HashMap<>();

    private final Map<UUID, UUID> tpaRequests = new HashMap<>();
    private final Map<UUID, Long> tpaRequestTimes = new HashMap<>();

    private final Map<UUID, ArmorStand> sitSeats = new HashMap<>();
    private final List<ShopItem> shopItems = new ArrayList<>();

    private BukkitTask mainTask;

    private static class TradeSession {
        final UUID p1;
        final UUID p2;
        final Inventory inventory;
        boolean p1Ready = false;
        boolean p2Ready = false;
        boolean countingDown = false;
        boolean completed = false;
        boolean closing = false;
        BukkitTask countdownTask;

        TradeSession(UUID p1, UUID p2, Inventory inventory) {
            this.p1 = p1;
            this.p2 = p2;
            this.inventory = inventory;
        }
    }

    private static class ShopItem {
        final Material material;
        final String name;
        final int amount;
        final double buyPrice;
        final double sellPrice;

        ShopItem(Material material, String name, int amount, double buyPrice, double sellPrice) {
            this.material = material;
            this.name = name;
            this.amount = amount;
            this.buyPrice = buyPrice;
            this.sellPrice = sellPrice;
        }
    }

    public GameplaySystem(JavaPlugin plugin, RankSystem rankSystem, ClaimAndPerksSystem claimSystem) {
        this.plugin = plugin;
        this.rankSystem = rankSystem;
        this.claimSystem = claimSystem;
        this.dataFile = new File(plugin.getDataFolder(), "gameplay.yml");
        initShopItems();
    }

    private void initShopItems() {
        shopItems.clear();
        shopItems.add(new ShopItem(Material.OAK_LOG, "&6Eichenholz", 16, 40, 20));
        shopItems.add(new ShopItem(Material.COBBLESTONE, "&7Bruchstein", 32, 30, 10));
        shopItems.add(new ShopItem(Material.IRON_INGOT, "&fEisenbarren", 8, 120, 60));
        shopItems.add(new ShopItem(Material.GOLD_INGOT, "&eGoldbarren", 8, 180, 90));
        shopItems.add(new ShopItem(Material.DIAMOND, "&bDiamant", 1, 250, 125));
        shopItems.add(new ShopItem(Material.EMERALD, "&aSmaragd", 4, 200, 100));
        shopItems.add(new ShopItem(Material.NETHERITE_SCRAP, "&5Netheriteschrott", 1, 800, 400));
        shopItems.add(new ShopItem(Material.COOKED_BEEF, "&6Gebratenes Steak", 16, 60, 25));
        shopItems.add(new ShopItem(Material.GOLDEN_APPLE, "&eGoldener Apfel", 2, 300, 120));
        shopItems.add(new ShopItem(Material.EXPERIENCE_BOTTLE, "&aXP-Flasche", 16, 220, 90));
        shopItems.add(new ShopItem(Material.TORCH, "&eFackel", 32, 25, 8));
        shopItems.add(new ShopItem(Material.ENDER_PEARL, "&3Enderperle", 4, 150, 60));
    }

    private String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    public void load() {
        if (!plugin.getDataFolder().exists()) {
            plugin.getDataFolder().mkdirs();
        }
        homes.clear();
        playtimeSeconds.clear();
        dailyCooldowns.clear();
        balances.clear();

        if (dataFile.exists()) {
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(dataFile);

            ConfigurationSection homesSec = cfg.getConfigurationSection("homes");
            if (homesSec != null) {
                for (String uuidStr : homesSec.getKeys(false)) {
                    try {
                        UUID uuid = UUID.fromString(uuidStr);
                        ConfigurationSection playerHomes = homesSec.getConfigurationSection(uuidStr);
                        if (playerHomes == null) continue;
                        Map<String, Location> map = new HashMap<>();
                        for (String homeName : playerHomes.getKeys(false)) {
                            ConfigurationSection h = playerHomes.getConfigurationSection(homeName);
                            if (h == null) continue;
                            String worldName = h.getString("world", "");
                            World world = Bukkit.getWorld(worldName);
                            if (world == null) continue;
                            double x = h.getDouble("x");
                            double y = h.getDouble("y");
                            double z = h.getDouble("z");
                            float yaw = (float) h.getDouble("yaw");
                            float pitch = (float) h.getDouble("pitch");
                            map.put(homeName.toLowerCase(Locale.ROOT), new Location(world, x, y, z, yaw, pitch));
                        }
                        homes.put(uuid, map);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }

            ConfigurationSection ptSec = cfg.getConfigurationSection("playtime");
            if (ptSec != null) {
                for (String uuidStr : ptSec.getKeys(false)) {
                    try {
                        playtimeSeconds.put(UUID.fromString(uuidStr), ptSec.getLong(uuidStr, 0L));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }

            ConfigurationSection dailySec = cfg.getConfigurationSection("daily");
            if (dailySec != null) {
                for (String uuidStr : dailySec.getKeys(false)) {
                    try {
                        dailyCooldowns.put(UUID.fromString(uuidStr), dailySec.getLong(uuidStr, 0L));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }

            ConfigurationSection balSec = cfg.getConfigurationSection("balances");
            if (balSec != null) {
                for (String uuidStr : balSec.getKeys(false)) {
                    try {
                        balances.put(UUID.fromString(uuidStr), balSec.getDouble(uuidStr, DEFAULT_BALANCE));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        }

        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            lastActivity.put(p.getUniqueId(), now);
            playtimeSeconds.putIfAbsent(p.getUniqueId(), 0L);
            balances.putIfAbsent(p.getUniqueId(), DEFAULT_BALANCE);
        }

        startMainTask();
    }

    public void save() {
        YamlConfiguration cfg = new YamlConfiguration();

        for (Map.Entry<UUID, Map<String, Location>> entry : homes.entrySet()) {
            String base = "homes." + entry.getKey();
            for (Map.Entry<String, Location> hEntry : entry.getValue().entrySet()) {
                Location loc = hEntry.getValue();
                if (loc == null || loc.getWorld() == null) continue;
                String path = base + "." + hEntry.getKey();
                cfg.set(path + ".world", loc.getWorld().getName());
                cfg.set(path + ".x", loc.getX());
                cfg.set(path + ".y", loc.getY());
                cfg.set(path + ".z", loc.getZ());
                cfg.set(path + ".yaw", loc.getYaw());
                cfg.set(path + ".pitch", loc.getPitch());
            }
        }

        for (Map.Entry<UUID, Long> entry : playtimeSeconds.entrySet()) {
            cfg.set("playtime." + entry.getKey(), entry.getValue());
        }

        for (Map.Entry<UUID, Long> entry : dailyCooldowns.entrySet()) {
            cfg.set("daily." + entry.getKey(), entry.getValue());
        }

        for (Map.Entry<UUID, Double> entry : balances.entrySet()) {
            cfg.set("balances." + entry.getKey(), entry.getValue());
        }

        try {
            cfg.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Fehler beim Speichern von gameplay.yml", e);
        }
    }

    public void shutdown() {
        if (mainTask != null) {
            mainTask.cancel();
            mainTask = null;
        }
        for (TradeSession session : new HashSet<>(activeTrades.values())) {
            cancelTrade(session, "&cHandel abgebrochen (Server wird beendet).");
        }
        for (UUID uuid : new ArrayList<>(sitSeats.keySet())) {
            removeSeat(uuid);
        }
        save();
    }

    private void startMainTask() {
        if (mainTask != null) {
            mainTask.cancel();
        }
        mainTask = new BukkitRunnable() {
            @Override
            public void run() {
                long now = System.currentTimeMillis();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    UUID uuid = p.getUniqueId();
                    playtimeSeconds.merge(uuid, 1L, Long::sum);

                    long last = lastActivity.getOrDefault(uuid, now);
                    if (!afkPlayers.contains(uuid) && (now - last) >= AFK_THRESHOLD_MS) {
                        afkPlayers.add(uuid);
                        p.sendMessage(color("&7Du bist nun als &eAFK &7markiert (5 Minuten inaktiv)."));
                        Bukkit.broadcastMessage(color("&8* &7" + p.getName() + " ist jetzt &eAFK&7."));
                        updateAfkDisplay(p, true);
                    }
                }
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    private void markActive(Player player) {
        if (player == null) return;
        UUID uuid = player.getUniqueId();
        lastActivity.put(uuid, System.currentTimeMillis());
        if (afkPlayers.remove(uuid)) {
            player.sendMessage(color("&7Du bist nicht mehr &eAFK&7."));
            Bukkit.broadcastMessage(color("&8* &7" + player.getName() + " ist nicht mehr &eAFK&7."));
            updateAfkDisplay(player, false);
        }
    }

    private void updateAfkDisplay(Player player, boolean afk) {
        if (afk) {
            player.setPlayerListName(color("&8[AFK] &7" + player.getName()));
        } else {
            rankSystem.applyDisplay(player);
        }
    }

    public long getPlaytimeSeconds(UUID uuid) {
        return playtimeSeconds.getOrDefault(uuid, 0L);
    }

    public int getActiveTradeCount() {
        return new HashSet<>(activeTrades.values()).size();
    }

    public boolean isAfk(UUID uuid) {
        return afkPlayers.contains(uuid);
    }

    public double getBalance(UUID uuid) {
        return balances.getOrDefault(uuid, DEFAULT_BALANCE);
    }

    public void setBalance(UUID uuid, double amount) {
        balances.put(uuid, Math.max(0.0, amount));
    }

    public void openShopGui(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, color("&8» &6Server-Shop"));
        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, " ", Collections.emptyList());
        for (int i = 0; i < inv.getSize(); i++) {
            inv.setItem(i, filler);
        }

        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23};
        for (int i = 0; i < shopItems.size() && i < slots.length; i++) {
            ShopItem s = shopItems.get(i);
            List<String> lore = Arrays.asList(
                    color("&7Menge: &e" + s.amount + "x"),
                    color("&aLinksklick: &fKaufen fuer &e" + formatMoney(s.buyPrice)),
                    color("&cRechtsklick: &fVerkaufen fuer &e" + formatMoney(s.sellPrice))
            );
            ItemStack item = createItem(s.material, s.name, lore);
            item.setAmount(Math.min(s.amount, s.material.getMaxStackSize()));
            inv.setItem(slots[i], item);
        }

        ItemStack info = createItem(Material.GOLD_INGOT, "&6Dein Kontostand", List.of(
                color("&e" + formatMoney(getBalance(player.getUniqueId()))),
                color("&7Nutze Linksklick zum Kaufen"),
                color("&7und Rechtsklick zum Verkaufen.")
        ));
        inv.setItem(4, info);

        player.openInventory(inv);
    }

    private String formatMoney(double amount) {
        return String.format(Locale.GERMANY, "%.2f $", amount);
    }

    private String formatDuration(long totalSeconds) {
        long days = totalSeconds / 86400;
        long hours = (totalSeconds % 86400) / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append("d ");
        if (hours > 0 || days > 0) sb.append(hours).append("h ");
        sb.append(minutes).append("m ").append(seconds).append("s");
        return sb.toString();
    }

    private ItemStack createItem(Material mat, String name, List<String> lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(color(name));
            if (lore != null && !lore.isEmpty()) {
                meta.setLore(lore);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage(color("&cDieser Befehl ist nur fuer Spieler verfuegbar."));
            return true;
        }
        markActive(p);
        String cmd = command.getName().toLowerCase(Locale.ROOT);

        switch (cmd) {
            case "trade" -> handleTradeCommand(p, args);
            case "belohnung" -> handleDailyReward(p);
            case "sit" -> handleSit(p);
            case "sethome" -> handleSetHome(p, args);
            case "home" -> handleHome(p, args);
            case "tpa" -> handleTpa(p, args);
            case "tpaccept" -> handleTpAccept(p, args);
            case "shop" -> openShopGui(p);
            case "spielzeit" -> handlePlaytime(p, args);
            case "geld" -> p.sendMessage(color("&6Dein Kontostand: &e" + formatMoney(getBalance(p.getUniqueId()))));
            case "pay" -> handlePay(p, args);
            default -> p.sendMessage(color("&cUnbekannter Befehl."));
        }
        return true;
    }

    private void handleTradeCommand(Player p, String[] args) {
        if (args.length < 1) {
            p.sendMessage(color("&cVerwendung: &e/trade <Spieler> &coder &e/trade accept"));
            return;
        }
        if (activeTrades.containsKey(p.getUniqueId())) {
            p.sendMessage(color("&cDu befindest dich bereits in einem Handel."));
            return;
        }

        if (args[0].equalsIgnoreCase("accept")) {
            UUID requesterId = tradeRequests.remove(p.getUniqueId());
            Long reqTime = tradeRequestTimes.remove(p.getUniqueId());
            if (requesterId == null || reqTime == null || (System.currentTimeMillis() - reqTime) > TPA_EXPIRE_MS) {
                p.sendMessage(color("&cDu hast keine gueltige Handelsanfrage."));
                return;
            }
            Player requester = Bukkit.getPlayer(requesterId);
            if (requester == null || !requester.isOnline()) {
                p.sendMessage(color("&cDer Spieler ist nicht mehr online."));
                return;
            }
            if (activeTrades.containsKey(requesterId)) {
                p.sendMessage(color("&c" + requester.getName() + " handelt bereits."));
                return;
            }
            openTradeGui(requester, p);
            return;
        }

        if (args[0].equalsIgnoreCase("decline")) {
            UUID requesterId = tradeRequests.remove(p.getUniqueId());
            tradeRequestTimes.remove(p.getUniqueId());
            if (requesterId != null) {
                Player requester = Bukkit.getPlayer(requesterId);
                if (requester != null) {
                    requester.sendMessage(color("&c" + p.getName() + " hat deine Handelsanfrage abgelehnt."));
                }
            }
            p.sendMessage(color("&7Handelsanfrage abgelehnt."));
            return;
        }

        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !target.isOnline()) {
            p.sendMessage(color("&cSpieler &e" + args[0] + " &cist nicht online."));
            return;
        }
        if (target.getUniqueId().equals(p.getUniqueId())) {
            p.sendMessage(color("&cDu kannst nicht mit dir selbst handeln."));
            return;
        }
        if (activeTrades.containsKey(target.getUniqueId())) {
            p.sendMessage(color("&c" + target.getName() + " befindet sich bereits in einem Handel."));
            return;
        }

        tradeRequests.put(target.getUniqueId(), p.getUniqueId());
        tradeRequestTimes.put(target.getUniqueId(), System.currentTimeMillis());
        p.sendMessage(color("&aHandelsanfrage an &e" + target.getName() + " &agesendet (60 Sek. gueltig)."));

        target.sendMessage(color("&e" + p.getName() + " &7moechte mit dir handeln!"));
        TextComponent acceptBtn = new TextComponent(color("&a&l[Annehmen]"));
        acceptBtn.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/trade accept"));
        TextComponent spacer = new TextComponent(" ");
        TextComponent declineBtn = new TextComponent(color("&c&l[Ablehnen]"));
        declineBtn.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/trade decline"));
        target.spigot().sendMessage(acceptBtn, spacer, declineBtn);
    }

    private void openTradeGui(Player p1, Player p2) {
        Inventory inv = Bukkit.createInventory(null, 36, color("&8Handel: &e" + p1.getName() + " &7& &e" + p2.getName()));
        TradeSession session = new TradeSession(p1.getUniqueId(), p2.getUniqueId(), inv);
        updateTradeDecor(session, -1);

        activeTrades.put(p1.getUniqueId(), session);
        activeTrades.put(p2.getUniqueId(), session);
        p1.openInventory(inv);
        p2.openInventory(inv);
    }

    private void updateTradeDecor(TradeSession session, int countdown) {
        Inventory inv = session.inventory;
        Material divMat = countdown > 0 ? Material.LIME_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE;
        String divName = countdown > 0 ? "&aHandel in &l" + countdown + " &aSek." : "&8|";
        ItemStack divider = createItem(divMat, divName, Collections.emptyList());
        if (countdown > 0) {
            divider.setAmount(Math.max(1, countdown));
        }
        for (int slot : TRADE_DIVIDER_SLOTS) {
            inv.setItem(slot, divider);
        }

        ItemStack filler = createItem(Material.BLACK_STAINED_GLASS_PANE, " ", Collections.emptyList());
        for (int slot : new int[]{28, 29, 30, 32, 33, 34}) {
            inv.setItem(slot, filler);
        }

        Player p1 = Bukkit.getPlayer(session.p1);
        Player p2 = Bukkit.getPlayer(session.p2);
        String p1Name = p1 != null ? p1.getName() : "Spieler 1";
        String p2Name = p2 != null ? p2.getName() : "Spieler 2";

        inv.setItem(TRADE_P1_READY_SLOT, createItem(
                session.p1Ready ? Material.LIME_WOOL : Material.RED_WOOL,
                session.p1Ready ? "&a" + p1Name + ": BEREIT" : "&c" + p1Name + ": NICHT BEREIT",
                List.of(color("&7Klicke, um bereit zu sein."))
        ));
        inv.setItem(TRADE_P2_READY_SLOT, createItem(
                session.p2Ready ? Material.LIME_WOOL : Material.RED_WOOL,
                session.p2Ready ? "&a" + p2Name + ": BEREIT" : "&c" + p2Name + ": NICHT BEREIT",
                List.of(color("&7Klicke, um bereit zu sein."))
        ));
    }

    private void startTradeCountdown(TradeSession session) {
        if (session.countingDown) return;
        session.countingDown = true;
        session.countdownTask = new BukkitRunnable() {
            int seconds = 5;

            @Override
            public void run() {
                Player p1 = Bukkit.getPlayer(session.p1);
                Player p2 = Bukkit.getPlayer(session.p2);
                if (p1 == null || p2 == null || !p1.isOnline() || !p2.isOnline()) {
                    cancelTrade(session, "&cHandel abgebrochen (Spieler hat den Server verlassen).");
                    cancel();
                    return;
                }
                if (seconds <= 0) {
                    cancel();
                    completeTrade(session);
                    return;
                }
                updateTradeDecor(session, seconds);
                p1.playSound(p1.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.2f);
                p2.playSound(p2.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1.2f);
                p1.sendMessage(color("&eHandel wird abgeschlossen in &6" + seconds + " &eSekunden..."));
                p2.sendMessage(color("&eHandel wird abgeschlossen in &6" + seconds + " &eSekunden..."));
                seconds--;
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    private void completeTrade(TradeSession session) {
        if (session.completed || session.closing) return;
        session.completed = true;
        session.closing = true;
        session.countingDown = false;
        if (session.countdownTask != null) {
            session.countdownTask.cancel();
            session.countdownTask = null;
        }

        activeTrades.remove(session.p1);
        activeTrades.remove(session.p2);

        Player p1 = Bukkit.getPlayer(session.p1);
        Player p2 = Bukkit.getPlayer(session.p2);

        List<ItemStack> p1Items = collectSlots(session.inventory, TRADE_P1_SLOTS);
        List<ItemStack> p2Items = collectSlots(session.inventory, TRADE_P2_SLOTS);

        if (p1 != null && p2 != null) {
            giveItems(p1, p2Items);
            giveItems(p2, p1Items);
            p1.closeInventory();
            p2.closeInventory();
            p1.playSound(p1.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.1f);
            p2.playSound(p2.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.1f);
            p1.sendMessage(color("&aHandel mit &e" + p2.getName() + " &aerfolgreich abgeschlossen!"));
            p2.sendMessage(color("&aHandel mit &e" + p1.getName() + " &aerfolgreich abgeschlossen!"));
        } else {
            if (p1 != null) {
                giveItems(p1, p1Items);
                p1.closeInventory();
            }
            if (p2 != null) {
                giveItems(p2, p2Items);
                p2.closeInventory();
            }
        }
    }

    private void cancelTrade(TradeSession session, String reason) {
        if (session.completed || session.closing) return;
        session.closing = true;
        session.countingDown = false;
        if (session.countdownTask != null) {
            session.countdownTask.cancel();
            session.countdownTask = null;
        }

        activeTrades.remove(session.p1);
        activeTrades.remove(session.p2);

        List<ItemStack> p1Items = collectSlots(session.inventory, TRADE_P1_SLOTS);
        List<ItemStack> p2Items = collectSlots(session.inventory, TRADE_P2_SLOTS);

        Player p1 = Bukkit.getPlayer(session.p1);
        Player p2 = Bukkit.getPlayer(session.p2);
        if (p1 != null) {
            giveItems(p1, p1Items);
            if (p1.getOpenInventory().getTopInventory().equals(session.inventory)) {
                p1.closeInventory();
            }
            p1.sendMessage(color(reason));
        }
        if (p2 != null) {
            giveItems(p2, p2Items);
            if (p2.getOpenInventory().getTopInventory().equals(session.inventory)) {
                p2.closeInventory();
            }
            p2.sendMessage(color(reason));
        }
    }

    private List<ItemStack> collectSlots(Inventory inv, int[] slots) {
        List<ItemStack> items = new ArrayList<>();
        for (int slot : slots) {
            ItemStack item = inv.getItem(slot);
            if (item != null && item.getType() != Material.AIR) {
                items.add(item.clone());
                inv.setItem(slot, null);
            }
        }
        return items;
    }

    private void giveItems(Player player, List<ItemStack> items) {
        for (ItemStack item : items) {
            Map<Integer, ItemStack> left = player.getInventory().addItem(item);
            for (ItemStack drop : left.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }
    }

    private boolean containsSlot(int[] slots, int target) {
        for (int s : slots) {
            if (s == target) return true;
        }
        return false;
    }

    private void handleDailyReward(Player p) {
        UUID uuid = p.getUniqueId();
        long now = System.currentTimeMillis();
        long last = dailyCooldowns.getOrDefault(uuid, 0L);
        if (now - last < DAILY_COOLDOWN_MS) {
            long remaining = DAILY_COOLDOWN_MS - (now - last);
            long hours = remaining / 3600000L;
            long minutes = (remaining % 3600000L) / 60000L;
            p.sendMessage(color("&cDu musst noch &e" + hours + " Std. " + minutes + " Min. &cbis zur naechsten Belohnung warten!"));
            return;
        }
        dailyCooldowns.put(uuid, now);
        save();

        double roll = random.nextDouble() * 100.0;
        String rewardName;
        if (roll < 1.0) {
            giveItems(p, List.of(new ItemStack(Material.NETHERITE_INGOT, 1)));
            rewardName = "&51x Netherite-Barren";
        } else if (roll < 5.0) {
            giveItems(p, List.of(new ItemStack(Material.DIAMOND, 5)));
            rewardName = "&b5x Diamant";
        } else if (roll < 15.0) {
            giveItems(p, List.of(new ItemStack(Material.EXPERIENCE_BOTTLE, 32)));
            rewardName = "&a32x XP-Flasche";
        } else if (roll < 35.0) {
            giveItems(p, List.of(new ItemStack(Material.IRON_INGOT, 8)));
            rewardName = "&f8x Eisenbarren";
        } else if (roll < 70.0) {
            double cash = 500.0;
            setBalance(uuid, getBalance(uuid) + cash);
            rewardName = "&e" + formatMoney(cash);
        } else {
            giveItems(p, List.of(new ItemStack(Material.COOKED_BEEF, 16)));
            rewardName = "&616x Gebratenes Steak";
        }

        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        p.sendMessage(color("&aTaegliche Belohnung erhalten: " + rewardName + "&a!"));
    }

    private void handleSit(Player p) {
        UUID uuid = p.getUniqueId();
        if (sitSeats.containsKey(uuid)) {
            removeSeat(uuid);
            p.sendMessage(color("&7Du bist wieder aufgestanden."));
            return;
        }
        if (!p.isOnGround()) {
            p.sendMessage(color("&cDu musst auf dem Boden stehen, um dich hinzusetzen."));
            return;
        }
        Location seatLoc = p.getLocation().clone().subtract(0, 0.25, 0);
        ArmorStand stand = (ArmorStand) p.getWorld().spawnEntity(seatLoc, EntityType.ARMOR_STAND);
        stand.setVisible(false);
        stand.setGravity(false);
        stand.setInvulnerable(true);
        stand.setSmall(true);
        stand.setMarker(true);
        stand.setSilent(true);
        stand.addPassenger(p);
        sitSeats.put(uuid, stand);
        p.sendMessage(color("&aDu sitzt nun. Schleiche zum Aufstehen."));
    }

    private void removeSeat(UUID uuid) {
        ArmorStand stand = sitSeats.remove(uuid);
        if (stand != null && !stand.isDead()) {
            stand.eject();
            stand.remove();
        }
    }

    private void handleSetHome(Player p, String[] args) {
        if (args.length < 1) {
            p.sendMessage(color("&cVerwendung: &e/sethome <Name>"));
            return;
        }
        String name = args[0].toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_-]{1,20}")) {
            p.sendMessage(color("&cUngueltiger Home-Name (nur Buchstaben, Zahlen, _ und -)."));
            return;
        }
        UUID uuid = p.getUniqueId();
        Map<String, Location> playerHomes = homes.computeIfAbsent(uuid, k -> new HashMap<>());
        int limit = rankSystem.getHomeLimit(uuid);
        if (!playerHomes.containsKey(name) && playerHomes.size() >= limit) {
            p.sendMessage(color("&cDu hast dein Home-Limit erreicht (&e" + limit + "&c)."));
            return;
        }
        playerHomes.put(name, p.getLocation().clone());
        save();
        p.sendMessage(color("&aHome &e" + name + " &awurde gesetzt (&7" + playerHomes.size() + "/" + limit + "&a)."));
    }

    private void handleHome(Player p, String[] args) {
        Map<String, Location> playerHomes = homes.getOrDefault(p.getUniqueId(), Collections.emptyMap());
        if (playerHomes.isEmpty()) {
            p.sendMessage(color("&cDu hast noch keine Homes gesetzt. Nutze &e/sethome <Name>&c."));
            return;
        }
        if (args.length < 1) {
            p.sendMessage(color("&6Deine Homes: &e" + String.join("&7, &e", playerHomes.keySet())));
            return;
        }
        String name = args[0].toLowerCase(Locale.ROOT);
        Location loc = playerHomes.get(name);
        if (loc == null || loc.getWorld() == null) {
            p.sendMessage(color("&cDas Home &e" + name + " &cexistiert nicht."));
            return;
        }
        claimSystem.recordBackLocation(p, p.getLocation());
        p.teleport(loc);
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
        p.sendMessage(color("&aDu wurdest zu deinem Home &e" + name + " &ateleportiert."));
    }

    private void handleTpa(Player p, String[] args) {
        if (args.length < 1) {
            p.sendMessage(color("&cVerwendung: &e/tpa <Spieler>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !target.isOnline()) {
            p.sendMessage(color("&cSpieler &e" + args[0] + " &cist nicht online."));
            return;
        }
        if (target.getUniqueId().equals(p.getUniqueId())) {
            p.sendMessage(color("&cDu kannst dir selbst keine TPA-Anfrage senden."));
            return;
        }
        tpaRequests.put(target.getUniqueId(), p.getUniqueId());
        tpaRequestTimes.put(target.getUniqueId(), System.currentTimeMillis());
        p.sendMessage(color("&aTPA-Anfrage an &e" + target.getName() + " &agesendet (60 Sek. gueltig)."));

        target.sendMessage(color("&e" + p.getName() + " &7moechte sich zu dir teleportieren."));
        TextComponent acceptBtn = new TextComponent(color("&a&l[Annehmen]"));
        acceptBtn.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/tpaccept"));
        target.spigot().sendMessage(acceptBtn);
    }

    private void handleTpAccept(Player p, String[] args) {
        UUID requesterId = tpaRequests.remove(p.getUniqueId());
        Long reqTime = tpaRequestTimes.remove(p.getUniqueId());
        if (requesterId == null || reqTime == null || (System.currentTimeMillis() - reqTime) > TPA_EXPIRE_MS) {
            p.sendMessage(color("&cDu hast keine gueltige TPA-Anfrage."));
            return;
        }
        Player requester = Bukkit.getPlayer(requesterId);
        if (requester == null || !requester.isOnline()) {
            p.sendMessage(color("&cDer Spieler ist nicht mehr online."));
            return;
        }
        claimSystem.recordBackLocation(requester, requester.getLocation());
        requester.teleport(p.getLocation());
        requester.playSound(requester.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
        requester.sendMessage(color("&aDu wurdest zu &e" + p.getName() + " &ateleportiert."));
        p.sendMessage(color("&aTPA-Anfrage von &e" + requester.getName() + " &aangenommen."));
    }

    private void handlePlaytime(Player p, String[] args) {
        Player target = p;
        if (args.length >= 1) {
            Player found = Bukkit.getPlayerExact(args[0]);
            if (found == null) {
                p.sendMessage(color("&cSpieler &e" + args[0] + " &cist nicht online."));
                return;
            }
            target = found;
        }
        long secs = getPlaytimeSeconds(target.getUniqueId());
        p.sendMessage(color("&6Spielzeit von &e" + target.getName() + "&6: &a" + formatDuration(secs)));
    }

    private void handlePay(Player p, String[] args) {
        if (args.length < 2) {
            p.sendMessage(color("&cVerwendung: &e/pay <Spieler> <Betrag>"));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !target.isOnline()) {
            p.sendMessage(color("&cSpieler &e" + args[0] + " &cist nicht online."));
            return;
        }
        double amount;
        try {
            amount = Double.parseDouble(args[1].replace(',', '.'));
        } catch (NumberFormatException e) {
            p.sendMessage(color("&cUngueltiger Betrag."));
            return;
        }
        if (amount <= 0) {
            p.sendMessage(color("&cDer Betrag muss groesser als 0 sein."));
            return;
        }
        double bal = getBalance(p.getUniqueId());
        if (bal < amount) {
            p.sendMessage(color("&cNicht genug Geld! Kontostand: &e" + formatMoney(bal)));
            return;
        }
        setBalance(p.getUniqueId(), bal - amount);
        setBalance(target.getUniqueId(), getBalance(target.getUniqueId()) + amount);
        p.sendMessage(color("&aDu hast &e" + formatMoney(amount) + " &aan &e" + target.getName() + " &auberwiesen."));
        target.sendMessage(color("&aDu hast &e" + formatMoney(amount) + " &avon &e" + p.getName() + " &aerhalten."));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        String prefix = args.length > 0 ? args[args.length - 1].toLowerCase(Locale.ROOT) : "";
        List<String> result = new ArrayList<>();

        if (args.length == 1) {
            switch (cmd) {
                case "trade" -> {
                    result.add("accept");
                    result.add("decline");
                    for (Player pl : Bukkit.getOnlinePlayers()) {
                        if (!pl.getName().equals(sender.getName())) result.add(pl.getName());
                    }
                }
                case "tpa", "spielzeit", "pay" -> {
                    for (Player pl : Bukkit.getOnlinePlayers()) result.add(pl.getName());
                }
                case "home" -> {
                    if (sender instanceof Player p) {
                        result.addAll(homes.getOrDefault(p.getUniqueId(), Collections.emptyMap()).keySet());
                    }
                }
                default -> {
                }
            }
        } else if (args.length == 2 && cmd.equals("pay")) {
            result.addAll(Arrays.asList("50", "100", "500", "1000"));
        }

        return result.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).sorted().toList();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID uuid = p.getUniqueId();
        lastActivity.put(uuid, System.currentTimeMillis());
        playtimeSeconds.putIfAbsent(uuid, 0L);
        balances.putIfAbsent(uuid, DEFAULT_BALANCE);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        UUID uuid = p.getUniqueId();
        afkPlayers.remove(uuid);
        lastActivity.remove(uuid);
        elevatorCooldowns.remove(uuid);
        tradeRequests.remove(uuid);
        tradeRequestTimes.remove(uuid);
        tpaRequests.remove(uuid);
        tpaRequestTimes.remove(uuid);
        removeSeat(uuid);

        TradeSession session = activeTrades.get(uuid);
        if (session != null) {
            cancelTrade(session, "&cHandel abgebrochen, da &e" + p.getName() + " &cden Server verlassen hat.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        Bukkit.getScheduler().runTask(plugin, () -> markActive(e.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommandPreprocess(PlayerCommandPreprocessEvent e) {
        markActive(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;

        Player p = e.getPlayer();
        if (from.getBlockX() != to.getBlockX() || from.getBlockY() != to.getBlockY() || from.getBlockZ() != to.getBlockZ() || Math.abs(from.getYaw() - to.getYaw()) > 5f) {
            markActive(p);
        }

        if (to.getY() > from.getY() + 0.08 && !p.isFlying() && !p.isSwimming()) {
            Block standing = from.getBlock();
            if (standing.getType() != Material.DAYLIGHT_DETECTOR) {
                standing = from.getBlock().getRelative(BlockFace.DOWN);
            }
            if (standing.getType() == Material.DAYLIGHT_DETECTOR) {
                tryElevator(p, standing, true);
            }
        }
    }

    @EventHandler
    public void onToggleSneak(PlayerToggleSneakEvent e) {
        Player p = e.getPlayer();
        markActive(p);
        if (!e.isSneaking()) return;

        Block standing = p.getLocation().getBlock();
        if (standing.getType() != Material.DAYLIGHT_DETECTOR) {
            standing = standing.getRelative(BlockFace.DOWN);
        }
        if (standing.getType() == Material.DAYLIGHT_DETECTOR) {
            tryElevator(p, standing, false);
        }
    }

    private void tryElevator(Player p, Block detector, boolean up) {
        UUID uuid = p.getUniqueId();
        long now = System.currentTimeMillis();
        if (now - elevatorCooldowns.getOrDefault(uuid, 0L) < ELEVATOR_COOLDOWN_MS) return;

        BlockFace dir = up ? BlockFace.UP : BlockFace.DOWN;
        for (int i = 1; i <= MAX_ELEVATOR_DISTANCE; i++) {
            Block target = detector.getRelative(dir, i);
            if (target.getType() == Material.DAYLIGHT_DETECTOR) {
                Location dest = target.getLocation().add(0.5, 0.5, 0.5);
                dest.setYaw(p.getLocation().getYaw());
                dest.setPitch(p.getLocation().getPitch());
                if (!target.getRelative(BlockFace.UP).getType().isSolid() && !target.getRelative(BlockFace.UP, 2).getType().isSolid()) {
                    elevatorCooldowns.put(uuid, now);
                    p.teleport(dest);
                    p.playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, up ? 1.4f : 0.8f);
                    p.sendMessage(color(up ? "&aAufzug: &7Etage hoch" : "&aAufzug: &7Etage runter"));
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDoorInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        markActive(e.getPlayer());
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;

        Block clicked = e.getClickedBlock();
        if (!(clicked.getBlockData() instanceof Door doorData)) return;
        if (clicked.getType() == Material.IRON_DOOR) return;

        Block bottom = doorData.getHalf() == Bisected.Half.TOP ? clicked.getRelative(BlockFace.DOWN) : clicked;
        if (!(bottom.getBlockData() instanceof Door bottomDoor)) return;

        BlockFace facing = bottomDoor.getFacing();
        boolean openAfter = !bottomDoor.isOpen();

        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block adj = bottom.getRelative(face);
            if (adj.getType() != bottom.getType()) continue;
            if (!(adj.getBlockData() instanceof Door adjDoor)) continue;
            if (adjDoor.getFacing() == facing && adjDoor.getHinge() != bottomDoor.getHinge()) {
                final Block partner = adj;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (partner.getBlockData() instanceof Door latest) {
                        latest.setOpen(openAfter);
                        partner.setBlockData(latest, false);
                    }
                });
                break;
            }
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        removeSeat(p.getUniqueId());
        Location loc = p.getLocation();
        claimSystem.recordBackLocation(p, loc);
        String worldName = loc.getWorld() != null ? loc.getWorld().getName() : "Unbekannt";
        p.sendMessage(color("&c&lDeine Todes-Koordinaten (privat):"));
        p.sendMessage(color("&7Welt: &e" + worldName + " &8| &7X: &e" + loc.getBlockX() + " &7Y: &e" + loc.getBlockY() + " &7Z: &e" + loc.getBlockZ()));
        p.sendMessage(color("&7Nutze &e/back&7, um zu deinem Todesort zurueckzukehren."));
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        Entity entity = e.getEntity();
        if (entity instanceof Player p && e.getDismounted() instanceof ArmorStand stand) {
            ArmorStand tracked = sitSeats.get(p.getUniqueId());
            if (tracked != null && tracked.equals(stand)) {
                removeSeat(p.getUniqueId());
            }
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        markActive(p);

        String title = e.getView().getTitle();
        if (title.equals(color("&8» &6Server-Shop"))) {
            e.setCancelled(true);
            handleShopClick(p, e);
            return;
        }

        TradeSession session = activeTrades.get(p.getUniqueId());
        if (session == null || !e.getView().getTopInventory().equals(session.inventory)) return;

        if (e.isShiftClick()) {
            e.setCancelled(true);
            return;
        }

        int rawSlot = e.getRawSlot();
        if (rawSlot < 0 || rawSlot >= session.inventory.getSize()) {
            return;
        }

        boolean isP1 = p.getUniqueId().equals(session.p1);
        if (rawSlot == TRADE_P1_READY_SLOT && isP1) {
            e.setCancelled(true);
            toggleTradeReady(session, true);
            return;
        }
        if (rawSlot == TRADE_P2_READY_SLOT && !isP1) {
            e.setCancelled(true);
            toggleTradeReady(session, false);
            return;
        }

        boolean allowedSlot = isP1 ? containsSlot(TRADE_P1_SLOTS, rawSlot) : containsSlot(TRADE_P2_SLOTS, rawSlot);
        if (!allowedSlot || session.countingDown) {
            e.setCancelled(true);
            return;
        }

        if (session.p1Ready || session.p2Ready) {
            session.p1Ready = false;
            session.p2Ready = false;
            updateTradeDecor(session, -1);
        }
    }

    private void toggleTradeReady(TradeSession session, boolean isP1) {
        if (isP1) {
            session.p1Ready = !session.p1Ready;
        } else {
            session.p2Ready = !session.p2Ready;
        }
        if (session.p1Ready && session.p2Ready) {
            startTradeCountdown(session);
        } else {
            if (session.countingDown && session.countdownTask != null) {
                session.countdownTask.cancel();
                session.countdownTask = null;
                session.countingDown = false;
            }
            updateTradeDecor(session, -1);
        }
    }

    private void handleShopClick(Player p, InventoryClickEvent e) {
        ItemStack clicked = e.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;

        ShopItem shopItem = null;
        for (ShopItem s : shopItems) {
            if (s.material == clicked.getType()) {
                shopItem = s;
                break;
            }
        }
        if (shopItem == null) return;

        UUID uuid = p.getUniqueId();
        if (e.isLeftClick()) {
            double bal = getBalance(uuid);
            if (bal < shopItem.buyPrice) {
                p.sendMessage(color("&cNicht genug Geld! Benoetigt: &e" + formatMoney(shopItem.buyPrice)));
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
                return;
            }
            setBalance(uuid, bal - shopItem.buyPrice);
            giveItems(p, List.of(new ItemStack(shopItem.material, shopItem.amount)));
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
            p.sendMessage(color("&aGekauft: &e" + shopItem.amount + "x " + shopItem.name + " &afuer &e" + formatMoney(shopItem.buyPrice)));
            openShopGui(p);
        } else if (e.isRightClick()) {
            int found = countMaterial(p.getInventory(), shopItem.material);
            if (found < shopItem.amount) {
                p.sendMessage(color("&cDu brauchst mindestens &e" + shopItem.amount + "x &czum Verkaufen."));
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
                return;
            }
            removeMaterial(p.getInventory(), shopItem.material, shopItem.amount);
            setBalance(uuid, getBalance(uuid) + shopItem.sellPrice);
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.9f);
            p.sendMessage(color("&aVerkauft: &e" + shopItem.amount + "x " + shopItem.name + " &afuer &e" + formatMoney(shopItem.sellPrice)));
            openShopGui(p);
        }
    }

    private int countMaterial(Inventory inv, Material mat) {
        int count = 0;
        for (ItemStack item : inv.getContents()) {
            if (item != null && item.getType() == mat) {
                count += item.getAmount();
            }
        }
        return count;
    }

    private void removeMaterial(Inventory inv, Material mat, int amount) {
        int remaining = amount;
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length && remaining > 0; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() != mat) continue;
            if (item.getAmount() <= remaining) {
                remaining -= item.getAmount();
                inv.setItem(i, null);
            } else {
                item.setAmount(item.getAmount() - remaining);
                remaining = 0;
            }
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        TradeSession session = activeTrades.get(p.getUniqueId());
        if (session != null && e.getInventory().equals(session.inventory) && !session.completed && !session.closing) {
            cancelTrade(session, "&cHandel abgebrochen (&e" + p.getName() + " &chat das Fenster geschlossen).");
        }
    }
}
