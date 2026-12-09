package com.wildland;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 땅 데이터, 다이아 거래, 판매, 경매를 모두 담당합니다. (메인 스레드에서만 호출) */
public final class LandManager {

    // ───────── 데이터 클래스 ─────────
    public static final class Claim {
        public final String world;
        public final int x, z;
        public UUID owner;
        public String ownerName;
        public String name;

        Claim(String world, int x, int z, UUID owner, String ownerName, String name) {
            this.world = world;
            this.x = x;
            this.z = z;
            this.owner = owner;
            this.ownerName = ownerName;
            this.name = name;
        }

        public String key() {
            return LandManager.key(world, x, z);
        }
    }

    static final class Sale {
        int id;
        UUID seller;
        String sellerName;
        String name;
        int price;
        List<String> keys;
    }

    static final class Auction {
        UUID seller;
        String sellerName;
        String name;
        List<String> keys;
        int price;            // 현재 최고가 (입찰자가 없으면 시작가)
        UUID bidder;          // 현재 최고 입찰자
        String bidderName;
        long endTime;         // 종료 시각 (ms)
        int lastAnnounce = -1;
        BukkitTask task;
    }

    private final ChunkLandPlugin plugin;
    private final File file;
    private final Map<String, Claim> claims = new HashMap<>();
    private final Map<UUID, Integer> payouts = new HashMap<>();
    private final Map<Integer, Sale> sales = new LinkedHashMap<>();
    private Auction auction;
    private int nextClaimId = 1;
    private int nextSaleId = 1;

    public LandManager(ChunkLandPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    // ───────── 조회 ─────────
    public static String key(String world, int cx, int cz) {
        return world + "," + cx + "," + cz;
    }

    public Claim claimAt(Location l) {
        if (l.getWorld() == null) return null;
        return claims.get(key(l.getWorld().getName(), l.getBlockX() >> 4, l.getBlockZ() >> 4));
    }

    public Claim claimAt(Block b) {
        return claims.get(key(b.getWorld().getName(), b.getX() >> 4, b.getZ() >> 4));
    }

    public Claim claimAt(String world, int cx, int cz) {
        return claims.get(key(world, cx, cz));
    }

    public List<Claim> ownedByName(UUID owner, String name) {
        List<Claim> list = new ArrayList<>();
        for (Claim c : claims.values()) {
            if (c.owner.equals(owner) && c.name.equals(name)) list.add(c);
        }
        return list;
    }

    public Set<String> ownedNames(UUID owner) {
        Set<String> set = new LinkedHashSet<>();
        for (Claim c : claims.values()) {
            if (c.owner.equals(owner)) set.add(c.name);
        }
        return set;
    }

    public String ownerDisplay(Claim c) {
        String n = Bukkit.getOfflinePlayer(c.owner).getName();
        return n != null ? n : c.ownerName;
    }

    private boolean isLocked(String key) {
        for (Sale s : sales.values()) if (s.keys.contains(key)) return true;
        return auction != null && auction.keys.contains(key);
    }

    // ───────── 메시지 ─────────
    public void error(CommandSender s, String m) {
        s.sendMessage(Component.text("[땅] ", NamedTextColor.RED).append(Component.text(m, NamedTextColor.RED)));
    }

    public void info(CommandSender s, String m) {
        s.sendMessage(Component.text("[땅] ", NamedTextColor.GOLD).append(Component.text(m, NamedTextColor.YELLOW)));
    }

    private Component tag(String t, NamedTextColor c) {
        return Component.text("[" + t + "] ", c, TextDecoration.BOLD);
    }

    // ───────── 입장 타이틀 ─────────
    public void showEntryTitle(Player p, Claim c) {
        var cfg = plugin.getConfig();
        Title.Times times = Title.Times.times(
                Duration.ofMillis(cfg.getInt("title.fade-in-ticks", 6) * 50L),
                Duration.ofMillis(cfg.getInt("title.stay-ticks", 40) * 50L),
                Duration.ofMillis(cfg.getInt("title.fade-out-ticks", 10) * 50L));
        p.showTitle(Title.title(
                Component.text(c.name, NamedTextColor.GOLD, TextDecoration.BOLD),
                Component.text("소유자: " + ownerDisplay(c), NamedTextColor.YELLOW),
                times));
        if (cfg.getBoolean("title.sound", true)) {
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.MASTER, 1.0f, 1.0f);
        }
    }

