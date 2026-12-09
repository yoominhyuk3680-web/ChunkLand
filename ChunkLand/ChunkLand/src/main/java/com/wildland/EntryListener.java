package com.wildland;

import com.wildland.LandManager.Claim;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;

/** 청크 입장 타이틀 / 접속 처리 / 인벤세이브 */
public final class EntryListener implements Listener {

    private final ChunkLandPlugin plugin;
    private final LandManager land;

    public EntryListener(ChunkLandPlugin plugin, LandManager land) {
        this.plugin = plugin;
        this.land = land;
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location f = e.getFrom();
        Location t = e.getTo();
        if (t == null) return;
        int fx = f.getBlockX() >> 4, fz = f.getBlockZ() >> 4;
        int tx = t.getBlockX() >> 4, tz = t.getBlockZ() >> 4;
        boolean sameWorld = f.getWorld() != null && f.getWorld().equals(t.getWorld());
        if (sameWorld && fx == tx && fz == tz) return;

        Claim to = land.claimAt(t);
        if (to == null) return;

        // 연결된 청크가 같은 소유자 + 같은 이름이면 이름을 다시 띄우지 않음
        if (sameWorld && Math.abs(fx - tx) <= 1 && Math.abs(fz - tz) <= 1) {
            Claim from = land.claimAt(f);
            if (from != null && from.owner.equals(to.owner) && from.name.equals(to.name)) return;
        }
        land.showEntryTitle(e.getPlayer(), to);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        land.refreshOwnerName(p);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            land.deliverPending(p);
            Claim c = land.claimAt(p.getLocation());
            if (c != null) land.showEntryTitle(p, c);
        }, 40L);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (!plugin.getConfig().getBoolean("keep-inventory", true)) return;
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
    }
}
