package org.Cry_Legende.sHEssayage;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/** Textes de messages.yml ; une clé absente du fichier du serveur prend le texte du jar. */
final class Texts {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final YamlConfiguration file;

    Texts(@NotNull YamlConfiguration file) {
        this.file = file;
    }

    /** Texte coloré, préfixes et valeurs remplacés. */
    @NotNull
    String get(@NotNull String key, @NotNull Map<String, String> values) {
        String text = file.getString(key);
        if (text == null) {
            return "";
        }
        text = text.replace("{prefixe-info}", file.getString("prefixe-info", ""))
            .replace("{prefixe-erreur}", file.getString("prefixe-erreur", ""))
            .replace("{prefixe-succes}", file.getString("prefixe-succes", ""));
        for (Map.Entry<String, String> value : values.entrySet()) {
            text = text.replace(value.getKey(), value.getValue());
        }
        return color(text);
    }

    void send(@NotNull CommandSender to, @NotNull String key, @NotNull Map<String, String> values) {
        String text = get(key, values);
        if (!text.isEmpty()) {
            to.sendMessage(text);
        }
    }

    void send(@NotNull CommandSender to, @NotNull String key) {
        send(to, key, Map.of());
    }

    @NotNull
    static String color(@NotNull String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    @NotNull
    static Component component(@NotNull String text) {
        return LEGACY.deserialize(color(text));
    }
}
