package ru.server.jukeboxholograms;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Jukebox;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.Location;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Personal background radio using the sound events from the server resource pack. */
public final class MusicManager implements Listener, CommandExecutor {

    private static final int JUKEBOX_RADIUS = 32;
    private static final double JUKEBOX_RADIUS_SQUARED = JUKEBOX_RADIUS * JUKEBOX_RADIUS;
    private static final int MENU_SIZE = 54;
    private static final int[] SONG_SLOTS = {10, 11, 12, 13, 14, 15, 16, 17};

    /* Durations are copied from the user's WinterUpdate_Jukebox_Datapack_26.3 files. */
    private static final List<Track> TRACKS = List.of(
            new Track("13", "Aiobahn +81, DEMONDICE — DEMON'S SHOT", "minecraft:music_disc.13", 255.3, "13"),
            new Track("cat", "FLAVOR FOLEY — BUTCHER VANITY", "minecraft:music_disc.cat", 187.7, "CAT"),
            new Track("mellohi", "Dean Martin — Let It Snow!", "minecraft:music_disc.mellohi", 117.55, "MELLOHI"),
            new Track("stal", "Frank Sinatra — Jingle Bells", "minecraft:music_disc.stal", 125.9, "STAL"),
            new Track("ward", "Валентина Толкунова — Кабы не было зимы", "minecraft:music_disc.ward", 43.75, "WARD"),
            new Track("11", "Би-2 — Christmas", "minecraft:music_disc.11", 231.7, "11"),
            new Track("5", "DCIMittons — Hollow Knight", "minecraft:music_disc.5", 96.95, "5"),
            new Track("relic", "Toby Fox — MEGALOVANIA", "minecraft:music_disc.relic", 156.1, "RELIC")
    );

    private final JavaPlugin plugin;
    private final Map<UUID, MusicSettings> settingsByPlayer = new HashMap<>();
    private final File dataFile;
    private YamlConfiguration data;

