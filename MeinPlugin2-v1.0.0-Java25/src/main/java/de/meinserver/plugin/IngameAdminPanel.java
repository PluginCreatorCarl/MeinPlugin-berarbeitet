package de.meinserver.plugin;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Zentrales Ingame-Admin-Dashboard (54-Slot-Inventar-GUI) ohne HTTP-Server oder Web-IP.
 */
@SuppressWarnings("deprecation")
public class IngameAdminPanel implements CommandExecutor, TabCompleter, Listener {

    private static final String TITLE_MAIN = color("&8&l» &c&lAdmin-Panel &8&l«");
    private static final String TITLE_RANKS = color("&8&l» &6&lRänge-Übersicht &8&l«");
    private static final String TITLE_TEAMLOG = color("&8&l» &e&lTeam-Log &8&l«");
    private static final String TITLE_IDEAS_REPORTS = color("&8&l» &b&lIdeen & Meldungen &8&l«");
    private static final String TITLE_STATS = color("&8&l» &a&lServer-Statistik &8&l«");

    private static final int ADMIN_MIN_WEIGHT = 900;

    private final JavaPlugin plugin;
    private final RankSystem rankSystem;
    private final ClaimAndPerksSystem claimSystem;
    private final GameplaySystem gameplaySystem;
    private final StaffAndProtectionSystem staffSystem;

    public IngameAdminPanel(JavaPlugin plugin,
                            RankSystem rankSystem,
                            ClaimAndPerksSystem claimSystem,
                            GameplaySystem gameplaySystem,
                            StaffAndProtectionSystem staffSystem) {
        this.plugin = plugin;
        this.rankSystem = rankSystem;
        this.claimSystem = claimSystem;
        this.gameplaySystem = gameplaySystem;
        this.staffSystem = staffSystem;
    }

    private static String color(String text) {
        if (text == null) {
            return "";
        }
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    private String prefix() {
        return color(plugin.getConfig().getString("messages.prefix", "&8[&cAdminPanel&8] &7"));
    }

    private boolean hasAdminAccess(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            return true;
        }
        if (player.isOp()) {
            return true;
        }
        if (player.hasPermission("meinplugin.adminpanel")
                || player.hasPermission("meinplugin.admin")
                || player.hasPermission("allinone.owner")
                || player.hasPermission("chatranks.admin")) {
            return true;
        }
        String adminTag = plugin.getConfig().getString("admin-tag", "Admin");
        if (adminTag != null && !adminTag.isBlank() && player.getScoreboardTags().contains(adminTag)) {
            return true;
        }
        return rankSystem != null && rankSystem.hasRankAtLeast(player, ADMIN_MIN_WEIGHT);
    }

    private ItemStack createItem(Material material, String name, String... loreLines) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(color(name));
            if (loreLines != null && loreLines.length > 0) {
                List<String> lore = new ArrayList<>(loreLines.length);
                for (String line : loreLines) {
                    lore.add(color(line));
                }
                meta.setLore(lore);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private void fillBorder(Inventory inv, Material borderMaterial, Material innerMaterial) {
        ItemStack border = createItem(borderMaterial, " ");
        ItemStack inner = innerMaterial != null ? createItem(innerMaterial, " ") : null;
        int size = inv.getSize();
        for (int i = 0; i < size; i++) {
            boolean isBorder = i < 9 || i >= size - 9 || i % 9 == 0 || i % 9 == 8;
            if (isBorder) {
                inv.setItem(i, border);
            } else if (inner != null) {
                inv.setItem(i, inner);
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!hasAdminAccess(sender)) {
            sender.sendMessage(prefix() + color("&cDazu hast du keine Berechtigung (nur Admin/Owner/OP)."));
            return true;
        }

        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            executeReload(sender);
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage(prefix() + color("&cDas Admin-Panel ist nur ingame verfügbar. Nutze /adminpanel reload in der Konsole."));
            return true;
        }

        if (args.length > 0) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "raenge", "ränge", "ranks" -> openRanksSubmenu(player);
                case "teamlog", "log" -> openTeamLogSubmenu(player);
                case "ideen", "reports", "meldungen" -> openIdeasAndReportsSubmenu(player);
                case "stats", "statistik" -> openStatsSubmenu(player);
                default -> openMainPanel(player);
            }
            return true;
        }

