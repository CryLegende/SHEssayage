package org.Cry_Legende.sHEssayage;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** Réglages lus dans config.yml, remplacés d'un bloc au rechargement. */
record Settings(
    int durationTicks,
    Map<String, Kind> kinds,
    Camera camera,
    Stand stand,
    Body body,
    Rules rules,
    @Nullable Sound exitSound,
    @Nullable Sound returnSound,
    boolean debug
) {

    /** Un type d'essai : commandes lancées au début, à chaque clic, à l'arrêt (toujours) et à la fin normale. */
    record Kind(List<String> start, List<String> click, List<String> stop, List<String> end) {
    }

    record Camera(double distance, double wallMargin, int smoothingTicks, int delayTicks, int exitTicks, int returnTicks) {
    }

    record Stand(String name, double walk, double sprint, double fly, double flyVertical, double jump,
                  double radius, double height, double maxDrop, int clickCooldownTicks) {
    }

    /**
     * Le corps pendant et après l'essai : caché à son propriétaire, et à la fin normale il rejoint le double, sauf si le
     * double touche un bloc interdit.
     */
    record Body(boolean hideFromSelf, boolean joinsStand, Set<Material> forbidden) {
    }

    record Rules(int afterDamageTicks, int maxStands, int[] minimumVersion, String bedrockPrefix, List<String> blockedIf,
                 List<String> emptyValues) {
    }

    record Sound(String key, float volume, float pitch) {
    }

    static Settings read(@NotNull FileConfiguration c, @NotNull Logger logger) {
        Map<String, Kind> kinds = new LinkedHashMap<>();
        ConfigurationSection types = c.getConfigurationSection("types");
        if (types != null) {
            for (String name : types.getKeys(false)) {
                ConfigurationSection t = types.getConfigurationSection(name);
                if (t == null) {
                    continue;
                }
                kinds.put(name.toLowerCase(Locale.ROOT), new Kind(t.getStringList("debut"), t.getStringList("clic"),
                    t.getStringList("arret"), t.getStringList("fin")));
            }
        }
        Camera camera = new Camera(
            Math.max(1.0, c.getDouble("camera.distance")),
            Math.max(0.05, c.getDouble("camera.marge-murs")),
            Math.max(1, Math.min(59, c.getInt("camera.lissage-ticks"))),
            Math.max(0, Math.min(7, c.getInt("camera.retard-ticks"))),
            Math.max(1, c.getInt("camera.sortie-ticks")),
            Math.max(1, c.getInt("camera.retour-ticks")));
        Stand stand = new Stand(
            c.getString("double.nom", ""),
            c.getDouble("double.marche"),
            c.getDouble("double.course"),
            c.getDouble("double.vol"),
            c.getDouble("double.vol-vertical"),
            c.getDouble("double.saut"),
            Math.max(1.0, c.getDouble("double.rayon")),
            Math.max(1.0, c.getDouble("double.hauteur")),
            Math.max(0.0, c.getDouble("double.chute-max")),
            Math.max(0, c.getInt("double.clic-delai-ticks")));
        Set<Material> forbidden = new HashSet<>();
        for (String name : c.getStringList("corps.blocs-interdits")) {
            Material material = NomsJeu.materiau(name, logger, "config.yml (corps.blocs-interdits)");
            if (material != null) {
                forbidden.add(material);
            }
        }
        Body body = new Body(c.getBoolean("corps.invisible-pour-soi"), c.getBoolean("corps.rejoint-le-double"),
            Set.copyOf(forbidden));
        Rules rules = new Rules(
            Math.max(0, c.getInt("regles.apres-degats-secondes")) * 20,
            Math.max(0, c.getInt("regles.essais-max")),
            version(c.getString("regles.version-minimale", "")),
            c.getString("regles.prefixe-bedrock", ""),
            c.getStringList("regles.bloque-si"),
            c.getStringList("regles.valeurs-vides").stream().map(v -> v.toLowerCase(Locale.ROOT)).toList());
        int camera0 = camera.exitTicks() + camera.returnTicks();
        int duration = Math.max(camera0 + 20, c.getInt("duree-secondes") * 20);
        return new Settings(duration, Map.copyOf(kinds), camera, stand, body, rules,
            sound(c.getString("sons.sortie", "")), sound(c.getString("sons.retour", "")), c.getBoolean("debug"));
    }

    /** « 1.21.9 » → {1, 21, 9} ; vide ou illisible = aucune version minimale. */
    private static int[] version(String text) {
        if (text == null || text.isBlank()) {
            return new int[0];
        }
        String[] parts = text.trim().split("\\.");
        int[] out = new int[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                out[i] = Integer.parseInt(parts[i]);
            }
        } catch (NumberFormatException e) {
            return new int[0];
        }
        return out;
    }

    @Nullable
    private static Sound sound(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String[] parts = text.trim().split("\\s+");
        try {
            float volume = parts.length > 1 ? Float.parseFloat(parts[1]) : 1f;
            float pitch = parts.length > 2 ? Float.parseFloat(parts[2]) : 1f;
            return new Sound(parts[0], volume, pitch);
        } catch (NumberFormatException e) {
            return new Sound(parts[0], 1f, 1f);
        }
    }
}