    public MusicManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "player-data.yml");
    }

    public void enable() {
        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
            plugin.getLogger().warning("Could not create plugin data folder.");
        }
        data = YamlConfiguration.loadConfiguration(dataFile);

        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        if (plugin.getCommand("music") != null) {
            plugin.getCommand("music").setExecutor(this);
        } else {
            plugin.getLogger().severe("Command 'music' is missing from plugin.yml.");
        }

        // Poll twice per second: enough for a responsive 32-block jukebox boundary
        // without scanning nearby chunks every server tick.
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickPlayers, 10L, 10L);
        plugin.getLogger().info("Personal background music enabled (8 tracks).");
    }

    public void disable() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            MusicSettings settings = settingsByPlayer.get(player.getUniqueId());
            if (settings != null) {
                stopCurrent(player, settings);
                saveSettings(player.getUniqueId(), settings);
            }
        }
        saveData();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Эта команда доступна только игроку.");
            return true;
        }

        MusicSettings settings = getSettings(player);
        if (args.length == 0) {
            openMenu(player);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "on" -> {
                settings.enabled = true;
                saveSettings(player.getUniqueId(), settings);
                player.sendMessage(Component.text("Фоновая музыка включена.", NamedTextColor.GREEN));
                updatePlayer(player, settings);
            }
            case "off" -> {
                settings.enabled = false;
                stopCurrent(player, settings);
                saveSettings(player.getUniqueId(), settings);
                player.sendMessage(Component.text("Фоновая музыка выключена.", NamedTextColor.YELLOW));
            }
            case "next" -> {
                if (isNearPlayingJukebox(player)) {
                    player.sendMessage(Component.text("Рядом играет проигрыватель. Фоновая музыка сейчас приостановлена.", NamedTextColor.YELLOW));
                } else if (!settings.enabled || selectedTracks(settings).isEmpty()) {
                    player.sendMessage(Component.text("Включи музыку и выбери хотя бы одну композицию в /music.", NamedTextColor.YELLOW));
                } else {
                    playNext(player, settings);
                }
            }
            default -> player.sendMessage(Component.text("Использование: /music [on|off|next]", NamedTextColor.GRAY));
        }
        return true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        // Let the client finish joining and receive the resource pack before starting audio.
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                updatePlayer(player, getSettings(player));
            }
        }, 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        MusicSettings settings = settingsByPlayer.remove(uuid);
        if (settings != null) {
            stopCurrent(event.getPlayer(), settings);
            saveSettings(uuid, settings);
        }
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof MusicMenuHolder holder)) {
            return;
        }

        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || !holder.owner.equals(player.getUniqueId())
                || event.getClickedInventory() != top) {
            return;
        }

        MusicSettings settings = getSettings(player);
        int slot = event.getRawSlot();

        if (slot >= 10 && slot <= 17) {
            Track track = TRACKS.get(slot - 10);
            if (settings.selected.contains(track.id())) {
                settings.selected.remove(track.id());
            } else {
                settings.selected.add(track.id());
            }

            if (settings.currentSongId != null && !settings.selected.contains(settings.currentSongId)) {
                stopCurrent(player, settings);
                updatePlayer(player, settings);
            } else if (settings.currentSongId == null) {
                updatePlayer(player, settings);
            }
            saveSettings(player.getUniqueId(), settings);
            refreshMenu(top, settings);
            return;
        }

        switch (slot) {
            case 29 -> {
                settings.enabled = !settings.enabled;
                if (!settings.enabled) {
                    stopCurrent(player, settings);
                } else {
                    updatePlayer(player, settings);
                }
            }
            case 31 -> settings.volumePercent = Math.max(0, settings.volumePercent - 10);
            case 33 -> settings.volumePercent = Math.min(100, settings.volumePercent + 10);
            case 35 -> settings.shuffle = !settings.shuffle;
            case 40 -> {
                if (isNearPlayingJukebox(player)) {
                    player.sendMessage(Component.text("Рядом играет проигрыватель — фоновая музыка приостановлена.", NamedTextColor.YELLOW));
                } else if (settings.enabled && !selectedTracks(settings).isEmpty()) {
                    playNext(player, settings);
                } else {
                    player.sendMessage(Component.text("Включи музыку и выбери хотя бы одну композицию.", NamedTextColor.YELLOW));
                }
            }
            case 49 -> {
                player.closeInventory();
                return;
            }
            default -> {
                return;
            }
        }

        if (settings.volumePercent <= 0) {
            stopCurrent(player, settings);
        } else if (settings.enabled && settings.currentSongId == null && !isNearPlayingJukebox(player)) {
            updatePlayer(player, settings);
        }

        saveSettings(player.getUniqueId(), settings);
        refreshMenu(top, settings);
    }

    private void tickPlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            updatePlayer(player, getSettings(player));
        }
    }

    private void updatePlayer(Player player, MusicSettings settings) {
        boolean nearJukebox = isNearPlayingJukebox(player);
        if (nearJukebox) {
            if (settings.currentSongId != null) {
                stopCurrent(player, settings);
            }
            settings.suspendedByJukebox = true;
            return;
        }

        if (settings.suspendedByJukebox) {
            settings.suspendedByJukebox = false;
            // Client sound packets cannot resume at an offset; continue with the next track.
        }

        if (!settings.enabled || settings.volumePercent <= 0 || selectedTracks(settings).isEmpty()) {
            stopCurrent(player, settings);
            return;
        }

        if (settings.currentSongId == null || System.currentTimeMillis() >= settings.endsAtMillis) {
            playNext(player, settings);
        }
    }

    private void playNext(Player player, MusicSettings settings) {
        List<Track> available = selectedTracks(settings);
        if (available.isEmpty() || !settings.enabled || settings.volumePercent <= 0) {
            stopCurrent(player, settings);
            return;
        }

        stopCurrent(player, settings);

        Track next;
        if (settings.shuffle) {
            List<Track> candidates = new ArrayList<>(available);
            if (candidates.size() > 1 && settings.lastSongId != null) {
                candidates.removeIf(track -> track.id().equals(settings.lastSongId));
            }
            next = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        } else {
            if (settings.sequentialIndex >= available.size()) {
                settings.sequentialIndex = 0;
            }
            next = available.get(settings.sequentialIndex);
            settings.sequentialIndex = (settings.sequentialIndex + 1) % available.size();
        }

        settings.currentSongId = next.id();
        settings.lastSongId = next.id();
        settings.endsAtMillis = System.currentTimeMillis() + (long) (next.lengthSeconds() * 1000.0);

        player.playSound(
                player.getLocation(),
                next.soundEvent(),
                SoundCategory.MUSIC,
                settings.volumePercent / 100.0f,
                1.0f
        );
    }

    private void stopCurrent(Player player, MusicSettings settings) {
        if (settings.currentSongId == null) {
            return;
        }
        Track current = findTrack(settings.currentSongId);
        if (current != null) {
            player.stopSound(current.soundEvent(), SoundCategory.MUSIC);
        }
        settings.currentSongId = null;
        settings.endsAtMillis = 0L;
    }

    /** Checks only already-loaded chunks; this method never forces chunk loads. */
    private boolean isNearPlayingJukebox(Player player) {
        Location playerLocation = player.getLocation();
        World world = player.getWorld();
        int minChunkX = (playerLocation.getBlockX() - JUKEBOX_RADIUS) >> 4;
        int maxChunkX = (playerLocation.getBlockX() + JUKEBOX_RADIUS) >> 4;
        int minChunkZ = (playerLocation.getBlockZ() - JUKEBOX_RADIUS) >> 4;
        int maxChunkZ = (playerLocation.getBlockZ() + JUKEBOX_RADIUS) >> 4;

        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (!world.isChunkLoaded(chunkX, chunkZ)) {
                    continue;
                }
                Chunk chunk = world.getChunkAt(chunkX, chunkZ);
                for (BlockState state : chunk.getTileEntities()) {
                    if (state instanceof Jukebox jukebox && jukebox.isPlaying()
                            && jukebox.getLocation().distanceSquared(playerLocation) <= JUKEBOX_RADIUS_SQUARED) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private List<Track> selectedTracks(MusicSettings settings) {
        return TRACKS.stream().filter(track -> settings.selected.contains(track.id())).toList();
    }

    private MusicSettings getSettings(Player player) {
        return settingsByPlayer.computeIfAbsent(player.getUniqueId(), uuid -> {
            String path = "players." + uuid;
            MusicSettings settings = new MusicSettings();
            settings.enabled = data.getBoolean(path + ".enabled", true);
            settings.volumePercent = Math.max(0, Math.min(100, data.getInt(path + ".volume", 50)));
            settings.shuffle = data.getBoolean(path + ".shuffle", true);

            if (data.contains(path + ".songs")) {
                settings.selected.addAll(data.getStringList(path + ".songs"));
            } else {
                for (Track track : TRACKS) {
                    settings.selected.add(track.id());
                }
            }
            return settings;
        });
    }

    private void saveSettings(UUID uuid, MusicSettings settings) {
        String path = "players." + uuid;
        data.set(path + ".enabled", settings.enabled);
        data.set(path + ".volume", settings.volumePercent);
        data.set(path + ".shuffle", settings.shuffle);
        List<String> selected = new ArrayList<>();
        for (Track track : TRACKS) {
            if (settings.selected.contains(track.id())) {
                selected.add(track.id());
            }
        }
        data.set(path + ".songs", selected);
        saveData();
    }

    private void saveData() {
        try {
            data.save(dataFile);
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save player music settings: " + exception.getMessage());
        }
    }

    private void openMenu(Player player) {
        MusicMenuHolder holder = new MusicMenuHolder(player.getUniqueId());
        Inventory inventory = Bukkit.createInventory(
                holder,
                MENU_SIZE,
                Component.text("♫ Настройки музыки", NamedTextColor.GOLD)
        );
        holder.inventory = inventory;
        refreshMenu(inventory, getSettings(player));
        player.openInventory(inventory);
    }

    private void refreshMenu(Inventory inventory, MusicSettings settings) {
        inventory.clear();
        ItemStack filler = makeItem(Material.GRAY_STAINED_GLASS_PANE, " ", NamedTextColor.DARK_GRAY,
                List.of(Component.text("Персональное радио", NamedTextColor.GRAY)));
        for (int slot = 0; slot < MENU_SIZE; slot++) {
            inventory.setItem(slot, filler);
        }

        for (int i = 0; i < TRACKS.size(); i++) {
            Track track = TRACKS.get(i);
            boolean selected = settings.selected.contains(track.id());
            Material icon = Material.matchMaterial("MUSIC_DISC_" + track.discMaterial());
            if (icon == null) {
                icon = Material.MUSIC_DISC_13;
            }
            String prefix = selected ? "✓ " : "✗ ";
            NamedTextColor color = selected ? NamedTextColor.GREEN : NamedTextColor.RED;
            inventory.setItem(SONG_SLOTS[i], makeItem(icon, prefix + track.title(), color, List.of(
                    Component.text(selected ? "Нажми, чтобы убрать из радио" : "Нажми, чтобы добавить в радио", NamedTextColor.GRAY),
                    Component.text("Длительность: " + formatDuration(track.lengthSeconds()), NamedTextColor.DARK_GRAY)
            )));
        }

        inventory.setItem(4, makeItem(Material.JUKEBOX, "Текущее радио", NamedTextColor.GOLD, List.of(
                Component.text(currentTrackName(settings), NamedTextColor.WHITE),
                Component.text("Выбрано песен: " + settings.selected.size() + "/8", NamedTextColor.GRAY)
        )));

        inventory.setItem(29, makeItem(
                settings.enabled ? Material.LIME_DYE : Material.GRAY_DYE,
                settings.enabled ? "Музыка: ВКЛЮЧЕНА" : "Музыка: ВЫКЛЮЧЕНА",
                settings.enabled ? NamedTextColor.GREEN : NamedTextColor.RED,
                List.of(Component.text("Нажми, чтобы переключить", NamedTextColor.GRAY))
        ));
        inventory.setItem(31, makeItem(Material.REDSTONE, "Громкость −10%", NamedTextColor.YELLOW,
                List.of(Component.text("Текущая громкость: " + settings.volumePercent + "%", NamedTextColor.GRAY))));
        inventory.setItem(32, makeItem(Material.NOTE_BLOCK, "Громкость: " + settings.volumePercent + "%", NamedTextColor.GOLD,
                List.of(Component.text("Изменение применяется к следующей песне", NamedTextColor.GRAY),
                        Component.text("Также учитывается настройка Music в Minecraft", NamedTextColor.DARK_GRAY))));
        inventory.setItem(33, makeItem(Material.GLOWSTONE_DUST, "Громкость +10%", NamedTextColor.YELLOW,
                List.of(Component.text("Текущая громкость: " + settings.volumePercent + "%", NamedTextColor.GRAY))));
        inventory.setItem(35, makeItem(settings.shuffle ? Material.COMPASS : Material.CLOCK,
                settings.shuffle ? "Порядок: СЛУЧАЙНЫЙ" : "Порядок: ПО СПИСКУ",
                NamedTextColor.AQUA,
                List.of(Component.text("Нажми, чтобы переключить", NamedTextColor.GRAY),
                        Component.text("В случайном режиме нет повторов подряд", NamedTextColor.DARK_GRAY))));
        inventory.setItem(40, makeItem(Material.MUSIC_DISC_13, "Следующая песня", NamedTextColor.GREEN,
                List.of(Component.text("Нажми, чтобы переключить трек", NamedTextColor.GRAY))));
        inventory.setItem(49, makeItem(Material.BARRIER, "Закрыть", NamedTextColor.RED,
                List.of(Component.text("Закрыть меню", NamedTextColor.GRAY))));
    }

    private ItemStack makeItem(Material material, String name, NamedTextColor color, List<Component> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, color));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private String currentTrackName(MusicSettings settings) {
        if (settings.currentSongId == null) {
            return settings.enabled ? "Ожидание воспроизведения" : "Музыка отключена";
        }
        Track track = findTrack(settings.currentSongId);
        return track == null ? "Неизвестная композиция" : track.title();
    }

    private Track findTrack(String id) {
        for (Track track : TRACKS) {
            if (track.id().equals(id)) {
                return track;
            }
        }
        return null;
    }

    private String formatDuration(double seconds) {
        int total = (int) Math.round(seconds);
        return String.format("%d:%02d", total / 60, total % 60);
    }

    private record Track(String id, String title, String soundEvent, double lengthSeconds, String discMaterial) { }

    private static final class MusicSettings {
        private boolean enabled = true;
        private int volumePercent = 50;
        private boolean shuffle = true;
        private final Set<String> selected = new HashSet<>();
        private String currentSongId;
        private String lastSongId;
        private long endsAtMillis;
        private int sequentialIndex;
        private boolean suspendedByJukebox;
    }

    private static final class MusicMenuHolder implements InventoryHolder {
        private final UUID owner;
        private Inventory inventory;

        private MusicMenuHolder(UUID owner) {
            this.owner = owner;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
