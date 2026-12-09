package com.wildland;

import com.wildland.LandManager.Claim;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class LandCommands implements TabExecutor {

    private final LandManager land;

    public LandCommands(LandManager land) {
        this.land = land;
    }

    private record Parsed(String name, int amount) {
    }

    /** "청크#1 다이아 20개", "다이아 5개", "청크#1 20", "나의 집 다이아 20개" 등을 해석 */
    private Parsed parse(String[] args, int from) {
        List<String> t = new ArrayList<>(Arrays.asList(args).subList(Math.min(from, args.length), args.length));
        if (t.isEmpty()) return null;
        if (t.getLast().equals("개")) t.removeLast();
        if (t.isEmpty()) return null;
        String last = t.getLast();
        if (last.endsWith("개")) last = last.substring(0, last.length() - 1);
        int amount;
        try {
            amount = Integer.parseInt(last);
        } catch (NumberFormatException e) {
            return null;
        }
        if (amount <= 0) return null;
        t.removeLast();
        if (!t.isEmpty() && t.getLast().equals("다이아")) t.removeLast();
        return new Parsed(String.join(" ", t), amount);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("플레이어만 사용할 수 있습니다.");
            return true;
        }
        switch (cmd.getName()) {
            case "땅구매" -> land.buyChunk(p);
            case "이름변경" -> rename(p, args);
            case "판매" -> sell(p, args);
            case "판매취소" -> land.cancelSale(p, String.join(" ", args));
            case "구매" -> {
                try {
                    land.buySale(p, Integer.parseInt(args[0]));
                } catch (RuntimeException e) {
                    land.error(p, "채팅의 [구매하기] 버튼을 눌러 구매해 주세요.");
                }
            }
            case "경매" -> auctionStart(p, args);
            case "경매참여" -> {
                Parsed ps = parse(args, 0);
                if (ps == null) land.error(p, "사용법: /경매참여 다이아 1개  (현재 최고가에서 올릴 금액)");
                else land.bid(p, ps.amount());
            }
            case "경매취소" -> land.cancelAuction(p, p.hasPermission("chunkland.admin"));
            case "내땅" -> land.listMine(p);
            case "땅관리" -> {
                if (!p.hasPermission("chunkland.admin")) {
                    land.error(p, "권한이 없습니다.");
                } else if (args.length >= 1 && args[0].equals("해제")) {
                    land.adminUnclaim(p);
                } else {
                    land.error(p, "사용법: /땅관리 해제  (서 있는 청크의 소유권 해제)");
                }
            }
            default -> {
            }
        }
        return true;
    }

    private void rename(Player p, String[] args) {
        if (args.length < 2) {
            land.error(p, "사용법: /이름변경 청크#1 나의 집   (현재 서 있는 청크만: /이름변경 현재 새이름)");
            return;
        }
        if (args[0].equals("현재")) {
            land.rename(p, null, String.join(" ", Arrays.copyOfRange(args, 1, args.length)), true);
            return;
        }
        var names = land.ownedNames(p.getUniqueId());
        for (int i = args.length - 1; i >= 1; i--) {
            String cand = String.join(" ", Arrays.copyOfRange(args, 0, i));
            if (names.contains(cand)) {
                land.rename(p, cand, String.join(" ", Arrays.copyOfRange(args, i, args.length)), false);
                return;
            }
        }
        land.error(p, "그런 이름의 내 땅이 없습니다. /내땅 으로 확인해 보세요.");
    }

    private String resolveName(Player p, Parsed ps) {
        if (!ps.name().isBlank()) return ps.name();
        Claim c = land.claimAt(p.getLocation());
        if (c == null || !c.owner.equals(p.getUniqueId())) {
            land.error(p, "땅 이름을 입력하거나, 내 땅 안에서 사용해 주세요.");
            return null;
        }
        return c.name;
    }

    private void sell(Player p, String[] args) {
        Parsed ps = parse(args, 0);
        if (ps == null) {
            land.error(p, "사용법: /판매 청크#1 다이아 20개");
            return;
        }
        String name = resolveName(p, ps);
        if (name != null) land.createSale(p, name, ps.amount());
    }

    private void auctionStart(Player p, String[] args) {
        Parsed ps = parse(args, 0);
        if (ps == null) {
            land.error(p, "사용법: /경매 청크#1 다이아 5개  (시작가)");
            return;
        }
        String name = resolveName(p, ps);
        if (name != null) land.startAuction(p, name, ps.amount());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String label, String[] args) {
        List<String> out = new ArrayList<>();
        if (!(sender instanceof Player p)) return out;
        String cur = args.length == 0 ? "" : args[args.length - 1];
        switch (cmd.getName()) {
            case "이름변경" -> {
                if (args.length == 1) {
                    out.add("현재");
                    out.addAll(land.ownedNames(p.getUniqueId()));
                }
            }
            case "판매", "경매" -> {
                if (args.length == 1) out.addAll(land.ownedNames(p.getUniqueId()));
                else if (args.length == 2) out.add("다이아");
            }
            case "경매참여" -> {
                if (args.length == 1) out.add("다이아");
            }
            case "땅관리" -> {
                if (args.length == 1) out.add("해제");
            }
            default -> {
            }
        }
        out.removeIf(s -> !s.startsWith(cur));
        return out;
    }
}
