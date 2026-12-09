package com.wildland;

import com.wildland.LandManager.Claim;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.List;

/**
 * 다른 사람이 구매한 청크 보호.
 * - 블록 파괴/설치, 불 붙이기, 양동이(물/용암), 블록·엔티티 우클릭 상호작용 차단
 * - 몬스터/플레이어를 "때리는" 것은 허용 (액자·갑옷거치대·배·마인카트·수정은 파괴 방지)
 */
public final class ProtectionListener implements Listener {

    private final ChunkLandPlugin plugin;
    private final LandManager land;

    public ProtectionListener(ChunkLandPlugin plugin, LandManager land) {
        this.plugin = plugin;
        this.land = land;
    }

    // ───────── 헬퍼 ─────────
    private boolean cfg(String path) {
        return plugin.getConfig().getBoolean(path, true);
    }

    private boolean foreign(Player p, Location l) {
        Claim c = land.claimAt(l);
        return c != null && !c.owner.equals(p.getUniqueId()) && !p.hasPermission("chunkland.bypass");
    }

    private boolean foreign(Player p, Block b) {
        Claim c = land.claimAt(b);
        return c != null && !c.owner.equals(p.getUniqueId()) && !p.hasPermission("chunkland.bypass");
    }

    private void deny(Player p) {
        p.sendActionBar(Component.text("다른 사람이 소유한 땅이라 사용할 수 없습니다.", NamedTextColor.RED));
    }

