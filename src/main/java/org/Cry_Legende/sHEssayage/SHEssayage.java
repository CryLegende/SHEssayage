package org.Cry_Legende.sHEssayage;

import com.github.retrooper.packetevents.PacketEvents;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

public final class SHEssayage extends JavaPlugin {

    private volatile Settings settings;
    private volatile Texts texts;
    private Sessions sessions;
    private EssayageListener listener;
    private SelfView selfView;

    @Override
    public void onEnable() {
        // Un premier « plugman load » n'enregistre pas les permissions du plugin.yml : elles sont déclarées ici
        PluginManager pm = getServer().getPluginManager();
        for (Permission permission : getDescription().getPermissions()) {
            if (pm.getPermission(permission.getName()) == null) {
                pm.addPermission(permission);
            }
        }
        saveDefaultConfig();
        if (!new File(getDataFolder(), "messages.yml").exists()) {
            saveResource("messages.yml", false);
        }
        String broken = reload();
        if (broken != null) {
            getLogger().severe(broken + " illisible : SHEssayage se désactive.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        listener = new EssayageListener(this);
        selfView = new SelfView(this);
        PacketEvents.getAPI().getEventManager().registerListener(selfView);
        sessions = new Sessions(this);
        pm.registerEvents(listener, this);
        PluginCommand command = getCommand("shessayage");
        if (command != null) {
            EssayageCommand executor = new EssayageCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }
        getLogger().info("SHEssayage prêt : " + settings.kinds().size() + " type(s) d'essai.");
    }

    @Override
    public void onDisable() {
        if (sessions != null) {
            sessions.shutdown();
        }
        if (selfView != null) {
            PacketEvents.getAPI().getEventManager().unregisterListener(selfView);
        }
    }

    /** Relit config.yml et messages.yml ; un fichier illisible garde l'ancienne configuration et rend son nom. */
    @Nullable
    String reload() {
        YamlConfiguration config = new YamlConfiguration();
        YamlConfiguration messages = new YamlConfiguration();
        try {
            config.load(new File(getDataFolder(), "config.yml"));
        } catch (IOException | InvalidConfigurationException e) {
            return "config.yml";
        }
        try {
            messages.load(new File(getDataFolder(), "messages.yml"));
        } catch (IOException | InvalidConfigurationException e) {
            return "messages.yml";
        }
        config.setDefaults(jarYaml("config.yml"));
        messages.setDefaults(jarYaml("messages.yml"));
        settings = Settings.read(config);
        texts = new Texts(messages);
        return null;
    }

    private YamlConfiguration jarYaml(String name) {
        YamlConfiguration yaml = new YamlConfiguration();
        try (Reader reader = new InputStreamReader(getResource(name), StandardCharsets.UTF_8)) {
            yaml.load(reader);
        } catch (IOException | InvalidConfigurationException | NullPointerException e) {
            getLogger().warning(name + " du jar illisible : " + e.getMessage());
        }
        return yaml;
    }

    @NotNull
    Settings settings() {
        return settings;
    }

    @NotNull
    Texts texts() {
        return texts;
    }

    @NotNull
    Sessions sessions() {
        return sessions;
    }

    @NotNull
    EssayageListener listener() {
        return listener;
    }

    @NotNull
    SelfView selfView() {
        return selfView;
    }
}
