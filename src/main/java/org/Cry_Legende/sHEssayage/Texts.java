package org.Cry_Legende.sHEssayage;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Textes de messages.yml ; une clé absente du fichier du serveur prend le texte du jar. */
final class Texts {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    // Couleurs RGB des menus et des plugins : &#RRGGBB, {#RRGGBB} ou <#RRGGBB>
    private static final Pattern HEX = Pattern.compile("(?i)[&§]#([0-9a-f]{6})|\\{#([0-9a-f]{6})}|<#([0-9a-f]{6})>");
    private static final char SECTION = '§';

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

    /** Codes de couleur (&a, &l...) et couleurs RGB (&#RRGGBB...) en texte coloré du jeu. */
    @NotNull
    static String color(@NotNull String text) {
        Matcher m = HEX.matcher(text);
        if (m.find()) {
            StringBuilder out = new StringBuilder(text.length() + 32);
            do {
                String hex = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
                StringBuilder code = new StringBuilder().append(SECTION).append('x');
                for (char c : hex.toCharArray()) {
                    code.append(SECTION).append(c);
                }
                m.appendReplacement(out, Matcher.quoteReplacement(code.toString()));
            } while (m.find());
            m.appendTail(out);
            text = out.toString();
        }
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    @NotNull
    static Component component(@NotNull String text) {
        return LEGACY.deserialize(color(text));
    }
}