    private Player attackerPlayer(Entity d) {
        if (d instanceof Player p) return p;
        if (d instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    private boolean isProtectedEntity(Entity e) {
        return e instanceof Hanging || e instanceof ArmorStand || e instanceof Vehicle || e instanceof EnderCrystal;
    }

    /** src 쪽에서 tgt 땅으로 침범하면 true (같은 소유자끼리는 허용) */
    private boolean crosses(Claim src, Claim tgt) {
        return tgt != null && (src == null || !src.owner.equals(tgt.owner));
    }

    // ───────── 블록 파괴 / 설치 ─────────
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (foreign(e.getPlayer(), e.getBlock())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (foreign(e.getPlayer(), e.getBlock())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    // ───────── 양동이 ─────────
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (foreign(e.getPlayer(), e.getBlock())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (foreign(e.getPlayer(), e.getBlock())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEntity(PlayerBucketEntityEvent e) {
        if (foreign(e.getPlayer(), e.getEntity().getLocation())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    // ───────── 불 ─────────
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        Player p = e.getPlayer();
        if (p != null) {
            if (foreign(p, e.getBlock())) {
                e.setCancelled(true);
                deny(p);
            }
            return;
        }
        if (!cfg("protection.fire-spread")) return;
        switch (e.getCause()) {
            case SPREAD, LAVA, LIGHTNING, EXPLOSION, FIREBALL, ARROW -> {
                if (land.claimAt(e.getBlock()) != null) e.setCancelled(true);
            }
            default -> {
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (cfg("protection.fire-spread") && land.claimAt(e.getBlock()) != null) e.setCancelled(true);
    }

    // ───────── 우클릭 상호작용 (문/상자/레버/불붙이기 등) ─────────
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null) return;
        Player p = e.getPlayer();
        Action a = e.getAction();

        if (a == Action.PHYSICAL) {
            Material m = b.getType();
            if ((m == Material.FARMLAND || m == Material.TURTLE_EGG || m == Material.SNIFFER_EGG) && foreign(p, b)) {
                e.setCancelled(true);
            }
            return;
        }
        if (!cfg("protection.block-interact-blocks")) return;
        if (a != Action.RIGHT_CLICK_BLOCK && a != Action.LEFT_CLICK_BLOCK) return;
        if (!foreign(p, b)) return;

        e.setUseInteractedBlock(Event.Result.DENY);
        if (a == Action.RIGHT_CLICK_BLOCK) {
            e.setUseItemInHand(Event.Result.DENY); // 라이터, 괭이, 뼛가루, 염료 등
            deny(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (!cfg("protection.block-interact-entities")) return;
        if (foreign(e.getPlayer(), e.getRightClicked().getLocation())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (foreign(e.getPlayer(), e.getRightClicked().getLocation())) {
            e.setCancelled(true);
            deny(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent e) {
        Player p = e.getPlayer();
        if (p != null && foreign(p, e.getBlock())) {
            e.setCancelled(true);
            deny(p);
        }
    }

    // ───────── 액자 / 그림 / 거치대 / 배 / 마인카트 / 수정 ─────────
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        Player p = e.getPlayer();
        if (p != null && foreign(p, e.getBlock())) {
            e.setCancelled(true);
            deny(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent e) {
        Player p = e.getPlayer();
        if (p != null && foreign(p, e.getBlock())) {
            e.setCancelled(true);
            deny(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        Player p = attackerPlayer(e.getRemover());
        if (p != null && foreign(p, e.getEntity().getLocation())) {
            e.setCancelled(true);
            deny(p);
        }
    }

    /** 몹/플레이어 타격은 허용, 위의 '설치물' 종류만 파괴 방지 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        Entity victim = e.getEntity();
        if (!isProtectedEntity(victim)) return;
        Player p = attackerPlayer(e.getDamager());
        if (p != null && foreign(p, victim.getLocation())) {
            e.setCancelled(true);
            deny(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent e) {
        Entity att = e.getAttacker();
        if (att == null) return;
        Player p = attackerPlayer(att);
        if (p != null && foreign(p, e.getVehicle().getLocation())) {
            e.setCancelled(true);
            deny(p);
        }
    }

    // ───────── 폭발 ─────────
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (cfg("protection.explosions")) e.blockList().removeIf(b -> land.claimAt(b) != null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (cfg("protection.explosions")) e.blockList().removeIf(b -> land.claimAt(b) != null);
    }

    // ───────── 옆 땅에서의 침범 (물/용암, 피스톤, 디스펜서, 나무) ─────────
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (!cfg("protection.liquid-and-pistons")) return;
        Block f = e.getBlock(), t = e.getToBlock();
        if ((f.getX() >> 4) == (t.getX() >> 4) && (f.getZ() >> 4) == (t.getZ() >> 4)) return;
        if (crosses(land.claimAt(f), land.claimAt(t))) e.setCancelled(true);
    }

    private boolean pistonBlocked(Block piston, List<Block> moved, BlockFace dir) {
        Claim src = land.claimAt(piston);
        if (crosses(src, land.claimAt(piston.getRelative(dir)))) return true;
        for (Block b : moved) {
            if (crosses(src, land.claimAt(b))
                    || crosses(src, land.claimAt(b.getRelative(dir)))
                    || crosses(src, land.claimAt(b.getRelative(dir.getOppositeFace())))) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (cfg("protection.liquid-and-pistons") && pistonBlocked(e.getBlock(), e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (cfg("protection.liquid-and-pistons") && pistonBlocked(e.getBlock(), e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        if (!cfg("protection.liquid-and-pistons")) return;
        if (!(e.getBlock().getBlockData() instanceof Directional d)) return;
        String n = e.getItem().getType().name();
        boolean risky = n.endsWith("_BUCKET") || n.equals("FLINT_AND_STEEL") || n.equals("FIRE_CHARGE")
                || n.equals("TNT") || n.equals("BONE_MEAL") || n.contains("SHULKER_BOX");
        if (!risky) return;
        Block target = e.getBlock().getRelative(d.getFacing());
        if (crosses(land.claimAt(e.getBlock()), land.claimAt(target))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGrow(StructureGrowEvent e) {
        if (!cfg("protection.liquid-and-pistons")) return;
        Claim src = land.claimAt(e.getLocation());
        e.getBlocks().removeIf(s -> crosses(src, land.claimAt(s.getBlock())));
    }
}