        openMainPanel(player);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!hasAdminAccess(sender)) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            String input = args[0].toLowerCase(Locale.ROOT);
            List<String> options = Arrays.asList("raenge", "teamlog", "ideen", "stats", "reload");
            List<String> result = new ArrayList<>();
            for (String option : options) {
                if (option.startsWith(input)) {
                    result.add(option);
                }
            }
            return result;
        }
        return Collections.emptyList();
    }

    public void openMainPanel(Player player) {
        if (!hasAdminAccess(player)) {
            player.sendMessage(prefix() + color("&cKeine Berechtigung für das Admin-Panel."));
            return;
        }

        Inventory inv = Bukkit.createInventory(null, 54, TITLE_MAIN);
        fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE, Material.GRAY_STAINED_GLASS_PANE);

        boolean antiCheatOn = staffSystem.isAntiCheatEnabled();
        boolean vanished = staffSystem.isVanished(player);
        boolean flying = player.getAllowFlight();
        int onlineCount = Bukkit.getOnlinePlayers().size();
        int maxPlayers = Bukkit.getMaxPlayers();
        int afkCount = 0;
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (gameplaySystem.isAfk(online.getUniqueId())) {
                afkCount++;
            }
        }

        // Kopfzeile: Admin-Info
        RankSystem.RankData ownRank = rankSystem.getPlayerRank(player.getUniqueId());
        String ownRankName = ownRank != null ? ownRank.getPrefix() + ownRank.name : "&7Unbekannt";
        inv.setItem(4, createItem(
                Material.COMPASS,
                "&c&lAdmin-Control-Center",
                "&7Angemeldet als: &f" + player.getName(),
                "&7Dein Rang: " + ownRankName,
                "&7Modus: &aRein Ingame (kein Web-Server)",
                "&8Klicke auf ein Modul, um es zu steuern."
        ));

        // Reihe 1: Übersicht & Verwaltung
        inv.setItem(10, createItem(
                Material.GOLDEN_HELMET,
                "&6&lRänge-Übersicht",
                "&7Verfügbare Ränge: &e" + rankSystem.getAllRanks().size(),
                "&7Zeigt Priorität, Claim- & Home-Limits.",
                "",
                "&eLinksklick: &fUntermenü öffnen",
                "&eRechtsklick: &fSpieler-Ränge-GUI"
        ));

        inv.setItem(12, createItem(
                antiCheatOn ? Material.LIME_DYE : Material.RED_DYE,
                "&e&lAnti-Cheat: " + (antiCheatOn ? "&a&lAKTIV" : "&c&lINAKTIV"),
                "&7Status: " + (antiCheatOn ? "&aÜberwachung läuft" : "&cPausiert"),
                "&7Schützt vor Speed-, Fly- & Reach-Cheats.",
                "",
                "&eKlick: &fAnti-Cheat umschalten"
        ));

        inv.setItem(14, createItem(
                Material.GRASS_BLOCK,
                "&a&lZonen & Claims Info",
                "&7Geschützte Zonen: &e" + staffSystem.getZoneCount(),
                "&7Spieler-Claims gesamt: &e" + claimSystem.getTotalClaimCount(),
                "&7Deine Claims: &e" + claimSystem.getClaimCount(player.getUniqueId()) + "&7/&e" + rankSystem.getClaimLimit(player.getUniqueId()),
                "",
                "&eKlick: &fDetails im Chat anzeigen"
        ));

        inv.setItem(16, createItem(
                Material.WRITABLE_BOOK,
                "&e&lTeam-Log",
                "&7Aktuelle Einträge: &e" + staffSystem.getRecentTeamLogs(50).size(),
                "&7Protokolliert Team- & Admin-Aktionen.",
                "",
                "&eKlick: &fLog-Übersicht öffnen"
        ));

        // Reihe 2: Community & Spieler-Tools
        inv.setItem(20, createItem(
                Material.BELL,
                "&b&lIdeen & Meldungen",
                "&7Offene Ideen: &e" + staffSystem.getIdeas().size(),
                "&7Offene Meldungen: &c" + staffSystem.getReports().size(),
                "",
                "&eKlick: &fÜbersicht öffnen"
        ));

        inv.setItem(22, createItem(
                vanished ? Material.ENDER_EYE : Material.SPYGLASS,
                "&d&lVanish-Modus: " + (vanished ? "&a&lAN" : "&c&lAUS"),
                "&7Macht dich für normale Spieler unsichtbar.",
                "",
                "&eKlick: &fVanish umschalten"
        ));

        inv.setItem(24, createItem(
                Material.FEATHER,
                "&f&lFlugmodus (Fly): " + (flying ? "&a&lAN" : "&c&lAUS"),
                "&7Erlaubt dir freies Fliegen auf dem Server.",
                "",
                "&eKlick: &fFly umschalten"
        ));

        // Reihe 3: Server-Aktionen
        inv.setItem(29, createItem(
                Material.GOLDEN_APPLE,
                "&c&lHeal-All",
                "&7Heilt & füttert alle &e" + onlineCount + " &7Online-Spieler.",
                "&7Löscht außerdem Feuer auf Spielern.",
                "",
                "&eKlick: &fAlle Spieler heilen"
        ));

        inv.setItem(31, createItem(
                Material.CLOCK,
                "&a&lServer-Statistik",
                "&7Spieler online: &e" + onlineCount + "&7/&e" + maxPlayers + " &8(AFK: " + afkCount + ")",
                "&7Aktive Trades: &e" + gameplaySystem.getActiveTradeCount(),
                "&7Zonen / Claims: &e" + staffSystem.getZoneCount() + " &7/ &e" + claimSystem.getTotalClaimCount(),
                "",
                "&eKlick: &fDetail-Statistik öffnen"
        ));

        inv.setItem(33, createItem(
                Material.ANVIL,
                "&6&lPlugin neu laden",
                "&7Lädt Konfiguration, Ränge, Claims,",
                "&7Gameplay- und Schutz-Daten neu.",
                "",
                "&eKlick: &fReload ausführen"
        ));

        // Reihe 4: Direktzugriffe & Schließen
        inv.setItem(39, createItem(
                Material.KNOWLEDGE_BOOK,
                "&b&lBefehlsübersicht",
                "&7Öffnet die kategorisierte Befehlsliste.",
                "",
                "&eKlick: &fÜbersicht öffnen"
        ));

        inv.setItem(41, createItem(
                Material.EMERALD,
                "&a&lServer-Shop öffnen",
                "&7Direkter Zugriff auf die Shop-GUI.",
                "",
                "&eKlick: &fShop öffnen"
        ));

        inv.setItem(49, createItem(
                Material.BARRIER,
                "&c&lPanel schließen",
                "&7Schließt das Admin-Dashboard."
        ));

        player.openInventory(inv);
        player.playSound(player.getLocation(), Sound.BLOCK_CHEST_OPEN, 0.5f, 1.2f);
    }

    private void openRanksSubmenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, TITLE_RANKS);
        fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE, null);

        List<RankSystem.RankData> ranks = new ArrayList<>(rankSystem.getAllRanks());
        ranks.sort(Comparator.comparingInt((RankSystem.RankData r) -> r.weight).reversed()
                .thenComparing(r -> r.name.toLowerCase(Locale.ROOT)));

        int slot = 10;
        for (RankSystem.RankData rank : ranks) {
            if (slot == 17 || slot == 18 || slot == 26 || slot == 27 || slot == 35 || slot == 36) {
                while (slot % 9 == 0 || slot % 9 == 8) {
                    slot++;
                }
            }
            if (slot >= 44) {
                break;
            }
            Material icon = rank.weight >= 900 ? Material.NETHER_STAR
                    : rank.weight >= 500 ? Material.DIAMOND
                    : rank.weight >= 200 ? Material.GOLD_INGOT
                    : Material.NAME_TAG;

            int onlineWithRank = 0;
            for (Player online : Bukkit.getOnlinePlayers()) {
                RankSystem.RankData pr = rankSystem.getPlayerRank(online.getUniqueId());
                if (pr != null && pr.name.equalsIgnoreCase(rank.name)) {
                    onlineWithRank++;
                }
            }

            inv.setItem(slot++, createItem(
                    icon,
                    rank.getPrefix() + "&f" + rank.name,
                    "&7Gewicht (Priorität): &e" + rank.weight,
                    "&7Farbe: &f" + rank.color + "Beispiel",
                    "&7Claim-Limit: &a" + rank.claimLimit,
                    "&7Home-Limit: &b" + rank.homeLimit,
                    "&7Online mit Rang: &e" + onlineWithRank
            ));
        }

        inv.setItem(45, createItem(Material.ARROW, "&e« Zurück zum Admin-Panel"));
        inv.setItem(49, createItem(Material.BOOK, "&6Spieler-Ränge-GUI öffnen", "&7Öffnet die normale Ränge-Ansicht."));
        inv.setItem(53, createItem(Material.BARRIER, "&cSchließen"));
        player.openInventory(inv);
    }

    private void openTeamLogSubmenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, TITLE_TEAMLOG);
        fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE, null);

        List<String> logs = staffSystem.getRecentTeamLogs(28);
        if (logs.isEmpty()) {
            inv.setItem(22, createItem(Material.PAPER, "&7Keine Einträge vorhanden", "&8Es wurden noch keine Team-Aktionen geloggt."));
        } else {
            int slot = 10;
            for (String entry : logs) {
                if (slot % 9 == 8) {
                    slot += 2;
                }
                if (slot >= 44) {
                    break;
                }
                inv.setItem(slot++, createItem(
                        Material.PAPER,
                        "&eTeam-Log Eintrag",
                        "&f" + entry
                ));
            }
        }

        inv.setItem(45, createItem(Material.ARROW, "&e« Zurück zum Admin-Panel"));
        inv.setItem(49, createItem(Material.LIME_DYE, "&aAktualisieren", "&7Lädt die neuesten Einträge."));
        inv.setItem(53, createItem(Material.BARRIER, "&cSchließen"));
        player.openInventory(inv);
    }

    private void openIdeasAndReportsSubmenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, TITLE_IDEAS_REPORTS);
        fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE, null);

        List<String> ideas = staffSystem.getIdeas();
        List<String> reports = staffSystem.getReports();

        inv.setItem(4, createItem(
                Material.BOOK,
                "&b&lCommunity-Rückmeldungen",
                "&aIdeen gesamt: &e" + ideas.size(),
                "&cMeldungen gesamt: &e" + reports.size()
        ));

        // Linke Seite: Ideen (Spalten 1-3)
        int[] ideaSlots = {10, 11, 12, 19, 20, 21, 28, 29, 30, 37, 38, 39};
        if (ideas.isEmpty()) {
            inv.setItem(19, createItem(Material.LIGHT_BLUE_DYE, "&aKeine offenen Ideen"));
        } else {
            int start = Math.max(0, ideas.size() - ideaSlots.length);
            for (int i = 0; i < Math.min(ideas.size(), ideaSlots.length); i++) {
                String idea = ideas.get(start + i);
                inv.setItem(ideaSlots[i], createItem(
                        Material.LIGHT_BLUE_DYE,
                        "&a&lIdee #" + (start + i + 1),
                        "&f" + idea
                ));
            }
        }

        // Trenner Mitte
        ItemStack divider = createItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int s : new int[]{13, 22, 31, 40}) {
            inv.setItem(s, divider);
        }

        // Rechte Seite: Meldungen (Spalten 5-7)
        int[] reportSlots = {14, 15, 16, 23, 24, 25, 32, 33, 34, 41, 42, 43};
        if (reports.isEmpty()) {
            inv.setItem(24, createItem(Material.PAPER, "&7Keine offenen Meldungen"));
        } else {
            int start = Math.max(0, reports.size() - reportSlots.length);
            for (int i = 0; i < Math.min(reports.size(), reportSlots.length); i++) {
                String report = reports.get(start + i);
                inv.setItem(reportSlots[i], createItem(
                        Material.RED_DYE,
                        "&c&lMeldung #" + (start + i + 1),
                        "&f" + report
                ));
            }
        }

        inv.setItem(45, createItem(Material.ARROW, "&e« Zurück zum Admin-Panel"));
        inv.setItem(49, createItem(Material.LIME_DYE, "&aAktualisieren"));
        inv.setItem(53, createItem(Material.BARRIER, "&cSchließen"));
        player.openInventory(inv);
    }

    private void openStatsSubmenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, TITLE_STATS);
        fillBorder(inv, Material.BLACK_STAINED_GLASS_PANE, Material.GRAY_STAINED_GLASS_PANE);

        Runtime runtime = Runtime.getRuntime();
        long usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L);
        long maxMb = runtime.maxMemory() / (1024L * 1024L);

        int onlineCount = Bukkit.getOnlinePlayers().size();
        int vanishedCount = 0;
        int afkCount = 0;
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (staffSystem.isVanished(online)) {
                vanishedCount++;
            }
            if (gameplaySystem.isAfk(online.getUniqueId())) {
                afkCount++;
            }
        }

        long ownPlaytime = gameplaySystem.getPlaytimeSeconds(player.getUniqueId());
        String formattedPlaytime = formatDuration(ownPlaytime);

        inv.setItem(20, createItem(
                Material.PLAYER_HEAD,
                "&a&lSpieler-Status",
                "&7Online: &e" + onlineCount + "&7/&e" + Bukkit.getMaxPlayers(),
                "&7Im Vanish: &d" + vanishedCount,
                "&7AFK (5-Min.): &e" + afkCount,
                "&7Deine Spielzeit: &b" + formattedPlaytime
        ));

        inv.setItem(22, createItem(
                Material.RECOVERY_COMPASS,
                "&6&lSystem & Speicher",
                "&7RAM genutzt: &e" + usedMb + " MB &7/ &e" + maxMb + " MB",
                "&7Welten geladen: &e" + Bukkit.getWorlds().size(),
                "&7Anti-Cheat: " + (staffSystem.isAntiCheatEnabled() ? "&aAktiv" : "&cInaktiv"),
                "&7Java-Version: &f" + System.getProperty("java.version", "unbekannt")
        ));

        inv.setItem(24, createItem(
                Material.GRASS_BLOCK,
                "&b&lPlugin-Daten",
                "&7Ränge: &e" + rankSystem.getAllRanks().size(),
                "&7Claims gesamt: &e" + claimSystem.getTotalClaimCount(),
                "&7Geschützte Zonen: &e" + staffSystem.getZoneCount(),
                "&7Aktive Trades: &e" + gameplaySystem.getActiveTradeCount(),
                "&7Ideen / Meldungen: &a" + staffSystem.getIdeas().size() + " &7/ &c" + staffSystem.getReports().size()
        ));

        inv.setItem(45, createItem(Material.ARROW, "&e« Zurück zum Admin-Panel"));
        inv.setItem(49, createItem(Material.ANVIL, "&6&lPlugin neu laden", "&7Führt einen sicheren Daten-Reload aus."));
        inv.setItem(53, createItem(Material.BARRIER, "&cSchließen"));
        player.openInventory(inv);
    }

    private void executeHealAll(Player actor) {
        int count = 0;
        for (Player target : Bukkit.getOnlinePlayers()) {
            target.setHealth(target.getMaxHealth());
            target.setFoodLevel(20);
            target.setSaturation(20f);
            target.setFireTicks(0);
            if (!target.equals(actor)) {
                target.sendMessage(prefix() + color("&aDu wurdest von &e" + actor.getName() + " &avollständig geheilt!"));
            }
            count++;
        }
        staffSystem.logTeamAction(actor.getName(), "Heal-All über Admin-Panel (" + count + " Spieler)");
        actor.sendMessage(prefix() + color("&aAlle &e" + count + " &aOnline-Spieler wurden geheilt und gesättigt."));
        actor.playSound(actor.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
    }

    private void executeReload(CommandSender sender) {
        plugin.reloadConfig();
        rankSystem.load();
        claimSystem.load();
        gameplaySystem.load();
        staffSystem.load();
        for (Player online : Bukkit.getOnlinePlayers()) {
            rankSystem.applyDisplay(online);
        }
        staffSystem.logTeamAction(sender.getName(), "Admin-Panel Reload ausgeführt");
        sender.sendMessage(prefix() + color("&aAlle Konfigurationen und Daten wurden erfolgreich neu geladen."));
        if (sender instanceof Player player) {
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.5f);
        }
    }

    private String formatDuration(long totalSeconds) {
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return hours + "h " + minutes + "m " + seconds + "s";
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        String title = event.getView().getTitle();
        boolean isOurGui = title.equals(TITLE_MAIN)
                || title.equals(TITLE_RANKS)
                || title.equals(TITLE_TEAMLOG)
                || title.equals(TITLE_IDEAS_REPORTS)
                || title.equals(TITLE_STATS);

        if (!isOurGui) {
            return;
        }

        event.setCancelled(true);
        if (event.getCurrentItem() == null || event.getCurrentItem().getType() == Material.AIR) {
            return;
        }

        if (!hasAdminAccess(player)) {
            player.closeInventory();
            player.sendMessage(prefix() + color("&cZugriff verweigert."));
            return;
        }

        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getInventory().getSize()) {
            return;
        }

        if (title.equals(TITLE_MAIN)) {
            handleMainPanelClick(player, slot, event.isRightClick());
        } else if (title.equals(TITLE_RANKS)) {
            if (slot == 45) {
                openMainPanel(player);
            } else if (slot == 49) {
                claimSystem.openRanksGui(player);
            } else if (slot == 53) {
                player.closeInventory();
            }
        } else if (title.equals(TITLE_TEAMLOG)) {
            if (slot == 45) {
                openMainPanel(player);
            } else if (slot == 49) {
                openTeamLogSubmenu(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            } else if (slot == 53) {
                player.closeInventory();
            }
        } else if (title.equals(TITLE_IDEAS_REPORTS)) {
            if (slot == 45) {
                openMainPanel(player);
            } else if (slot == 49) {
                openIdeasAndReportsSubmenu(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            } else if (slot == 53) {
                player.closeInventory();
            }
        } else if (title.equals(TITLE_STATS)) {
            if (slot == 45) {
                openMainPanel(player);
            } else if (slot == 49) {
                executeReload(player);
                openStatsSubmenu(player);
            } else if (slot == 53) {
                player.closeInventory();
            }
        }
    }

    private void handleMainPanelClick(Player player, int slot, boolean rightClick) {
        switch (slot) {
            case 10 -> {
                if (rightClick) {
                    claimSystem.openRanksGui(player);
                } else {
                    openRanksSubmenu(player);
                }
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            }
            case 12 -> {
                boolean nextState = !staffSystem.isAntiCheatEnabled();
                staffSystem.setAntiCheatEnabled(nextState);
                staffSystem.logTeamAction(player.getName(), "Anti-Cheat " + (nextState ? "aktiviert" : "deaktiviert") + " (Admin-Panel)");
                player.sendMessage(prefix() + color("&7Anti-Cheat wurde " + (nextState ? "&aaktiviert" : "&cdeaktiviert") + "&7."));
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, nextState ? 1.4f : 0.8f);
                openMainPanel(player);
            }
            case 14 -> {
                player.sendMessage(prefix() + color("&6Zonen- & Claim-Info:"));
                player.sendMessage(color("&7- Geschützte Zonen: &e" + staffSystem.getZoneCount()));
                player.sendMessage(color("&7- Spieler-Claims gesamt: &e" + claimSystem.getTotalClaimCount()));
                player.sendMessage(color("&7- Deine Claims: &e" + claimSystem.getClaimCount(player.getUniqueId()) + "&7/&e" + rankSystem.getClaimLimit(player.getUniqueId())));
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                player.closeInventory();
            }
            case 16 -> {
                openTeamLogSubmenu(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            }
            case 20 -> {
                openIdeasAndReportsSubmenu(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            }
            case 22 -> {
                staffSystem.toggleVanish(player);
                staffSystem.logTeamAction(player.getName(), "Vanish umgeschaltet (Admin-Panel)");
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 1.3f);
                openMainPanel(player);
            }
            case 24 -> {
                boolean newFly = !player.getAllowFlight();
                player.setAllowFlight(newFly);
                if (!newFly && player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR) {
                    player.setFlying(false);
                    player.setFallDistance(0f);
                }
                staffSystem.logTeamAction(player.getName(), "Fly " + (newFly ? "aktiviert" : "deaktiviert") + " (Admin-Panel)");
                player.sendMessage(prefix() + color("&7Flugmodus: " + (newFly ? "&aAN" : "&cAUS")));
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, newFly ? 1.4f : 0.9f);
                openMainPanel(player);
            }
            case 29 -> {
                executeHealAll(player);
                openMainPanel(player);
            }
            case 31 -> {
                openStatsSubmenu(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            }
            case 33 -> {
                executeReload(player);
                openMainPanel(player);
            }
            case 39 -> {
                staffSystem.openCommandsOverview(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            }
            case 41 -> {
                gameplaySystem.openShopGui(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            }
            case 49 -> {
                player.closeInventory();
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 0.8f);
            }
            default -> {
            }
        }
    }
}
