package me.zennbu.xredeem;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class XRedeem extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private File redeemsFile, dataFile;
    private YamlConfiguration redeems, data;
    private final Map<UUID, String> pendingInput = new ConcurrentHashMap<>();
    private static final int[] MAIN_SLOTS = {
            10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,
            37,38,39,40,41,42,43
    };

    private static final class MenuHolder implements InventoryHolder {
        private final String type, redeem;
        private final int page;
        private Inventory inventory;
        private MenuHolder(String type, String redeem, int page) {
            this.type = type; this.redeem = redeem; this.page = page;
        }
        @Override public Inventory getInventory() { return inventory; }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        redeemsFile = new File(getDataFolder(), "redeems.yml");
        dataFile = new File(getDataFolder(), "data.yml");
        if (!redeemsFile.exists()) saveResource("redeems.yml", false);
        if (!dataFile.exists()) saveResource("data.yml", false);
        loadDataFiles();
        PluginCommand redeem = Objects.requireNonNull(getCommand("redeem"));
        PluginCommand rd = Objects.requireNonNull(getCommand("rd"));
        redeem.setExecutor(this); redeem.setTabCompleter(this);
        rd.setExecutor(this); rd.setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("XRedeem enabled.");
    }

    private void loadDataFiles() {
        redeems = YamlConfiguration.loadConfiguration(redeemsFile);
        data = YamlConfiguration.loadConfiguration(dataFile);
    }
    private void saveYaml(YamlConfiguration yaml, File file) {
        try { yaml.save(file); }
        catch (IOException ex) { getLogger().severe("Unable to save " + file.getName() + ": " + ex.getMessage()); }
    }
    private void saveRedeems() { saveYaml(redeems, redeemsFile); }
    private void saveData() { saveYaml(data, dataFile); }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("redeem")) {
            if (args.length == 0) { send(sender, "usage-player"); return true; }
            if (args[0].equalsIgnoreCase("preview")) {
                if (!(sender instanceof Player viewer)) { send(sender, "player-only"); return true; }
                if (args.length < 2) { send(viewer, "usage-preview"); return true; }
                openPreview(viewer, normalize(args[1])); return true;
            }
            if (args[0].equalsIgnoreCase("set")) {
                if (!isAdmin(sender)) { send(sender, "admin-only"); return true; }
                if (args.length < 2) { send(sender, "usage-set"); return true; }
                createRedeem(sender, args[1]); return true;
            }
            if (!(sender instanceof Player player)) { send(sender, "player-only"); return true; }
            claim(player, normalize(args[0]));
            return true;
        }
        if (!isAdmin(sender)) { send(sender, "admin-only"); return true; }
        if (args.length == 0 || args[0].equalsIgnoreCase("gui")) {
            if (sender instanceof Player player) openMain(player, 0);
            else send(sender, "player-only");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                reloadConfig(); loadDataFiles(); send(sender, "reload");
            }
            case "rename" -> {
                if (args.length < 3) { send(sender, "usage-rename"); return true; }
                renameRedeem(sender, normalize(args[1]), normalize(args[2]));
            }
            case "delete" -> {
                if (args.length < 2) { send(sender, "usage-delete"); return true; }
                deleteRedeem(sender, normalize(args[1]));
            }
            case "cancel" -> {
                if (sender instanceof Player p) {
                    pendingInput.remove(p.getUniqueId()); send(p, "cancelled");
                }
            }
            default -> send(sender, "unknown-admin-command");
        }
        return true;
    }

    private boolean isAdmin(CommandSender sender) {
        return sender.isOp() || sender.hasPermission("xredeem.admin");
    }
    private String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
    }
    private boolean validId(String id) { return id != null && id.matches("[a-z0-9_-]{1,32}"); }

    private void createRedeem(CommandSender sender, String raw) {
        String id = normalize(raw);
        if (!validId(id)) { send(sender, "invalid-name"); return; }
        String path = "redeems." + id;
        if (redeems.contains(path)) { send(sender, "redeem-exists", "redeem", id); return; }
        redeems.set(path + ".enabled", getConfig().getBoolean("defaults.enabled", true));
        redeems.set(path + ".permission-required", getConfig().getBoolean("defaults.permission-required", true));
        redeems.set(path + ".permission", getConfig().getString("defaults.permission-format", "redeem.{redeem}").replace("{redeem}", id));
        redeems.set(path + ".cooldown-seconds", getConfig().getLong("defaults.cooldown-seconds", 0));
        redeems.set(path + ".max-claims", getConfig().getInt("defaults.max-claims", 0));
        redeems.set(path + ".include-armor", getConfig().getBoolean("defaults.include-armor", true));
        redeems.set(path + ".include-offhand", getConfig().getBoolean("defaults.include-offhand", true));
        redeems.set(path + ".rewards", new ArrayList<ItemStack>());
        saveRedeems();
        send(sender, "redeem-created", "redeem", id);
    }

    private void claim(Player player, String id) {
        String base = "redeems." + id;
        if (!validId(id) || !redeems.contains(base)) { send(player, "redeem-not-found", "redeem", id); return; }
        if (!redeems.getBoolean(base + ".enabled", true)) { send(player, "redeem-disabled", "redeem", id); return; }
        if (getConfig().getBoolean("features.world-blacklist", true)
                && getConfig().getStringList("settings.disabled-worlds").contains(player.getWorld().getName())) {
            send(player, "world-disabled"); return;
        }
        if (getConfig().getBoolean("features.permission-check", true)
                && redeems.getBoolean(base + ".permission-required", true)) {
            String permission = redeems.getString(base + ".permission", "redeem." + id);
            if (!player.isOp() && !player.hasPermission(permission)) {
                send(player, "no-permission", "redeem", id); return;
            }
        }
        List<ItemStack> rewards = getRewards(id);
        if (rewards.isEmpty()) { send(player, "no-rewards", "redeem", id); return; }

        String playerBase = "players." + player.getUniqueId() + ".redeems." + id;
        int claims = data.getInt(playerBase + ".claims", 0);
        int maxClaims = getConfig().getBoolean("features.claim-limit", true)
                ? redeems.getInt(base + ".max-claims", 0) : 0;
        if (maxClaims > 0 && claims >= maxClaims) {
            send(player, "already-claimed", "redeem", id, "limit", String.valueOf(maxClaims)); return;
        }

        long cooldown = getConfig().getBoolean("features.cooldown", true)
                ? Math.max(0L, redeems.getLong(base + ".cooldown-seconds", 0)) : 0;
        long lastClaim = data.getLong(playerBase + ".last-claim", 0);
        long remaining = cooldown - Math.max(0, (System.currentTimeMillis() - lastClaim) / 1000L);
        if (cooldown > 0 && lastClaim > 0 && remaining > 0) {
            send(player, "cooldown", "redeem", id, "time", formatTime(remaining)); return;
        }

        Inventory simulated = Bukkit.createInventory(null, 36);
        simulated.setContents(player.getInventory().getStorageContents());
        Map<Integer, ItemStack> overflow = simulated.addItem(rewards.stream().map(ItemStack::clone).toArray(ItemStack[]::new));
        boolean dropOverflow = getConfig().getBoolean("settings.drop-overflow-items", true);
        if (!overflow.isEmpty() && !dropOverflow) { send(player, "inventory-full"); return; }
        Map<Integer, ItemStack> actualOverflow = player.getInventory().addItem(rewards.stream().map(ItemStack::clone).toArray(ItemStack[]::new));
        if (!actualOverflow.isEmpty()) {
            actualOverflow.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        }

        data.set(playerBase + ".claims", claims + 1);
        data.set(playerBase + ".last-claim", System.currentTimeMillis());
        saveData();
        send(player, claims == 0 ? "first-claim" : "repeat-claim",
                "redeem", id, "player", player.getName(), "claims", String.valueOf(claims + 1));
        if (getConfig().getBoolean("features.success-sound", true)
                && getConfig().getBoolean("settings.success-sound.enabled", true)) {
            try {
                Sound sound = Sound.valueOf(getConfig().getString("settings.success-sound.sound", "ENTITY_PLAYER_LEVELUP"));
                player.playSound(player.getLocation(), sound,
                        (float) getConfig().getDouble("settings.success-sound.volume", 0.8),
                        (float) getConfig().getDouble("settings.success-sound.pitch", 1.2));
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private List<ItemStack> getRewards(String id) {
        List<ItemStack> result = new ArrayList<>();
        for (Object object : redeems.getList("redeems." + id + ".rewards", Collections.emptyList())) {
            if (object instanceof ItemStack item && !item.getType().isAir()) result.add(item.clone());
        }
        return result;
    }

    private Inventory createMenu(Player player, String type, String id, int page, int size, String title) {
        MenuHolder holder = new MenuHolder(type, id, page);
        Inventory inventory = Bukkit.createInventory(holder, size, color(title));
        holder.inventory = inventory;
        return inventory;
    }
    private void openMain(Player player, int page) {
        List<String> ids = new ArrayList<>();
        ConfigurationSection section = redeems.getConfigurationSection("redeems");
        if (section != null) ids.addAll(section.getKeys(false));
        Collections.sort(ids);
        int pages = Math.max(1, (int) Math.ceil(ids.size() / (double) MAIN_SLOTS.length));
        page = Math.max(0, Math.min(page, pages - 1));
        Inventory inv = createMenu(player, "main", null, page, 54,
                getConfig().getString("menus.main.title", "&8XRedeem &8» &6Redeems"));
        int start = page * MAIN_SLOTS.length;
        for (int i = 0; i < MAIN_SLOTS.length && start + i < ids.size(); i++) {
            String id = ids.get(start + i), base = "redeems." + id;
            boolean enabled = redeems.getBoolean(base + ".enabled", true);
            List<String> lore = new ArrayList<>();
            lore.add("&7Status: " + (enabled ? "&aEnabled" : "&cDisabled"));
            lore.add("&7Reward stacks: &f" + getRewards(id).size());
            lore.add("&7Cooldown: &f" + formatTime(redeems.getLong(base + ".cooldown-seconds", 0)));
            lore.add("&7Max claims: &f" + (redeems.getInt(base + ".max-claims", 0) == 0 ? "Unlimited" : redeems.getInt(base + ".max-claims")));
            lore.add("&eClick to manage");
            inv.setItem(MAIN_SLOTS[i], makeItem(enabled ? Material.CHEST : Material.BARRIER,
                    (enabled ? "&a" : "&c") + id, lore));
        }
        inv.setItem(45, makeItem(Material.ARROW, "&ePrevious Page", List.of("&7Go to the previous page.")));
        inv.setItem(49, makeItem(Material.PAPER, "&6Page " + (page + 1) + "/" + pages,
                List.of("&7Redeems: &f" + ids.size())));
        inv.setItem(53, makeItem(Material.ARROW, "&eNext Page", List.of("&7Go to the next page.")));
        inv.setItem(48, makeItem(Material.BARRIER, "&cClose", List.of("&7Close this menu.")));
        player.openInventory(inv);
    }

    private void openDetail(Player player, String id) {
        String base = "redeems." + id;
        if (!redeems.contains(base)) { openMain(player, 0); return; }
        Inventory inv = createMenu(player, "detail", id, 0, 54,
                getConfig().getString("menus.detail.title", "&8Manage &6{redeem}").replace("{redeem}", id));
        boolean enabled = redeems.getBoolean(base + ".enabled", true);
        boolean permission = redeems.getBoolean(base + ".permission-required", true);
        boolean armor = redeems.getBoolean(base + ".include-armor", true);
        boolean offhand = redeems.getBoolean(base + ".include-offhand", true);
        put(inv, 10, enabled ? Material.LIME_DYE : Material.GRAY_DYE, enabled ? "&aEnabled" : "&cDisabled",
                "&7Toggle this redeem.");
        put(inv, 12, Material.CHEST, "&6Reward Items Editor", "&7Manage saved reward stacks.", "&eClick to open.");
        put(inv, 14, Material.CLOCK, "&eCooldown", "&7Current: &f" + formatTime(redeems.getLong(base + ".cooldown-seconds", 0)),
                "&7Click and enter seconds in chat.");
        put(inv, 16, Material.PAPER, "&bMax Claims Per Player",
                "&7Current: &f" + (redeems.getInt(base + ".max-claims", 0) == 0 ? "Unlimited" : redeems.getInt(base + ".max-claims")),
                "&7Enter 0 for unlimited.");
        put(inv, 20, permission ? Material.NAME_TAG : Material.LEVER,
                "&dPermission Check: " + (permission ? "&aON" : "&cOFF"),
                "&7Node: &f" + redeems.getString(base + ".permission", "redeem." + id),
                "&eLeft click to toggle; right click to edit node.");
        put(inv, 22, armor ? Material.DIAMOND_CHESTPLATE : Material.LEATHER_CHESTPLATE,
                "&bCopy Armor: " + (armor ? "&aON" : "&cOFF"), "&7Include equipped armor in rewards.");
        put(inv, 24, offhand ? Material.SHIELD : Material.STICK,
                "&bCopy Offhand: " + (offhand ? "&aON" : "&cOFF"), "&7Include offhand item in rewards.");
        put(inv, 30, Material.NAME_TAG, "&6Edit Redeem Command", "&7Current: &f/redeem " + id,
                "&eClick to rename this redeem.");
        put(inv, 32, Material.TNT, "&cDelete Redeem", "&7Permanently delete this redeem and its history.",
                "&cClick, then type DELETE.");
        put(inv, 34, Material.ENDER_EYE, "&bPreview Redeem", "&7View the saved rewards without claiming them.",
                "&eClick to preview.");
        put(inv, 49, Material.ARROW, "&7Back", "&7Return to redeem list.");
        player.openInventory(inv);
    }

    private void openPreview(Player player, String id) {
        String base = "redeems." + id;
        if (!validId(id) || !redeems.contains(base)) { send(player, "redeem-not-found", "redeem", id); return; }
        List<ItemStack> rewards = getRewards(id);
        Inventory inv = createMenu(player, "preview", id, 0, 54,
                getConfig().getString("menus.preview.title", "&8Redeem Preview &7» &6{redeem}").replace("{redeem}", id));
        for (int i = 0; i < Math.min(45, rewards.size()); i++) {
            ItemStack display = rewards.get(i).clone();
            ItemMeta meta = display.getItemMeta();
            if (meta != null) {
                List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                lore.add(color("&8Preview only - not claimed"));
                meta.setLore(lore);
                display.setItemMeta(meta);
            }
            inv.setItem(i, display);
        }
        put(inv, 49, Material.BARRIER, "&cClose Preview", "&7No rewards have been claimed.");
        put(inv, 53, Material.PAPER, "&6Reward Stacks: " + rewards.size(), "&7This is a read-only preview.");
        player.openInventory(inv);
    }

    private void openItems(Player player, String id) {
        Inventory inv = createMenu(player, "items", id, 0, 54,
                getConfig().getString("menus.items.title", "&8Rewards &7» &6{redeem}").replace("{redeem}", id));
        List<ItemStack> rewards = getRewards(id);
        for (int i = 0; i < Math.min(45, rewards.size()); i++) {
            ItemStack display = rewards.get(i).clone();
            ItemMeta meta = display.getItemMeta();
            if (meta != null) {
                List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                lore.add(color("&cClick to remove this reward stack."));
                meta.setLore(lore); display.setItemMeta(meta);
            }
            inv.setItem(i, display);
        }
        put(inv, 45, Material.CHEST, "&aCopy Current Inventory", "&7Replace rewards with your inventory.",
                "&7Armor/offhand follow their toggles.", "&eClick to copy.");
        put(inv, 46, Material.ITEM_FRAME, "&bAdd Main-Hand Item", "&7Add one copy of the item in your main hand.",
                "&eClick to add.");
        put(inv, 47, Material.BARRIER, "&cClear All Rewards", "&7Remove every saved reward stack.");
        put(inv, 49, Material.ARROW, "&7Back", "&7Return to redeem settings.");
        put(inv, 53, Material.PAPER, "&6Reward Stacks: " + rewards.size(),
                "&7Click a reward item to remove it.");
        player.openInventory(inv);
    }

    private ItemStack makeItem(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(color(name));
            meta.setLore(lore.stream().map(this::color).toList());
            item.setItemMeta(meta);
        }
        return item;
    }
    private void put(Inventory inv, int slot, Material material, String name, String... lore) {
        inv.setItem(slot, makeItem(material, name, Arrays.asList(lore)));
    }

    @EventHandler public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof MenuHolder holder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        switch (holder.type) {
            case "main" -> {
                if (slot == 48) { player.closeInventory(); return; }
                if (slot == 45) { openMain(player, holder.page - 1); return; }
                if (slot == 53) { openMain(player, holder.page + 1); return; }
                for (int i = 0; i < MAIN_SLOTS.length; i++) {
                    if (MAIN_SLOTS[i] == slot) {
                        List<String> ids = new ArrayList<>();
                        ConfigurationSection section = redeems.getConfigurationSection("redeems");
                        if (section != null) ids.addAll(section.getKeys(false));
                        Collections.sort(ids);
                        int index = holder.page * MAIN_SLOTS.length + i;
                        if (index < ids.size()) openDetail(player, ids.get(index));
                        return;
                    }
                }
            }
            case "detail" -> handleDetailClick(player, holder.redeem, slot, event.isRightClick());
            case "items" -> handleItemsClick(player, holder.redeem, slot, event.isRightClick());
            case "preview" -> { if (slot == 49) player.closeInventory(); }
        }
    }

    private void handleDetailClick(Player player, String id, int slot, boolean rightClick) {
        String base = "redeems." + id;
        switch (slot) {
            case 10 -> redeems.set(base + ".enabled", !redeems.getBoolean(base + ".enabled", true));
            case 12 -> { openItems(player, id); return; }
            case 14 -> { prompt(player, "cooldown:" + id, "prompt-cooldown"); return; }
            case 16 -> { prompt(player, "limit:" + id, "prompt-limit"); return; }
            case 20 -> {
                if (rightClick) { prompt(player, "permission:" + id, "prompt-permission"); return; }
                redeems.set(base + ".permission-required", !redeems.getBoolean(base + ".permission-required", true));
            }
            case 22 -> redeems.set(base + ".include-armor", !redeems.getBoolean(base + ".include-armor", true));
            case 24 -> redeems.set(base + ".include-offhand", !redeems.getBoolean(base + ".include-offhand", true));
            case 30 -> { prompt(player, "rename:" + id, "prompt-rename"); return; }
            case 32 -> { prompt(player, "delete:" + id, "prompt-delete"); return; }
            case 34 -> { openPreview(player, id); return; }
            case 49 -> { openMain(player, 0); return; }
            default -> { return; }
        }
        saveRedeems(); openDetail(player, id);
    }

    private void handleItemsClick(Player player, String id, int slot, boolean rightClick) {
        if (slot == 45) { saveInventoryRewards(player, id); return; }
        if (slot == 46) {
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand == null || hand.getType().isAir()) { send(player, "empty-main-hand"); openItems(player, id); return; }
            List<ItemStack> rewards = getRewards(id);
            if (rewards.size() >= 45) { send(player, "too-many-reward-stacks"); openItems(player, id); return; }
            rewards.add(hand.clone());
            redeems.set("redeems." + id + ".rewards", rewards);
            saveRedeems(); send(player, "reward-added", "redeem", id); openItems(player, id); return;
        }
        if (slot == 47) {
            redeems.set("redeems." + id + ".rewards", new ArrayList<ItemStack>());
            saveRedeems(); send(player, "rewards-cleared", "redeem", id); openItems(player, id); return;
        }
        if (slot == 49) { openDetail(player, id); return; }
        if (slot >= 0 && slot < 45) {
            List<ItemStack> rewards = getRewards(id);
            if (slot < rewards.size()) {
                if (rightClick && rewards.get(slot).getAmount() > 1) {
                    rewards.get(slot).setAmount(rewards.get(slot).getAmount() - 1);
                    send(player, "reward-amount-decreased", "redeem", id);
                } else {
                    rewards.remove(slot);
                    send(player, "reward-removed", "redeem", id);
                }
                redeems.set("redeems." + id + ".rewards", rewards);
                saveRedeems();
                openItems(player, id);
            }
        }
    }

    private void saveInventoryRewards(Player player, String id) {
        List<ItemStack> rewards = new ArrayList<>();
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item != null && !item.getType().isAir()) rewards.add(item.clone());
        }
        if (getConfig().getBoolean("features.armor-copy", true)
                && redeems.getBoolean("redeems." + id + ".include-armor", true)) {
            for (ItemStack item : player.getInventory().getArmorContents()) {
                if (item != null && !item.getType().isAir()) rewards.add(item.clone());
            }
        }
        if (getConfig().getBoolean("features.offhand-copy", true)
                && redeems.getBoolean("redeems." + id + ".include-offhand", true)) {
            ItemStack offhand = player.getInventory().getItemInOffHand();
            if (offhand != null && !offhand.getType().isAir()) rewards.add(offhand.clone());
        }
        redeems.set("redeems." + id + ".rewards", rewards);
        saveRedeems();
        send(player, "items-saved", "redeem", id, "amount", String.valueOf(rewards.size()));
        openItems(player, id);
    }

    private void prompt(Player player, String action, String message) {
        pendingInput.put(player.getUniqueId(), action);
        player.closeInventory();
        send(player, message);
    }

    @EventHandler public void onChat(AsyncPlayerChatEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        String action = pendingInput.remove(uuid);
        if (action == null) return;
        event.setCancelled(true);
        String input = event.getMessage().trim();
        Bukkit.getScheduler().runTask(this, () -> processInput(uuid, action, input));
    }

    private void processInput(UUID uuid, String action, String input) {
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return;
        if (input.equalsIgnoreCase("cancel")) { send(player, "cancelled"); reopenForAction(player, action); return; }
        String[] parts = action.split(":", 2);
        if (parts.length != 2) return;
        String type = parts[0], id = parts[1];
        if (!redeems.contains("redeems." + id)) { openMain(player, 0); return; }
        if (type.equals("rename")) {
            String newId = normalize(input);
            if (!validId(newId) || redeems.contains("redeems." + newId)) {
                send(player, "invalid-name"); openDetail(player, id); return;
            }
            renameRedeem(player, id, newId); return;
        }
        if (type.equals("delete")) {
            if (!input.equalsIgnoreCase("DELETE")) { send(player, "delete-confirmation-failed"); openDetail(player, id); return; }
            deleteRedeem(player, id); openMain(player, 0); return;
        }
        if (type.equals("permission")) {
            if (input.length() > 128 || !input.matches("[A-Za-z0-9_.*-]+")) {
                send(player, "invalid-permission"); openDetail(player, id); return;
            }
            redeems.set("redeems." + id + ".permission", input);
            saveRedeems(); send(player, "setting-updated", "redeem", id, "setting", "permission");
            openDetail(player, id); return;
        }
        long number;
        try { number = Long.parseLong(input); }
        catch (NumberFormatException ex) { send(player, "invalid-number"); openDetail(player, id); return; }
        if (number < 0 || (type.equals("limit") && number > Integer.MAX_VALUE)) {
            send(player, "invalid-number"); openDetail(player, id); return;
        }
        String path = "redeems." + id + (type.equals("cooldown") ? ".cooldown-seconds" : ".max-claims");
        redeems.set(path, number); saveRedeems();
        send(player, "setting-updated", "redeem", id, "setting", type);
        openDetail(player, id);
    }

    private void reopenForAction(Player player, String action) {
        String[] parts = action.split(":", 2);
        if (parts.length == 2 && redeems.contains("redeems." + parts[1])) openDetail(player, parts[1]);
        else openMain(player, 0);
    }

    private void renameRedeem(CommandSender sender, String oldId, String newId) {
        String oldPath = "redeems." + oldId, newPath = "redeems." + newId;
        if (!validId(newId) || !redeems.contains(oldPath) || redeems.contains(newPath)) {
            send(sender, "rename-failed"); return;
        }
        ConfigurationSection section = redeems.getConfigurationSection(oldPath);
        if (section == null) return;
        for (Map.Entry<String, Object> entry : section.getValues(true).entrySet())
            redeems.set(newPath + "." + entry.getKey(), entry.getValue());
        if (Objects.equals(redeems.getString(newPath + ".permission"), "redeem." + oldId))
            redeems.set(newPath + ".permission", "redeem." + newId);
        redeems.set(oldPath, null);
        ConfigurationSection players = data.getConfigurationSection("players");
        if (players != null) for (String uuid : players.getKeys(false)) {
            String oldClaim = "players." + uuid + ".redeems." + oldId;
            ConfigurationSection history = data.getConfigurationSection(oldClaim);
            if (history != null) for (Map.Entry<String, Object> entry : history.getValues(true).entrySet())
                data.set("players." + uuid + ".redeems." + newId + "." + entry.getKey(), entry.getValue());
            data.set(oldClaim, null);
        }
        saveRedeems(); saveData(); send(sender, "rename-success", "redeem", newId);
        if (sender instanceof Player player) openDetail(player, newId);
    }

    private void deleteRedeem(CommandSender sender, String id) {
        if (!redeems.contains("redeems." + id)) { send(sender, "redeem-not-found", "redeem", id); return; }
        redeems.set("redeems." + id, null);
        ConfigurationSection players = data.getConfigurationSection("players");
        if (players != null) for (String uuid : players.getKeys(false))
            data.set("players." + uuid + ".redeems." + id, null);
        saveRedeems(); saveData(); send(sender, "redeem-deleted", "redeem", id);
    }

    private String formatTime(long seconds) {
        if (seconds <= 0) return "None";
        long days = seconds / 86400, hours = (seconds % 86400) / 3600;
        long minutes = (seconds % 3600) / 60, secs = seconds % 60;
        List<String> parts = new ArrayList<>();
        if (days > 0) parts.add(days + "d");
        if (hours > 0) parts.add(hours + "h");
        if (minutes > 0) parts.add(minutes + "m");
        if (secs > 0 && parts.size() < 2) parts.add(secs + "s");
        return String.join(" ", parts);
    }
    private void send(CommandSender sender, String key, String... replacements) {
        String message = getConfig().getString("messages." + key, "&cMissing message: " + key);
        for (int i = 0; i + 1 < replacements.length; i += 2)
            message = message.replace("{" + replacements[i] + "}", replacements[i + 1]);
        sender.sendMessage(color(getConfig().getString("messages.prefix", "") + message));
    }
    private String color(String text) { return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text); }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("redeem")) {
            if (args.length == 1) {
                List<String> choices = new ArrayList<>();
                if (isAdmin(sender)) choices.add("set");
                choices.add("preview");
                ConfigurationSection section = redeems.getConfigurationSection("redeems");
                if (section != null) choices.addAll(section.getKeys(false));
                return choices.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
            }
            return Collections.emptyList();
        }
        if (!isAdmin(sender)) return Collections.emptyList();
        if (args.length == 1) return List.of("gui", "reload", "rename", "delete", "cancel").stream()
                .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 2 && (args[0].equalsIgnoreCase("rename") || args[0].equalsIgnoreCase("delete"))) {
            ConfigurationSection section = redeems.getConfigurationSection("redeems");
            return section == null ? Collections.emptyList() : section.getKeys(false).stream()
                    .filter(s -> s.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        }
        return Collections.emptyList();
    }

    @Override public void onDisable() {
        if (redeems != null) saveRedeems();
        if (data != null) saveData();
        pendingInput.clear();
    }
}