    // ───────── 다이아 ─────────
    public int countDiamonds(Player p) {
        int n = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (it != null && it.getType() == Material.DIAMOND) n += it.getAmount();
        }
        return n;
    }

    public boolean takeDiamonds(Player p, int amount) {
        if (countDiamonds(p) < amount) return false;
        int left = amount;
        ItemStack[] contents = p.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && left > 0; i++) {
            ItemStack it = contents[i];
            if (it == null || it.getType() != Material.DIAMOND) continue;
            int t = Math.min(left, it.getAmount());
            if (t >= it.getAmount()) contents[i] = null;
            else it.setAmount(it.getAmount() - t);
            left -= t;
        }
        p.getInventory().setStorageContents(contents);
        return true;
    }

    /** 온라인이면 바로 지급, 오프라인이면 접속 시 지급 */
    public void giveDiamonds(UUID id, int amount) {
        if (amount <= 0) return;
        Player p = Bukkit.getPlayer(id);
        if (p == null) {
            payouts.merge(id, amount, Integer::sum);
            save();
            return;
        }
        deliver(p, amount);
    }

    private void deliver(Player p, int amount) {
        while (amount > 0) {
            int s = Math.min(64, amount);
            amount -= s;
            Map<Integer, ItemStack> left = p.getInventory().addItem(new ItemStack(Material.DIAMOND, s));
            for (ItemStack r : left.values()) p.getWorld().dropItem(p.getLocation(), r);
        }
    }

    public void deliverPending(Player p) {
        Integer a = payouts.remove(p.getUniqueId());
        if (a != null && a > 0) {
            deliver(p, a);
            save();
            info(p, "오프라인 중 받은 다이아 " + a + "개가 지급되었습니다.");
        }
    }

    public void refreshOwnerName(Player p) {
        boolean changed = false;
        for (Claim c : claims.values()) {
            if (c.owner.equals(p.getUniqueId()) && !p.getName().equals(c.ownerName)) {
                c.ownerName = p.getName();
                changed = true;
            }
        }
        if (changed) save();
    }

    // ───────── 땅 구매 ─────────
    public void buyChunk(Player p) {
        Location loc = p.getLocation();
        List<String> allowed = plugin.getConfig().getStringList("allowed-worlds");
        if (!allowed.isEmpty() && !allowed.contains(loc.getWorld().getName())) {
            error(p, "이 월드에서는 땅을 구매할 수 없습니다.");
            return;
        }
        Claim existing = claimAt(loc);
        if (existing != null) {
            if (existing.owner.equals(p.getUniqueId())) error(p, "이미 내가 소유한 청크입니다.");
            else error(p, "이미 " + ownerDisplay(existing) + "님이 소유한 청크입니다.");
            return;
        }
        int price = plugin.getConfig().getInt("chunk-price", 10);
        if (!takeDiamonds(p, price)) {
            error(p, "다이아가 부족합니다. (필요: " + price + "개 / 보유: " + countDiamonds(p) + "개)");
            return;
        }
        Claim c = new Claim(loc.getWorld().getName(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4,
                p.getUniqueId(), p.getName(), "청크#" + nextClaimId++);
        claims.put(c.key(), c);
        save();

        Bukkit.broadcast(tag("땅", NamedTextColor.GOLD)
                .append(Component.text(p.getName() + "님의 구매가 완료되었습니다! ", NamedTextColor.GREEN, TextDecoration.BOLD))
                .append(Component.text("(" + c.name + ")", NamedTextColor.YELLOW)));
        showEntryTitle(p, c);
    }

    // ───────── 이름 변경 ─────────
    public void rename(Player p, String oldName, String newName, boolean currentOnly) {
        newName = newName.trim();
        if (newName.isEmpty() || newName.length() > 24) {
            error(p, "새 이름은 1~24글자여야 합니다.");
            return;
        }
        List<Claim> targets;
        if (currentOnly) {
            Claim c = claimAt(p.getLocation());
            if (c == null || !c.owner.equals(p.getUniqueId())) {
                error(p, "내가 소유한 청크 안에서 사용해 주세요.");
                return;
            }
            targets = List.of(c);
        } else {
            targets = ownedByName(p.getUniqueId(), oldName);
            if (targets.isEmpty()) {
                error(p, "'" + oldName + "' 이름의 내 땅이 없습니다.");
                return;
            }
        }
        for (Claim c : targets) {
            if (isLocked(c.key())) {
                error(p, "판매/경매 중인 땅은 이름을 바꿀 수 없습니다.");
                return;
            }
        }
        for (Claim c : targets) c.name = newName;
        save();
        info(p, "이름을 '" + newName + "'(으)로 변경했습니다. (" + targets.size() + "청크)");
    }

    // ───────── 판매 ─────────
    public void createSale(Player p, String name, int price) {
        List<Claim> list = ownedByName(p.getUniqueId(), name);
        if (list.isEmpty()) {
            error(p, "'" + name + "' 이름의 내 땅이 없습니다. (/내땅 으로 확인)");
            return;
        }
        List<String> keys = new ArrayList<>();
        for (Claim c : list) {
            if (isLocked(c.key())) {
                error(p, "이미 판매 또는 경매 중인 땅이 포함되어 있습니다.");
                return;
            }
            keys.add(c.key());
        }
        Sale s = new Sale();
        s.id = nextSaleId++;
        s.seller = p.getUniqueId();
        s.sellerName = p.getName();
        s.name = name;
        s.price = price;
        s.keys = keys;
        sales.put(s.id, s);
        save();

        Bukkit.broadcast(Component.empty());
        Bukkit.broadcast(tag("땅 판매", NamedTextColor.GOLD)
                .append(Component.text(p.getName() + "님이 ", NamedTextColor.YELLOW))
                .append(Component.text(name + " (" + keys.size() + "청크)", NamedTextColor.WHITE, TextDecoration.BOLD))
                .append(Component.text("을(를) 다이아 " + price + "개에 판매합니다!", NamedTextColor.YELLOW)));
        Bukkit.broadcast(Component.text("   ▶ ", NamedTextColor.GRAY)
                .append(Component.text("[구매하기]", NamedTextColor.GREEN, TextDecoration.BOLD, TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.runCommand("/구매 " + s.id))
                        .hoverEvent(HoverEvent.showText(Component.text("클릭하면 다이아 " + price + "개를 내고 구매합니다", NamedTextColor.GREEN)))));
        Bukkit.broadcast(Component.empty());
    }

    public void cancelSale(Player p, String name) {
        Sale target = null;
        int count = 0;
        for (Sale s : sales.values()) {
            if (!s.seller.equals(p.getUniqueId())) continue;
            if (name.isBlank() || s.name.equals(name)) {
                target = s;
                count++;
            }
        }
        if (target == null) {
            error(p, "취소할 판매가 없습니다.");
            return;
        }
        if (count > 1) {
            error(p, "판매가 여러 개입니다. 땅 이름을 함께 입력해 주세요. 예) /판매취소 청크#1");
            return;
        }
        sales.remove(target.id);
        save();
        Bukkit.broadcast(tag("땅 판매", NamedTextColor.GOLD)
                .append(Component.text(p.getName() + "님이 " + target.name + " 판매를 취소했습니다.", NamedTextColor.GRAY)));
    }

    public void buySale(Player buyer, int id) {
        Sale s = sales.get(id);
        if (s == null) {
            error(buyer, "이미 판매되었거나 취소된 땅입니다.");
            return;
        }
        if (s.seller.equals(buyer.getUniqueId())) {
            error(buyer, "내가 올린 땅은 구매할 수 없습니다. (/판매취소)");
            return;
        }
        int valid = 0;
        for (String k : s.keys) {
            Claim c = claims.get(k);
            if (c != null && c.owner.equals(s.seller)) valid++;
        }
        if (valid == 0) {
            sales.remove(id);
            save();
            error(buyer, "판매자의 땅이 더 이상 존재하지 않아 판매가 취소되었습니다.");
            return;
        }
        if (!takeDiamonds(buyer, s.price)) {
            error(buyer, "다이아가 부족합니다. (필요: " + s.price + "개 / 보유: " + countDiamonds(buyer) + "개)");
            return;
        }
        // 먼저 판매 목록에서 제거 -> 다른 사람이 구매 불가
        sales.remove(id);
        giveDiamonds(s.seller, s.price);
        transfer(s.keys, s.seller, buyer.getUniqueId(), buyer.getName());
        save();

        Bukkit.broadcast(tag("땅 판매", NamedTextColor.GOLD)
                .append(Component.text(buyer.getName() + "님이 구매했습니다! ", NamedTextColor.GREEN, TextDecoration.BOLD))
                .append(Component.text("(" + s.sellerName + "님의 " + s.name + " · 다이아 " + s.price + "개)", NamedTextColor.GRAY)));
    }

    private int transfer(List<String> keys, UUID from, UUID to, String toName) {
        int n = 0;
        for (String k : keys) {
            Claim c = claims.get(k);
            if (c != null && c.owner.equals(from)) {
                c.owner = to;
                c.ownerName = toName;
                n++;
            }
        }
        return n;
    }

    // ───────── 경매 ─────────
    public void startAuction(Player p, String name, int startPrice) {
        if (auction != null) {
            error(p, "이미 진행 중인 경매가 있습니다. 끝난 뒤에 시작해 주세요.");
            return;
        }
        List<Claim> list = ownedByName(p.getUniqueId(), name);
        if (list.isEmpty()) {
            error(p, "'" + name + "' 이름의 내 땅이 없습니다. (/내땅 으로 확인)");
            return;
        }
        List<String> keys = new ArrayList<>();
        for (Claim c : list) {
            if (isLocked(c.key())) {
                error(p, "이미 판매 또는 경매 중인 땅이 포함되어 있습니다.");
                return;
            }
            keys.add(c.key());
        }
        int seconds = plugin.getConfig().getInt("auction-seconds", 300);
        Auction a = new Auction();
        a.seller = p.getUniqueId();
        a.sellerName = p.getName();
        a.name = name;
        a.keys = keys;
        a.price = startPrice;
        a.endTime = System.currentTimeMillis() + seconds * 1000L;
        auction = a;
        save();
        scheduleAuction();

        Bukkit.broadcast(Component.empty());
        Bukkit.broadcast(tag("경매", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(p.getName() + "님이 ", NamedTextColor.YELLOW))
                .append(Component.text(name + " (" + keys.size() + "청크)", NamedTextColor.WHITE, TextDecoration.BOLD))
                .append(Component.text(" 경매를 시작했습니다! 시작가 다이아 " + startPrice + "개 · " + formatTime(seconds) + " 진행", NamedTextColor.YELLOW)));
        Bukkit.broadcast(Component.text("   ▶ ", NamedTextColor.GRAY)
                .append(Component.text("[경매 참여하기]", NamedTextColor.GREEN, TextDecoration.BOLD, TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.suggestCommand("/경매참여 다이아 1개"))
                        .hoverEvent(HoverEvent.showText(Component.text("클릭 후 올릴 금액을 입력하세요", NamedTextColor.GREEN)))));
        Bukkit.broadcast(Component.empty());
    }

    public void resumeAuction() {
        if (auction != null) scheduleAuction();
    }

    private void scheduleAuction() {
        final Auction a = auction;
        a.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int left = (int) Math.ceil((a.endTime - System.currentTimeMillis()) / 1000.0);
            if (left <= 0) {
                endAuction();
                return;
            }
            if ((left == 60 || left == 30 || left == 10 || left == 5) && a.lastAnnounce != left) {
                a.lastAnnounce = left;
                Bukkit.broadcast(tag("경매", NamedTextColor.LIGHT_PURPLE)
                        .append(Component.text(a.name + " 경매 종료까지 " + left + "초! 현재가 다이아 " + a.price + "개"
                                + (a.bidderName != null ? " (" + a.bidderName + ")" : ""), NamedTextColor.GRAY)));
            }
        }, 20L, 20L);
    }

    public void bid(Player p, int add) {
        Auction a = auction;
        if (a == null) {
            error(p, "진행 중인 경매가 없습니다.");
            return;
        }
        if (System.currentTimeMillis() >= a.endTime) {
            error(p, "경매가 종료되었습니다.");
            return;
        }
        if (p.getUniqueId().equals(a.seller)) {
            error(p, "내가 연 경매에는 참여할 수 없습니다.");
            return;
        }
        if (p.getUniqueId().equals(a.bidder)) {
            error(p, "이미 내가 최고 입찰자입니다.");
            return;
        }
        int newPrice = a.price + add;
        if (!takeDiamonds(p, newPrice)) {
            error(p, "다이아가 부족합니다. (필요: " + newPrice + "개 / 보유: " + countDiamonds(p) + "개)");
            return;
        }
        // 이전 최고 입찰자에게 환불
        if (a.bidder != null) giveDiamonds(a.bidder, a.price);
        a.bidder = p.getUniqueId();
        a.bidderName = p.getName();
        a.price = newPrice;
        save();

        Bukkit.broadcast(tag("경매", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(p.getName() + "님이 다이아 " + add + "개를 올렸습니다! ", NamedTextColor.GREEN))
                .append(Component.text("현재 최고가: 다이아 " + newPrice + "개 (" + a.name + ")", NamedTextColor.YELLOW, TextDecoration.BOLD)));
    }

    private void endAuction() {
        Auction a = auction;
        if (a == null) return;
        if (a.task != null) a.task.cancel();
        auction = null;

        if (a.bidder == null) {
            save();
            Bukkit.broadcast(tag("경매", NamedTextColor.LIGHT_PURPLE)
                    .append(Component.text(a.name + " 경매가 입찰자 없이 종료(유찰)되었습니다.", NamedTextColor.GRAY)));
            return;
        }
        int valid = 0;
        for (String k : a.keys) {
            Claim c = claims.get(k);
            if (c != null && c.owner.equals(a.seller)) valid++;
        }
        if (valid == 0) {
            giveDiamonds(a.bidder, a.price);
            save();
            Bukkit.broadcast(tag("경매", NamedTextColor.LIGHT_PURPLE)
                    .append(Component.text(a.name + " 경매가 취소되었습니다. (입찰금 환불)", NamedTextColor.GRAY)));
            return;
        }
        giveDiamonds(a.seller, a.price);
        transfer(a.keys, a.seller, a.bidder, a.bidderName);
        save();
        Bukkit.broadcast(tag("경매", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text("경매 종료! " + a.bidderName + "님이 다이아 " + a.price + "개에 " + a.name + "을(를) 낙찰받았습니다!",
                        NamedTextColor.GREEN, TextDecoration.BOLD)));
    }

    public void cancelAuction(Player p, boolean admin) {
        Auction a = auction;
        if (a == null) {
            error(p, "진행 중인 경매가 없습니다.");
            return;
        }
        boolean mine = a.seller.equals(p.getUniqueId());
        if (!mine && !admin) {
            error(p, "내가 연 경매만 취소할 수 있습니다.");
            return;
        }
        if (a.bidder != null && !admin) {
            error(p, "이미 입찰자가 있어 취소할 수 없습니다.");
            return;
        }
        if (a.task != null) a.task.cancel();
        auction = null;
        if (a.bidder != null) giveDiamonds(a.bidder, a.price);
        save();
        Bukkit.broadcast(tag("경매", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(a.name + " 경매가 취소되었습니다.", NamedTextColor.GRAY)));
    }

    private String formatTime(int seconds) {
        if (seconds % 60 == 0) return (seconds / 60) + "분";
        return seconds + "초";
    }

    // ───────── 내 땅 / 관리 ─────────
    public void listMine(Player p) {
        Map<String, List<Claim>> grouped = new LinkedHashMap<>();
        for (Claim c : claims.values()) {
            if (c.owner.equals(p.getUniqueId())) grouped.computeIfAbsent(c.name, k -> new ArrayList<>()).add(c);
        }
        if (grouped.isEmpty()) {
            info(p, "소유한 땅이 없습니다. /땅구매 로 구매해 보세요!");
            return;
        }
        info(p, "내 땅 목록");
        for (var e : grouped.entrySet()) {
            Claim f = e.getValue().get(0);
            p.sendMessage(Component.text("  • " + e.getKey() + " — " + e.getValue().size() + "청크 (" + f.world + " " + (f.x * 16) + ", " + (f.z * 16) + " 부근)",
                    NamedTextColor.WHITE));
        }
    }

    public void adminUnclaim(Player p) {
        Claim c = claimAt(p.getLocation());
        if (c == null) {
            error(p, "이 청크는 소유자가 없습니다.");
            return;
        }
        if (isLocked(c.key())) {
            error(p, "판매/경매 중인 땅입니다. 먼저 취소해 주세요.");
            return;
        }
        claims.remove(c.key());
        save();
        info(p, c.name + " (소유자: " + ownerDisplay(c) + ") 소유권을 해제했습니다.");
    }

    // ───────── 저장 / 불러오기 ─────────
    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("next-claim-id", nextClaimId);
        y.set("next-sale-id", nextSaleId);

        int i = 0;
        for (Claim c : claims.values()) {
            String p = "claims." + (i++);
            y.set(p + ".world", c.world);
            y.set(p + ".x", c.x);
            y.set(p + ".z", c.z);
            y.set(p + ".owner", c.owner.toString());
            y.set(p + ".owner-name", c.ownerName);
            y.set(p + ".name", c.name);
        }
        for (var e : payouts.entrySet()) y.set("payouts." + e.getKey(), e.getValue());
        for (Sale s : sales.values()) {
            String p = "sales." + s.id;
            y.set(p + ".seller", s.seller.toString());
            y.set(p + ".seller-name", s.sellerName);
            y.set(p + ".name", s.name);
            y.set(p + ".price", s.price);
            y.set(p + ".keys", s.keys);
        }
        if (auction != null) {
            Auction a = auction;
            y.set("auction.seller", a.seller.toString());
            y.set("auction.seller-name", a.sellerName);
            y.set("auction.name", a.name);
            y.set("auction.keys", a.keys);
            y.set("auction.price", a.price);
            if (a.bidder != null) {
                y.set("auction.bidder", a.bidder.toString());
                y.set("auction.bidder-name", a.bidderName);
            }
            y.set("auction.end-time", a.endTime);
        }
        try {
            plugin.getDataFolder().mkdirs();
            Path tmp = file.toPath().resolveSibling("data.yml.tmp");
            Files.writeString(tmp, y.saveToString(), StandardCharsets.UTF_8);
            Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            plugin.getLogger().severe("data.yml 저장 실패: " + ex.getMessage());
        }
    }

    public void load() {
        claims.clear();
        sales.clear();
        payouts.clear();
        auction = null;
        if (!file.exists()) return;

        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        nextClaimId = y.getInt("next-claim-id", 1);
        nextSaleId = y.getInt("next-sale-id", 1);

        ConfigurationSection cs = y.getConfigurationSection("claims");
        if (cs != null) {
            for (String k : cs.getKeys(false)) {
                ConfigurationSection s = cs.getConfigurationSection(k);
                if (s == null) continue;
                try {
                    Claim c = new Claim(s.getString("world", "world"), s.getInt("x"), s.getInt("z"),
                            UUID.fromString(s.getString("owner", "")), s.getString("owner-name", "?"),
                            s.getString("name", "청크#?"));
                    claims.put(c.key(), c);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        ConfigurationSection ps = y.getConfigurationSection("payouts");
        if (ps != null) {
            for (String k : ps.getKeys(false)) {
                try {
                    payouts.put(UUID.fromString(k), ps.getInt(k));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        ConfigurationSection ss = y.getConfigurationSection("sales");
        if (ss != null) {
            for (String k : ss.getKeys(false)) {
                ConfigurationSection s = ss.getConfigurationSection(k);
                if (s == null) continue;
                try {
                    Sale sale = new Sale();
                    sale.id = Integer.parseInt(k);
                    sale.seller = UUID.fromString(s.getString("seller", ""));
                    sale.sellerName = s.getString("seller-name", "?");
                    sale.name = s.getString("name", "?");
                    sale.price = s.getInt("price");
                    sale.keys = new ArrayList<>(s.getStringList("keys"));
                    sales.put(sale.id, sale);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        ConfigurationSection as = y.getConfigurationSection("auction");
        if (as != null) {
            try {
                Auction a = new Auction();
                a.seller = UUID.fromString(as.getString("seller", ""));
                a.sellerName = as.getString("seller-name", "?");
                a.name = as.getString("name", "?");
                a.keys = new ArrayList<>(as.getStringList("keys"));
                a.price = as.getInt("price");
                String b = as.getString("bidder");
                if (b != null) {
                    a.bidder = UUID.fromString(b);
                    a.bidderName = as.getString("bidder-name", "?");
                }
                a.endTime = as.getLong("end-time");
                auction = a;
            } catch (IllegalArgumentException ignored) {
            }
        }
        plugin.getLogger().info("땅 " + claims.size() + "개, 판매 " + sales.size() + "건 불러옴");
    }
}
