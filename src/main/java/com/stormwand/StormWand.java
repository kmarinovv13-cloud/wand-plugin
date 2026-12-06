package com.stormwand;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class StormWand extends JavaPlugin implements Listener, TabExecutor {

    // Same key as before, so wands you already handed out keep working.
    private static final NamespacedKey WAND_KEY = new NamespacedKey("stormwand", "storm_wand");

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final Map<UUID, Long> cooldowns = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this, this);

        if (getCommand("stormwand") != null) {
            getCommand("stormwand").setExecutor(this);
            getCommand("stormwand").setTabCompleter(this);
        } else {
            getLogger().severe("Command 'stormwand' is missing from plugin.yml.");
        }

        getLogger().info("StormWand enabled.");
    }

    @Override
    public void onDisable() {
        cooldowns.clear();
        getLogger().info("StormWand disabled.");
    }

    // ------------------------------------------------------------------
    // Commands
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            send(sender, "<aqua>StormWand commands:");
            send(sender, "<gray>/stormwand give [player]");
            send(sender, "<gray>/stormwand reload");
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                if (!sender.hasPermission("stormwand.reload")) {
                    send(sender, "<red>You do not have permission.");
                    return true;
                }
                reloadConfig();
                send(sender, "<green>StormWand configuration reloaded.");
            }
            case "give" -> {
                if (!sender.hasPermission("stormwand.give")) {
                    send(sender, "<red>You do not have permission.");
                    return true;
                }

                Player target;
                if (args.length >= 2) {
                    target = Bukkit.getPlayerExact(args[1]);
                    if (target == null) {
                        send(sender, "<red>That player must be online.");
                        return true;
                    }
                } else if (sender instanceof Player self) {
                    target = self;
                } else {
                    send(sender, "<red>Usage: /stormwand give <player>");
                    return true;
                }

                Map<Integer, ItemStack> leftover = target.getInventory().addItem(createWand());
                for (ItemStack item : leftover.values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), item);
                }

                send(sender, "<green>Gave a Storm Wand to " + target.getName() + ".");
                if (!target.equals(sender)) {
                    send(target, "<aqua>You received a Storm Wand!");
                }
            }
            default -> send(sender, "<red>Unknown subcommand.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            String typed = args[0].toLowerCase(Locale.ROOT);
            if (sender.hasPermission("stormwand.give") && "give".startsWith(typed)) out.add("give");
            if (sender.hasPermission("stormwand.reload") && "reload".startsWith(typed)) out.add("reload");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("give") && sender.hasPermission("stormwand.give")) {
            String typed = args[1].toLowerCase(Locale.ROOT);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(typed)) out.add(p.getName());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // The wand item
    // ------------------------------------------------------------------

    private ItemStack createWand() {
        String materialName = getConfig().getString("wand.material", "BLAZE_ROD");
        Material material = Material.matchMaterial(materialName);
        if (material == null || material.isAir()) {
            getLogger().warning("Invalid wand.material '" + materialName + "', using BLAZE_ROD.");
            material = Material.BLAZE_ROD;
        }

        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        meta.getPersistentDataContainer().set(WAND_KEY, PersistentDataType.BYTE, (byte) 1);

        String name = getConfig().getString("wand.name", "");
        if (!name.isBlank()) {
            meta.displayName(MM.deserialize(name).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }

        List<String> loreLines = getConfig().getStringList("wand.lore");
        if (!loreLines.isEmpty()) {
            List<Component> lore = new ArrayList<>();
            for (String line : loreLines) {
                if (line.isBlank()) continue;
                lore.add(MM.deserialize(line).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            }
            meta.lore(lore);
        }

        if (getConfig().getBoolean("wand.glow", true)) {
            meta.setEnchantmentGlintOverride(true);
        }

        int modelData = getConfig().getInt("wand.custom-model-data", 0);
        if (modelData > 0) {
            meta.setCustomModelData(modelData);
        }

        String itemModel = getConfig().getString("wand.item-model", "");
        if (!itemModel.isBlank()) {
            NamespacedKey modelKey = NamespacedKey.fromString(itemModel);
            if (modelKey != null) {
                meta.setItemModel(modelKey);
            } else {
                getLogger().warning("Invalid wand.item-model key: " + itemModel);
            }
        }

        item.setItemMeta(meta);
        return item;
    }

    private boolean isWand(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(WAND_KEY, PersistentDataType.BYTE);
    }

    // ------------------------------------------------------------------
    // Using the wand
    // ------------------------------------------------------------------

    @EventHandler
    public void onWandUse(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        EquipmentSlot hand = event.getHand();
        if (hand == null) return;

        Player player = event.getPlayer();

        // The event fires once per hand. If the main hand holds a wand, let the
        // main-hand event handle it so the wand doesn't fire twice.
        if (hand == EquipmentSlot.OFF_HAND && isWand(player.getInventory().getItemInMainHand())) {
            return;
        }

        if (!isWand(event.getItem())) {
            return;
        }

        event.setCancelled(true);
        cast(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cooldowns.remove(event.getPlayer().getUniqueId());
    }

    private void cast(Player player) {
        if (!player.hasPermission("stormwand.use")) {
            send(player, "<red>You do not have permission to use this wand.");
            return;
        }

        long now = System.currentTimeMillis();
        long readyAt = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < readyAt) {
            long secondsLeft = (readyAt - now + 999L) / 1000L;
            String msg = getConfig().getString("messages.on-cooldown", "<red>Storm Wand recharging: <yellow><seconds>s");
            send(player, msg.replace("<seconds>", String.valueOf(secondsLeft)));
            return;
        }

        double range = getConfig().getDouble("range", 30.0);
        LivingEntity target = findTarget(player, range);
        long cooldownMillis = getConfig().getLong("cooldown-seconds", 60) * 1000L;

        if (target == null) {
            if (getConfig().getBoolean("require-target", true)) {
                send(player, getConfig().getString("messages.no-target", "<gray>No target in range."));
                return;
            }
            // No target, but require-target is off: wielder still gets the buffs.
            applyEffects(player, "self-effects");
            cooldowns.put(player.getUniqueId(), now + cooldownMillis);
            send(player, getConfig().getString("messages.cast", "<aqua>Storm Wand cast!"));
            return;
        }

        // 1) Lightning: several strikes, spaced out (default 4 strikes, 10 ticks = 0.5s apart)
        startLightningBarrage(player, target);

        // 2) Debuffs on the target, 3) buffs on the wielder (applied right away)
        applyEffects(target, "target-effects");
        applyEffects(player, "self-effects");

        cooldowns.put(player.getUniqueId(), now + cooldownMillis);
        send(player, getConfig().getString("messages.cast", "<aqua>Storm Wand cast!"));
    }

    private void startLightningBarrage(Player caster, LivingEntity target) {
        final int strikes = Math.max(1, getConfig().getInt("lightning.strikes", 4));
        final long intervalTicks = Math.max(1L, getConfig().getLong("lightning.interval-ticks", 10L));
        final boolean realLightning = getConfig().getBoolean("lightning.real-lightning", false);
        final double damage = getConfig().getDouble("lightning.damage", 4.0);

        new BukkitRunnable() {
            int count = 0;

            @Override
            public void run() {
                // Stop if the target died, logged out, or went away.
                if (!target.isValid() || target.isDead()) {
                    cancel();
                    return;
                }

                Location where = target.getLocation();
                if (realLightning) {
                    where.getWorld().strikeLightning(where);
                } else {
                    where.getWorld().strikeLightningEffect(where);
                    if (damage > 0.0) {
                        // Reset hit-immunity so every strike actually deals damage.
                        target.setNoDamageTicks(0);
                        target.damage(damage, caster);
                    }
                }

                count++;
                if (count >= strikes) {
                    cancel();
                }
            }
        }.runTaskTimer(this, 0L, intervalTicks);
    }

    private LivingEntity findTarget(Player player, double range) {
        boolean affectPlayers = getConfig().getBoolean("affect-players", true);
        boolean affectMobs = getConfig().getBoolean("affect-mobs", true);

        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection();

        RayTraceResult entityHit = player.getWorld().rayTraceEntities(
                eye,
                direction,
                range,
                0.3,
                entity -> {
                    if (!(entity instanceof LivingEntity) || entity.equals(player)) return false;
                    if (entity instanceof Player other) {
                        return affectPlayers && other.getGameMode() != GameMode.SPECTATOR;
                    }
                    return affectMobs;
                }
        );

        if (entityHit == null || !(entityHit.getHitEntity() instanceof LivingEntity target)) {
            return null;
        }

        // Don't allow hitting targets through walls.
        RayTraceResult blockHit = player.getWorld().rayTraceBlocks(
                eye, direction, range, FluidCollisionMode.NEVER, true
        );
        if (blockHit != null) {
            double blockDistance = eye.toVector().distance(blockHit.getHitPosition());
            double entityDistance = eye.toVector().distance(entityHit.getHitPosition());
            if (blockDistance < entityDistance) {
                return null;
            }
        }

        return target;
    }

    /**
     * Applies every effect listed under the given config section (self-effects or
     * target-effects). Keys are vanilla effect names, so you can add any effect
     * in config.yml without touching the code.
     */
    private void applyEffects(LivingEntity entity, String path) {
        ConfigurationSection section = getConfig().getConfigurationSection(path);
        if (section == null) return;

        for (String key : section.getKeys(false)) {
            NamespacedKey effectKey = NamespacedKey.fromString("minecraft:" + key.toLowerCase(Locale.ROOT));
            PotionEffectType type = effectKey == null ? null : PotionEffectType.getByKey(effectKey);
            if (type == null) {
                getLogger().warning("Unknown potion effect '" + key + "' in " + path + ", skipping.");
                continue;
            }

            int durationSeconds = section.getInt(key + ".duration-seconds", 10);
            int level = Math.max(1, section.getInt(key + ".level", 1));

            entity.addPotionEffect(new PotionEffect(type, durationSeconds * 20, level - 1, false, false, true));
        }
    }

    // ------------------------------------------------------------------
    // Messages (MiniMessage)
    // ------------------------------------------------------------------

    private void send(CommandSender to, String miniMessage) {
        to.sendMessage(MM.deserialize(miniMessage));
    }
}
