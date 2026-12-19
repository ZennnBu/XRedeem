package me.zennbu.xredeem;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class XRedeem extends JavaPlugin implements Listener, CommandExecutor {
    private YamlConfiguration redeems;
    private YamlConfiguration data;
    private File redeemsFile;
    private File dataFile;
    private final Map<UUID, String> openMenus = new HashMap<>();
    private final Map<UUID, String> pendingInput = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        redeemsFile = new File(getDataFolder(), "redeems.yml");
        dataFile = new File(getDataFolder(), "data.yml");
        if (!redeemsFile.exists()) saveResource("redeems.yml", false);
        if (!dataFile.exists()) saveResource("data.yml", false);
        loadFiles();
        Objects.requireNonNull(getCommand("redeem")).setExecutor(this);
        Objects.requireNonNull(getCommand("rd")).setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("XRedeem enabled.");
    }

    private void loadFiles() {
        redeems = YamlConfiguration.loadConfiguration(redeemsFile);
        data = YamlConfiguration.loadConfiguration(dataFile);
    }

    private void saveRedeems() {
        try { redeems.save(redeemsFile); }
        catch (IOException ex) { getLogger().severe("Could not save redeems.yml: " + ex.getMessage()); }
    }

    private void saveData() {
        try { data.save(dataFile); }
        catch (IOException ex) { getLogger().severe("Could not save data.yml: " + ex.getMessage()); }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("redeem")) {
            if (args.length == 0) {
                send(sender, "usage-player");
                return true;
            }
            if (args[0].equalsIgnoreCase("set")) {
                if (!isAdmin(sender)) { send(sender, "admin-only"); return true; }
                if (args.length < 2) { send(sender, "usage-set"); return true; }
                String id = normalize(args[1]);
                if (!validId(id)) { sender.sendMessage(color("&cUse only letters, numbers, _ and -.") ); return true; }
                String path = "redeems." + id;
                if (redeems.contains(path)) { send(sender, "redeem-exists", "redeem", id); return true; }
                redeems.set(path + ".enabled", true);
                redeems.set(path + ".permission-required", getConfig().getBoolean("settings.default-permission-required", true));
                redeems.set(path + ".permission", "redeem." + id);
                redeems.set(path + ".cooldown-seconds", 0L);
                redeems.set(path + ".max-claims", 0);
                redeems.set(path + ".include-armor", getConfig().getBoolean("settings.include-armor-by-default", true));
                redeems.set(path + ".include-offhand", getConfig().getBoolean("settings.include-offhand-by-default", true));
                redeems.set(path + ".rewards", new ArrayList<ItemStack>());
                saveRedeems();
                send(sender, "redeem-created", "redeem", id);
                return true;
            }
            if (!(sender instanceof Player player)) { send(sender, "player-only"); return true; }
            claim(player, normalize(args[0]));
            return true;
        }

        if (command.getName().equalsIgnoreCase("rd")) {
            if (!isAdmin(sender)) { send(sender, "admin-only"); return true; }
            if (args.length == 0 || args[0].equalsIgnoreCase("gui")) {
                if (sender instanceof Player player) openMain(player);
                else send(sender, "player-only");
                return true;
            }
            if (args[0].equalsIgnoreCase("reload")) {
                reloadConfig();
                loadFiles();
                send(sender, "reload");
                return true;
            }
            if (args[0].equalsIgnoreCase("rename") && args.length >= 3) {
                renameRedeem(sender, normalize(args[1]), normalize(args[2]));
                return true;
            }
            send(sender, "unknown-admin-command");
            return true;
        }
        return true;
    }

    private boolean isAdmin(CommandSender sender) {
        return sender.isOp() || sender.hasPermission("xredeem.admin");
    }

    private String normalize(String input) {
        return input.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
    }

    private boolean validId(String id) {
        return id != null && !id.isBlank() && id.matches("[a-z0-9_-]{1,32}");
    }

    private void claim(Player player, String id) {
        String base = "redeems." + id;
        if (!redeems.contains(base)) { send(player, "redeem-not-found", "redeem", id); return; }
        if (!redeems.getBoolean(base + ".enabled", true)) { send(player, "redeem-disabled", "redeem", id); return; }
        if (getConfig().getStringList("settings.disabled-worlds").contains(player.getWorld().getName())) {
            send(player, "world-disabled"); return;
        }
        boolean permissionRequired = redeems.getBoolean(base + ".permission-required", true);
        String permission = redeems.getString(base + ".permission", "redeem." + id);
        if (permissionRequired && !player.isOp() && !player.hasPermission(permission)) {
            send(player, "no-permission", "redeem", id); return;
        }
        List<ItemStack> rewards = readRewards(id);
        if (rewards.isEmpty()) { send(player, "no-rewards", "redeem", id); return; }

        String playerBase = "players." + player.getUniqueId() + ".redeems." + id;
        int count = data.getInt(playerBase + ".claims", 0);
        int maxClaims = redeems.getInt(base + ".max-claims", 0);
        if (maxClaims > 0 && count >= maxClaims) {
            send(player, "already-claimed", "redeem", id); return;
        }
        long cooldown = Math.max(0L, redeems.getLong(base + ".cooldown-seconds", 0L));
        long last = data.getLong(playerBase + ".last-claim", 0L);
        long remaining = cooldown - (System.currentTimeMillis() - last) / 1000L;
        if (cooldown > 0 && last > 0 && remaining > 0) {
            send(player, "cooldown", "redeem", id, "time", formatTime(remaining)); return;
        }

        for (ItemStack reward : rewards) {
            if (reward == null || reward.getType().isAir()) continue;
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(reward.clone());
            if (!overflow.isEmpty() && getConfig().getBoolean("settings.drop-overflow-items", true)) {
                overflow.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
            }
        }
        data.set(playerBase + ".claims", count + 1);
        data.set(playerBase + ".last-claim", System.currentTimeMillis());
        saveData();
        send(player, count == 0 ? "first-claim" : "repeat-claim", "redeem", id, "player", player.getName());
        if (getConfig().getBoolean("settings.success-sound.enabled", true)) {
            try {
                Sound sound = Sound.valueOf(getConfig().getString("settings.success-sound.sound", "ENTITY_PLAYER_LEVELUP"));
                player.playSound(player.getLocation(), sound,
                        (float) getConfig().getDouble("settings.success-sound.volume", 0.8),
                        (float) getConfig().getDouble("settings.success-sound.pitch", 1.2));
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private List<ItemStack> readRewards(String id) {
        List<ItemStack> result = new ArrayList<>();
        for (Object value : redeems.getList("redeems." + id + ".rewards", Collections.emptyList())) {
            if (value instanceof ItemStack item && !item.getType().isAir()) result.add(item.clone());
        }
        return result;
    }

    private void openMain(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, color(getConfig().getString("messages.gui-title", "&8XRedeem &7» &6Redeems")));
        ConfigurationSection section = redeems.getConfigurationSection("redeems");
        int slot = 10;
        if (section != null) {
            for (String id : section.getKeys(false)) {
                if (slot > 43) break;
                boolean enabled = redeems.getBoolean("redeems." + id + ".enabled", true);
                ItemStack icon = guiItem(enabled ? Material.CHEST : Material.BARRIER,
                        (enabled ? "&a" : "&c") + id,
                        List.of("&7Status: " + (enabled ? "&aEnabled" : "&cDisabled"),
                                "&7Rewards: &f" + readRewards(id).size(),
                                "&eClick to manage"));
                inv.setItem(slot++, icon);
            }
        }
        inv.setItem(49, guiItem(Material.BARRIER, "&cClose", List.of("&7Close this menu")));
        openMenus.put(player.getUniqueId(), "main");
        player.openInventory(inv);
    }

    private void openDetail(Player player, String id) {
        String base = "redeems." + id;
        if (!redeems.contains(base)) { openMain(player); return; }
        Inventory inv = Bukkit.createInventory(null, 27,
                color(getConfig().getString("messages.gui-detail-title", "&8Manage &6{redeem}").replace("{redeem}", id)));
        boolean enabled = redeems.getBoolean(base + ".enabled", true);
        inv.setItem(10, guiItem(enabled ? Material.LIME_DYE : Material.GRAY_DYE,
                enabled ? "&aEnabled" : "&cDisabled", List.of("&7Click to toggle this redeem.")));
        inv.setItem(12, guiItem(Material.CHEST, "&6Save Items From Inventory",
                List.of("&7Copies your current inventory", "&7into this redeem's rewards.", "&eClick to save.")));
        inv.setItem(14, guiItem(Material.CLOCK, "&eCooldown",
                List.of("&7Current: &f" + redeems.getLong(base + ".cooldown-seconds") + " seconds",
                        "&eClick, then type seconds in chat.")));
        inv.setItem(16, guiItem(Material.PAPER, "&bMax Claims Per Player",
                List.of("&7Current: &f" + (redeems.getInt(base + ".max-claims") == 0 ? "Unlimited" : redeems.getInt(base + ".max-claims")),
                        "&eClick, then type a number in chat.")));
        inv.setItem(20, guiItem(redeems.getBoolean(base + ".permission-required", true) ? Material.NAME_TAG : Material.LEVER,
                "&dPermission Required: " + (redeems.getBoolean(base + ".permission-required", true) ? "&aON" : "&cOFF"),
                List.of("&7Permission: &f" + redeems.getString(base + ".permission", "redeem." + id),
                        "&eClick to toggle.")));
        inv.setItem(22, guiItem(redeems.getBoolean(base + ".include-armor", true) ? Material.DIAMOND_CHESTPLATE : Material.LEATHER_CHESTPLATE,
                "&bInclude Armor: " + (redeems.getBoolean(base + ".include-armor", true) ? "&aON" : "&cOFF"),
                List.of("&7Controls whether equipped armor", "&7is copied from your inventory.", "&eClick to toggle.")));
        inv.setItem(24, guiItem(Material.NAME_TAG, "&6Edit Redeem Command",
                List.of("&7Current: &f/redeem " + id, "&eClick, then type the new name.")));
        inv.setItem(26, guiItem(Material.ARROW, "&7Back", List.of("&7Return to redeem list")));
        openMenus.put(player.getUniqueId(), "detail:" + id);
        player.openInventory(inv);
    }

    private ItemStack guiItem(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(color(name));
            meta.setLore(lore.stream().map(this::color).toList());
            item.setItemMeta(meta);
        }
        return item;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String menu = openMenus.get(player.getUniqueId());
        if (menu == null) return;
        event.setCancelled(true);
        if (event.getClickedInventory() == null || event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        if (menu.equals("main")) {
            if (slot == 49) { player.closeInventory(); openMenus.remove(player.getUniqueId()); return; }
            if (slot >= 10 && slot <= 43) {
                int index = slot - 10;
                ConfigurationSection section = redeems.getConfigurationSection("redeems");
                if (section == null) return;
                List<String> ids = new ArrayList<>(section.getKeys(false));
                if (index < ids.size()) openDetail(player, ids.get(index));
            }
            return;
        }
        if (!menu.startsWith("detail:")) return;
        String id = menu.substring("detail:".length());
        String base = "redeems." + id;
        switch (slot) {
            case 10 -> {
                redeems.set(base + ".enabled", !redeems.getBoolean(base + ".enabled", true));
                saveRedeems(); openDetail(player, id);
            }
            case 12 -> saveInventoryRewards(player, id);
            case 14 -> prompt(player, "cooldown:" + id, "prompt-cooldown");
            case 16 -> prompt(player, "limit:" + id, "prompt-limit");
            case 20 -> {
                redeems.set(base + ".permission-required", !redeems.getBoolean(base + ".permission-required", true));
                saveRedeems(); openDetail(player, id);
            }
            case 22 -> {
                redeems.set(base + ".include-armor", !redeems.getBoolean(base + ".include-armor", true));
                saveRedeems(); openDetail(player, id);
            }
            case 24 -> prompt(player, "rename:" + id, "prompt-rename");
            case 26 -> openMain(player);
            default -> { }
        }
    }

    private void saveInventoryRewards(Player player, String id) {
        List<ItemStack> rewards = new ArrayList<>();
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item != null && !item.getType().isAir()) rewards.add(item.clone());
        }
        if (redeems.getBoolean("redeems." + id + ".include-armor", true)) {
            for (ItemStack item : player.getInventory().getArmorContents()) {
                if (item != null && !item.getType().isAir()) rewards.add(item.clone());
            }
        }
        if (redeems.getBoolean("redeems." + id + ".include-offhand", true)) {
            ItemStack offhand = player.getInventory().getItemInOffHand();
            if (offhand != null && !offhand.getType().isAir()) rewards.add(offhand.clone());
        }
        redeems.set("redeems." + id + ".rewards", rewards);
        saveRedeems();
        send(player, "items-saved", "redeem", id, "amount", String.valueOf(rewards.size()));
        openDetail(player, id);
    }

    private void prompt(Player player, String action, String message) {
        pendingInput.put(player.getUniqueId(), action);
        player.closeInventory();
        send(player, message);
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        String action = pendingInput.remove(uuid);
        if (action == null) return;
        event.setCancelled(true);
        String input = event.getMessage().trim();
        Bukkit.getScheduler().runTask(this, () -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) return;
            if (input.equalsIgnoreCase("cancel")) {
                send(player, "cancelled");
                openDetailIfExists(player, action);
                return;
            }
            String[] parts = action.split(":", 2);
            if (parts.length != 2) return;
            String type = parts[0];
            String id = parts[1];
            if (type.equals("rename")) {
                String newId = normalize(input);
                if (!validId(newId) || redeems.contains("redeems." + newId)) {
                    player.sendMessage(color("&cInvalid name or that redeem already exists."));
                    openDetail(player, id); return;
                }
                renameRedeem(player, id, newId);
            } else {
                long number;
                try { number = Long.parseLong(input); }
                catch (NumberFormatException ex) { send(player, "invalid-number"); openDetail(player, id); return; }
                if (number < 0 || (type.equals("limit") && number > Integer.MAX_VALUE)) {
                    send(player, "invalid-number"); openDetail(player, id); return;
                }
                String path = "redeems." + id + (type.equals("cooldown") ? ".cooldown-seconds" : ".max-claims");
                redeems.set(path, number);
                saveRedeems();
                send(player, "setting-updated", "redeem", id, "setting", type);
                openDetail(player, id);
            }
        });
    }

    private void openDetailIfExists(Player player, String action) {
        String[] parts = action.split(":", 2);
        if (parts.length == 2 && redeems.contains("redeems." + parts[1])) openDetail(player, parts[1]);
        else openMain(player);
    }

    private void renameRedeem(CommandSender sender, String oldId, String newId) {
        if (!validId(newId) || !redeems.contains("redeems." + oldId) || redeems.contains("redeems." + newId)) {
            sender.sendMessage(color("&cCannot rename: invalid name, source missing, or target already exists."));
            return;
        }
        ConfigurationSection section = redeems.getConfigurationSection("redeems." + oldId);
        if (section == null) return;
        Map<String, Object> values = section.getValues(true);
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            redeems.set("redeems." + newId + "." + entry.getKey(), entry.getValue());
        }
        String oldPermission = redeems.getString("redeems." + newId + ".permission", "redeem." + oldId);
        if (oldPermission.equals("redeem." + oldId)) redeems.set("redeems." + newId + ".permission", "redeem." + newId);
        redeems.set("redeems." + oldId, null);
        ConfigurationSection players = data.getConfigurationSection("players");
        if (players != null) {
            for (String uuid : players.getKeys(false)) {
                String oldPath = "players." + uuid + ".redeems." + oldId;
                if (data.contains(oldPath)) {
                    ConfigurationSection claims = data.getConfigurationSection(oldPath);
                    if (claims != null) for (Map.Entry<String, Object> entry : claims.getValues(true).entrySet()) {
                        data.set("players." + uuid + ".redeems." + newId + "." + entry.getKey(), entry.getValue());
                    }
                    data.set(oldPath, null);
                }
            }
        }
        saveRedeems(); saveData();
        send(sender, "rename-success", "redeem", newId);
        if (sender instanceof Player player) openDetail(player, newId);
    }

    private String formatTime(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        if (hours > 0) return hours + "h " + minutes + "m " + secs + "s";
        if (minutes > 0) return minutes + "m " + secs + "s";
        return secs + "s";
    }

    private void send(CommandSender sender, String key, String... replacements) {
        String message = getConfig().getString("messages." + key, "&cMissing message: " + key);
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            message = message.replace("{" + replacements[i] + "}", replacements[i + 1]);
        }
        String prefix = getConfig().getString("messages.prefix", "");
        sender.sendMessage(color(prefix + message));
    }

    private String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text);
    }

    @Override
    public void onDisable() {
        if (redeems != null) saveRedeems();
        if (data != null) saveData();
        openMenus.clear();
        pendingInput.clear();
    }
}
