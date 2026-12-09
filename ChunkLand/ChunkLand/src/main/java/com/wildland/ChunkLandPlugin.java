package com.wildland;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class ChunkLandPlugin extends JavaPlugin {

    private LandManager land;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        land = new LandManager(this);
        land.load();

        getServer().getPluginManager().registerEvents(new ProtectionListener(this, land), this);
        getServer().getPluginManager().registerEvents(new EntryListener(this, land), this);

        LandCommands cmds = new LandCommands(land);
        for (String name : new String[]{"땅구매", "이름변경", "판매", "판매취소", "구매",
                "경매", "경매참여", "경매취소", "내땅", "땅관리"}) {
            PluginCommand c = getCommand(name);
            if (c != null) {
                c.setExecutor(cmds);
                c.setTabCompleter(cmds);
            } else {
                getLogger().warning("명령어 등록 실패: " + name);
            }
        }
        land.resumeAuction();
        getLogger().info("ChunkLand 활성화 완료");
    }

    @Override
    public void onDisable() {
        if (land != null) land.save();
    }
}
