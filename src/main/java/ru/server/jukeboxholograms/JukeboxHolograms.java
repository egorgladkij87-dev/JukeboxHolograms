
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

public final class JukeboxHolograms extends JavaPlugin implements Listener {

    private NamespacedKey markerKey;
    private NamespacedKey sourceKey;

    private static final String MARKER = "jukebox_replacement_notice";

    @Override
    public void onEnable() {
        markerKey = new NamespacedKey(this, "marker");
        sourceKey = new NamespacedKey(this, "source");

        getServer().getPluginManager().registerEvents(this, this);

        Bukkit.getScheduler().runTask(this, () -> {
            for (World world : Bukkit.getWorlds()) {
                for (Chunk chunk : world.getLoadedChunks()) {
                    scanChunk(chunk);
                }
            }

            getLogger().info("Jukebox holograms initialized.");
        });
    }

    // Загруженные чанки
    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();

        Bukkit.getScheduler().runTask(this, () -> {
            if (chunk.getWorld().isChunkLoaded(chunk.getX(), chunk.getZ())) {
                scanChunk(chunk);
            }
        });
    }

    // Установка проигрывателя
    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();

        if (block.getType() == Material.JUKEBOX) {
            Bukkit.getScheduler().runTask(this, () -> createIfMissing(block));
        }
    }

    // Разрушение проигрывателя
    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.getBlock().getType() == Material.JUKEBOX) {
            removeHologram(event.getBlock());
        }
    }

    // Взрыв блока
    @EventHandler
    public void onBlockExplode(BlockExplodeEvent event) {
        for (Block block : event.blockList()) {
            if (block.getType() == Material.JUKEBOX) {
                removeHologram(block);
            }
        }
    }

    // Взрыв сущности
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
                location, 0.8, 2.0, 0.8,
                e -> e instanceof TextDisplay
                        && MARKER.equals(e.getPersistentDataContainer()
                        .get(markerKey, PersistentDataType.STRING))
                        && source.equals(e.getPersistentDataContainer()
                        .get(sourceKey, PersistentDataType.STRING)))) {
            return;
        }

        block.getWorld().spawn(location, TextDisplay.class, display -> {
            display.text(buildNotice());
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

            display.getPersistentDataContainer().set(
                    markerKey, PersistentDataType.STRING, MARKER
            );

            display.getPersistentDataContainer().set(
                    sourceKey, PersistentDataType.STRING, source
            );
        });
    }

    private void removeHologram(Block block) {
        String source = sourceId(block);
        Location location = block.getLocation().add(0.5, 1.22, 0.5);

        var nearby = block.getWorld().getNearbyEntities(
                location, 0.8, 2.0, 0.8,
                entity -> entity instanceof TextDisplay
                        && MARKER.equals(entity.getPersistentDataContainer()
                        .get(markerKey, PersistentDataType.STRING))
                        && source.equals(entity.getPersistentDataContainer()
                        .get(sourceKey, PersistentDataType.STRING))
        );

        nearby.forEach(Entity::remove);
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
