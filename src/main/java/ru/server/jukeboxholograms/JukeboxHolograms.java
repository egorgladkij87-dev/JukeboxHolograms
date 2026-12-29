package ru.server.jukeboxholograms;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Jukebox;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class JukeboxHolograms extends JavaPlugin implements Listener {

    private NamespacedKey markerKey;
    private NamespacedKey sourceKey;
    private MusicManager musicManager;

    private static final String MARKER = "jukebox_replacement_notice";

    // Последняя голограмма, которую видит каждый игрок.
    private final Map<UUID, TextDisplay> visibleDisplays = new HashMap<>();

    @Override
    public void onEnable() {
        markerKey = new NamespacedKey(this, "marker");
        sourceKey = new NamespacedKey(this, "source");

        getServer().getPluginManager().registerEvents(this, this);

        musicManager = new MusicManager(this);
        musicManager.enable();

        Bukkit.getScheduler().runTask(this, () -> {
            for (World world : Bukkit.getWorlds()) {
                for (Chunk chunk : world.getLoadedChunks()) {
                    scanChunk(chunk);
                }
            }
            getLogger().info("Jukebox holograms initialized.");
        });

        // Проверяем, на какой проигрыватель смотрят игроки.
        Bukkit.getScheduler().runTaskTimer(
                this,
                this::updatePlayerVisibility,
                1L,
                2L
        );
    }

    @Override
    public void onDisable() {
        if (musicManager != null) {
            musicManager.disable();
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        Bukkit.getScheduler().runTask(this, () -> {
            if (chunk.getWorld().isChunkLoaded(chunk.getX(), chunk.getZ())) {
                scanChunk(chunk);
            }
        });
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();

        if (block.getType() == Material.JUKEBOX) {
            Bukkit.getScheduler().runTask(this, () -> createIfMissing(block));
        }
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.getBlock().getType() == Material.JUKEBOX) {
            removeHologram(event.getBlock());
        }
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent event) {
        for (Block block : event.blockList()) {
            if (block.getType() == Material.JUKEBOX) {
                removeHologram(block);
            }
        }
    }

    @EventHandler
    public void onEntityExplode(EntityExplodeEvent event) {
        for (Block block : event.blockList()) {
            if (block.getType() == Material.JUKEBOX) {
                removeHologram(block);
            }
        }
    }

    private void scanChunk(Chunk chunk) {
        for (var state : chunk.getTileEntities()) {
            if (state instanceof Jukebox) {
                createIfMissing(state.getBlock());
            }
        }
    }

    private void createIfMissing(Block block) {
        if (block.getType() != Material.JUKEBOX) {
            return;
        }

        String source = sourceId(block);
        Location location = block.getLocation().add(0.5, 1.22, 0.5);
        for (Entity entity : block.getWorld().getNearbyEntities(
                location,
                0.8,
                2.0,
                0.8,
                e -> e instanceof TextDisplay
                        && MARKER.equals(e.getPersistentDataContainer()
                        .get(markerKey, PersistentDataType.STRING))
                        && source.equals(e.getPersistentDataContainer()
                        .get(sourceKey, PersistentDataType.STRING)))) {
            TextDisplay display = (TextDisplay) entity;
            configureDisplay(display);
            return;
        }

        block.getWorld().spawn(location, TextDisplay.class, display -> {
            display.text(buildNotice());
            configureDisplay(display);

            display.getPersistentDataContainer().set(
                    markerKey,
                    PersistentDataType.STRING,
                    MARKER
            );
            display.getPersistentDataContainer().set(
                    sourceKey,
                    PersistentDataType.STRING,
                    source
            );
        });
    }

    private void configureDisplay(TextDisplay display) {
        display.setBillboard(Display.Billboard.CENTER);
        display.setAlignment(TextDisplay.TextAlignment.CENTER);
        display.setSeeThrough(true);
        display.setShadowed(true);
        display.setDefaultBackground(false);
        display.setLineWidth(700);
        display.setPersistent(true);
        display.setInvulnerable(true);
        display.setSilent(true);
        display.setGravity(false);
        // Уменьшаем размер текста.
        display.setTransformation(new Transformation(
                new Vector3f(0, 0, 0),
                new Quaternionf(),
                new Vector3f(0.65f, 0.65f, 0.65f),
                new Quaternionf()
        ));

        // По умолчанию голограмма невидима для всех.
        display.setVisibleByDefault(false);
    }

    private void updatePlayerVisibility() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            // Проверяем блок, на который смотрит игрок.
            Block target = player.getTargetBlockExact(6);
            TextDisplay newDisplay = null;

            if (target != null && target.getType() == Material.JUKEBOX) {
                String source = sourceId(target);
                Location location = target.getLocation().add(0.5, 1.22, 0.5);
                for (Entity entity : target.getWorld().getNearbyEntities(
                        location,
                        0.8,
                        2.0,
                        0.8,
                        e -> e instanceof TextDisplay
                                && MARKER.equals(e.getPersistentDataContainer()
                                .get(markerKey, PersistentDataType.STRING))
                                && source.equals(e.getPersistentDataContainer()
                                .get(sourceKey, PersistentDataType.STRING)))) {
                    newDisplay = (TextDisplay) entity;
                    break;
                }
            }

            UUID playerId = player.getUniqueId();
            TextDisplay oldDisplay = visibleDisplays.get(playerId);
            if (oldDisplay == newDisplay) {
                continue;
            }

            // Скрываем предыдущую голограмму.
            if (oldDisplay != null) {
                player.hideEntity(this, oldDisplay);
                visibleDisplays.remove(playerId);
            }

            // Показываем новую, если игрок смотрит на проигрыватель.
            if (newDisplay != null && newDisplay.isValid()) {
                player.showEntity(this, newDisplay);
                visibleDisplays.put(playerId, newDisplay);
            }
        }
    }

    private void removeHologram(Block block) {
        String source = sourceId(block);
        Location location = block.getLocation().add(0.5, 1.22, 0.5);
        var nearby = block.getWorld().getNearbyEntities(
                location,
                0.8,
                2.0,
                0.8,
                entity -> entity instanceof TextDisplay
                        && MARKER.equals(entity.getPersistentDataContainer()
                        .get(markerKey, PersistentDataType.STRING))
                        && source.equals(entity.getPersistentDataContainer()
                        .get(sourceKey, PersistentDataType.STRING))
        );
        for (Entity entity : nearby) {
            if (entity instanceof TextDisplay display) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    player.hideEntity(this, display);
                }

                visibleDisplays.values().removeIf(visible -> visible.equals(display));
                display.remove();
            }
        }
    }

    private String sourceId(Block block) {
        return block.getWorld().getUID()
                + ":" + block.getX()
                + ":" + block.getY()
                + ":" + block.getZ();
    }

    private Component buildNotice() {
        return Component.empty()
                .append(Component.text(
                        "✦ Некоторые пластинки заменены на новую музыку ✦",
                        NamedTextColor.AQUA))
                .append(Component.newline())
                .append(Component.text(
                        "• C418 — 13 ➝ Aiobahn +81, DEMONDICE — DEMON'S SHOT",
                        NamedTextColor.GOLD))
                .append(Component.newline())
                .append(Component.text(
                        "• C418 — cat ➝ FLAVOR FOLEY — BUTCHER VANITY",
                        NamedTextColor.YELLOW))
                .append(Component.newline())
                .append(Component.text(
                        "• C418 — mellohi ➝ Dean Martin — Let It Snow",
                        NamedTextColor.GREEN))
                .append(Component.newline())
                .append(Component.text(
                        "• C418 — stal ➝ Frank Sinatra — Jingle Bells",
                        NamedTextColor.AQUA))
                .append(Component.newline())
                .append(Component.text(
                        "• C418 — ward ➝ Валентина Толкунова — Кабы не было зимы",
                        NamedTextColor.LIGHT_PURPLE))
                .append(Component.newline())
                .append(Component.text(
                        "• C418 — 11 ➝ Би-2 — Christmas",
                        NamedTextColor.RED))
                .append(Component.newline())
                .append(Component.text(
                        "• Samuel Åberg — 5 ➝ DCIMittons — Hollow Knight",
                        NamedTextColor.BLUE))
                .append(Component.newline())
                .append(Component.text(
                        "• Aaron Cherof — Relic ➝ Toby Fox — MEGALOVANIA",
                        NamedTextColor.WHITE));
    }
}
