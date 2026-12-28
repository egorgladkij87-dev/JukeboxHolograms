package ru.server.jukeboxholograms;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Jukebox;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;\nimport org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

public final class JukeboxHolograms extends JavaPlugin implements Listener {
    private NamespacedKey markerKey;
    private NamespacedKey sourceKey;
    private static final String MARKER = "jukebox_replacement_notice";

    @Override
    public void onEnable() {
        markerKey = new NamespacedKey(this, "marker");
        sourceKey = new NamespacedKey(this, "source");
        getServer().getPluginManager().registerEvents(this, this);

        // Reconcile all chunks that are already loaded when the plugin starts.
        Bukkit.getScheduler().runTask(this, () -> {
            for (World world : Bukkit.getWorlds()) {
                for (Chunk chunk : world.getLoadedChunks()) {
                    scanChunk(chunk);
                }
            }
            getLogger().info("Jukebox holograms initialized in currently loaded chunks.");
        });
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        // Run one tick later so the chunk's tile entities are fully available.
        Bukkit.getScheduler().runTask(this, () -> {
            if (event.getWorld().isChunkLoaded(event.getChunk().getX(), event.getChunk().getZ())) {
                scanChunk(event.getChunk());
            }
        });
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.getBlock().getType().name().equals("JUKEBOX")) {
            removeHologram(event.getBlock());
        }
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent event) {
        for (Block block : event.blockList()) {
            if (block.getType().name().equals("JUKEBOX")) removeHologram(block);
        }
    }

    @EventHandler
    public void onEntityExplode(EntityExplodeEvent event) {
        for (Block block : event.blockList()) {
            if (block.getType().name().equals("JUKEBOX")) removeHologram(block);
        }
    }

    private void scanChunk(Chunk chunk) {
        for (var state : chunk.getTileEntities()) {
            if (state instanceof Jukebox jukebox) {
                createIfMissing(jukebox.getBlock());
            }
        }
    }

    private void createIfMissing(Block block) {
        if (!block.getType().name().equals("JUKEBOX")) return;

        String source = sourceId(block);
        Location displayLocation = block.getLocation().add(0.5, 1.22, 0.5);

        for (Entity entity : block.getWorld().getNearbyEntities(
                displayLocation, 0.8, 2.0, 0.8,
                e -> e instanceof TextDisplay
                        && MARKER.equals(e.getPersistentDataContainer()
                        .get(markerKey, PersistentDataType.STRING))
                        && source.equals(e.getPersistentDataContainer()
                        .get(sourceKey, PersistentDataType.STRING)))) {
            return; // A matching hologram already exists.
        }

        TextDisplay display = block.getWorld().spawn(displayLocation, TextDisplay.class, textDisplay -> {
            textDisplay.text(buildNotice());
            textDisplay.setBillboard(Display.Billboard.CENTER);
            textDisplay.setAlignment(TextDisplay.TextAlignment.CENTER);
            textDisplay.setSeeThrough(true);
            textDisplay.setShadowed(true);
            textDisplay.setDefaultBackground(false);
            textDisplay.setLineWidth(700);
            textDisplay.setPersistent(true);
            textDisplay.setInvulnerable(true);
            textDisplay.setSilent(true);
            textDisplay.setGravity(false);
            textDisplay.getPersistentDataContainer().set(markerKey, PersistentDataType.STRING, MARKER);
            textDisplay.getPersistentDataContainer().set(sourceKey, PersistentDataType.STRING, source);
        });
    }

    private void removeHologram(Block block) {
        String source = sourceId(block);
        Location center = block.getLocation().add(0.5, 1.22, 0.5);
        List<Entity> nearby = block.getWorld().getNearbyEntities(
                center, 0.8, 2.0, 0.8,
                e -> e instanceof TextDisplay
                        && MARKER.equals(e.getPersistentDataContainer()
                        .get(markerKey, PersistentDataType.STRING))
                        && source.equals(e.getPersistentDataContainer()
                        .get(sourceKey, PersistentDataType.STRING)));
        nearby.forEach(Entity::remove);
    }

    private String sourceId(Block block) {
        return block.getWorld().getUID() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ();
    }

    private Component buildNotice() {
        return Component.empty()
                .append(Component.text("✦ Некоторые пластинки заменены на новую музыку ✦", NamedTextColor.AQUA))
                .append(Component.newline())
                .append(Component.text("• C418 — 13 ➝ Aiobahn +81, DEMONDICE — DEMON'S SHOT", NamedTextColor.GOLD))
                .append(Component.newline())
                .append(Component.text("• C418 — cat ➝ FLAVOR FOLEY — BUTCHER VANITY", NamedTextColor.YELLOW))
                .append(Component.newline())
                .append(Component.text("• C418 — mellohi ➝ Dean Martin — Let It Snow", NamedTextColor.GREEN))
                .append(Component.newline())
                .append(Component.text("• C418 — stal ➝ Frank Sinatra — Jingle Bells", NamedTextColor.AQUA))
                .append(Component.newline())
                .append(Component.text("• C418 — ward ➝ Валентина Толкунова — Кабы не было зимы", NamedTextColor.LIGHT_PURPLE))
                .append(Component.newline())
                .append(Component.text("• C418 — 11 ➝ Би-2 — Christmas", NamedTextColor.RED))
                .append(Component.newline())
                .append(Component.text("• Samuel Åberg — 5 ➝ DCIMittons — Hollow Knight", NamedTextColor.BLUE))
                .append(Component.newline())
                .append(Component.text("• Aaron Cherof — Relic ➝ Toby Fox — MEGALOVANIA", NamedTextColor.WHITE));
    }
}
