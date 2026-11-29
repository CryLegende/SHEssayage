package org.Cry_Legende.sHEssayage;

import com.destroystokyo.paper.ClientOption;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Essais en cours : départ, tick unique, arrêts. Tout ce qui touche au monde se fait dans le tick (fil principal). */
final class Sessions {

    /**
     * Comment un essai s'arrête. NORMAL : à son terme, ou le joueur rentre lui-même (la caméra est déjà dans ses yeux).
     * INTERRUPTED : coupé (dégâts, commande) ; le joueur est remis dans son corps d'un coup. AWAY : le joueur part
     * ailleurs (téléportation, mort, changement de monde) ; on ne le remet pas dans son corps. GONE : déconnecté.
     */
    enum End { NORMAL, INTERRUPTED, AWAY, GONE }

    private final SHEssayage plugin;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> lastDamage = new ConcurrentHashMap<>();
    private final NamespacedKey modifierKey;
    private final BukkitTask task;
    private int tick;

    Sessions(@NotNull SHEssayage plugin) {
        this.plugin = plugin;
        this.modifierKey = new NamespacedKey(plugin, "essai");
        this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::tickAll, 1L, 1L);
    }

    @Nullable
    Session get(@NotNull UUID player) {
        return sessions.get(player);
    }

    Collection<Session> all() {
        return sessions.values();
    }

    int now() {
        return tick;
    }

    void noteDamage(@NotNull UUID player) {
        lastDamage.put(player, tick);
    }

    void forget(@NotNull UUID player) {
        lastDamage.remove(player);
    }

    // ---- départ

    /** Lance un essai ; rend la clé du message de refus, ou null s'il est lancé. */
    @Nullable
    String start(@NotNull Player player, @NotNull String kindName, @NotNull String cosmetic, @NotNull String displayName) {
        Settings settings = plugin.settings();
        Settings.Kind kind = settings.kinds().get(kindName.toLowerCase(Locale.ROOT));
        if (kind == null) {
            return "type-inconnu";
        }
        Session old = sessions.get(player.getUniqueId());
        if (old != null) {
            finish(old, End.INTERRUPTED);
        }
        if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR || player.isInsideVehicle() || player.isGliding()
            || player.isSwimming() || player.isSleeping() || player.isRiptiding()) {
            return "refus-etat";
        }
        if (blocked(player, settings)) {
            return "refus-etat";
        }
        Integer hurt = lastDamage.get(player.getUniqueId());
        if (hurt != null && tick - hurt < settings.rules().afterDamageTicks()) {
            return "refus-degats";
        }
        boolean flying = player.isFlying();
        if (!flying && !player.isOnGround()) {
            return "refus-etat";
        }
        boolean onSelf = mustTryOnSelf(player, settings);
        Session session = new Session(player, kindName.toLowerCase(Locale.ROOT), kind, cosmetic, displayName, onSelf, tick,
            settings);
        UUID carrier = player.getUniqueId();
        if (!onSelf) {
            Mannequin stand = spawnStand(player, session, settings);
            session.stand = stand;
            carrier = stand.getUniqueId();
            addModifiers(player);
            session.startCamera(settings.camera().smoothingTicks());
            if (settings.body().hideFromSelf()) {
                plugin.selfView().hide(player);
                session.hiddenFromSelf = true;
            }
            sound(player, settings.exitSound());
        }
        sessions.put(player.getUniqueId(), session);
        run(player, session, kind.start(), carrier);
        actionBar(session, settings);
        return null;
    }

    /**
     * Un placeholder de « bloque-si » a une valeur pour ce joueur (une pose de /sit, par exemple) : pas d'essai. Une
     * valeur vide, une des « valeurs-vides » ou le placeholder resté tel quel (plugin absent) ne bloquent pas.
     */
    private boolean blocked(Player player, Settings settings) {
        List<String> checks = settings.rules().blockedIf();
        if (checks.isEmpty() || !Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            return false;
        }
        for (String check : checks) {
            String value = PlaceholderAPI.setPlaceholders(player, check).trim();
            if (!value.isEmpty() && !value.equals(check) && !settings.rules().emptyValues().contains(value.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /** Bedrock, client trop ancien pour voir le mannequin, ou trop d'essais avec double : essai sur soi. */
    private boolean mustTryOnSelf(Player player, Settings settings) {
        String prefix = settings.rules().bedrockPrefix();
        if (player.getUniqueId().getMostSignificantBits() == 0L || (!prefix.isEmpty() && player.getName().startsWith(prefix))) {
            return true;
        }
        long withStand = sessions.values().stream().filter(s -> !s.onSelf).count();
        if (withStand >= settings.rules().maxStands()) {
            return true;
        }
        int[] minimum = settings.rules().minimumVersion();
        if (minimum.length > 0) {
            ClientVersion version = PacketEvents.getAPI().getPlayerManager().getClientVersion(player);
            if (version != null && version != ClientVersion.UNKNOWN && older(version.getReleaseName(), minimum)) {
                return true;
            }
        }
        return false;
    }

    private static boolean older(String release, int[] minimum) {
        String[] parts = release.split("\\.");
        for (int i = 0; i < minimum.length; i++) {
            int have;
            try {
                have = i < parts.length ? Integer.parseInt(parts[i].replaceAll("[^0-9]", "")) : 0;
            } catch (NumberFormatException e) {
                return false;
            }
            if (have != minimum[i]) {
                return have < minimum[i];
            }
        }
        return false;
    }

    /** Le double : un mannequin au skin, à l'équipement, à la taille et au nom du joueur, visible de lui seul. */
    private Mannequin spawnStand(Player player, Session session, Settings settings) {
        Location at = session.body.clone();
        at.setPitch(0f);
        String name = settings.stand().name();
        if (!name.isBlank() && Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            name = PlaceholderAPI.setPlaceholders(player, name);
        } else if (!name.isBlank()) {
            name = name.replace("%player_name%", player.getName());
        }
        // Un placeholder sans extension (plugin absent) reste tel quel : il est retiré plutôt qu'affiché
        String shownName = name.replaceAll("%[A-Za-z0-9_]+%", "").trim();
        Mannequin stand = player.getWorld().spawn(at, Mannequin.class, m -> {
            m.setVisibleByDefault(false);
            m.setPersistent(false);
            m.setInvulnerable(true);
            m.setSilent(true);
            m.setCollidable(false);
            m.setGravity(!session.flying);
            m.setRemoveWhenFarAway(false);
            // Jamais de passage par un portail : le double reste dans le monde du corps
            m.setPortalCooldown(Integer.MAX_VALUE);
            m.setProfile(ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
            m.setSkinParts(player.getClientOption(ClientOption.SKIN_PARTS));
            m.setMainHand(player.getMainHand());
            m.setDescription(null);
            if (!shownName.isBlank()) {
                m.customName(Texts.component(shownName));
                m.setCustomNameVisible(true);
            }
            copyEquipment(player, m);
            AttributeInstance scale = m.getAttribute(Attribute.SCALE);
            if (scale != null) {
                scale.setBaseValue(Session.scale(player));
            }
        });
        player.showEntity(plugin, stand);
        return stand;
    }

    static void copyEquipment(Player player, Mannequin stand) {
        EntityEquipment from = player.getEquipment();
        EntityEquipment to = stand.getEquipment();
        to.setHelmet(copy(from.getHelmet()));
        to.setChestplate(copy(from.getChestplate()));
        to.setLeggings(copy(from.getLeggings()));
        to.setBoots(copy(from.getBoots()));
        to.setItemInMainHand(copy(from.getItemInMainHand()));
        to.setItemInOffHand(copy(from.getItemInOffHand()));
    }

    private static ItemStack copy(@Nullable ItemStack item) {
        return item == null ? null : item.clone();
    }

    /**
     * Pendant l'essai, le serveur ne reçoit plus la position du joueur : pas de gravité (il tomberait côté serveur), et
     * aucune portée pour viser un bloc ou une entité depuis la caméra (pas de clic par accident). Modificateurs
     * temporaires : jamais enregistrés, ils ne survivent pas à un arrêt brutal du serveur.
     */
    private void addModifiers(Player player) {
        modifier(player, Attribute.GRAVITY, true);
        modifier(player, Attribute.BLOCK_INTERACTION_RANGE, true);
        modifier(player, Attribute.ENTITY_INTERACTION_RANGE, true);
    }

    private void removeModifiers(Player player) {
        modifier(player, Attribute.GRAVITY, false);
        modifier(player, Attribute.BLOCK_INTERACTION_RANGE, false);
        modifier(player, Attribute.ENTITY_INTERACTION_RANGE, false);
    }

    private void modifier(Player player, Attribute attribute, boolean add) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) {
            return;
        }
        instance.removeModifier(modifierKey);
        if (add) {
            instance.addTransientModifier(new AttributeModifier(modifierKey, -1.0,
                AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
        }
    }

    // ---- tick

    private void tickAll() {
        int now = ++tick;
        Settings settings = plugin.settings();
        for (Session session : new ArrayList<>(sessions.values())) {
            Player player = session.player;
            if (!player.isOnline()) {
                finish(session, End.GONE);
                continue;
            }
            if (session.awayAsked) {
                finish(session, End.AWAY);
                continue;
            }
            if (session.interruptAsked) {
                finish(session, End.INTERRUPTED);
                continue;
            }
            if (session.onSelf) {
                if (now >= session.endTick) {
                    finish(session, End.NORMAL);
                } else if ((now - session.startTick) % 20 == 0) {
                    actionBar(session, settings);
                }
                continue;
            }
            Mannequin stand = session.stand;
            if (stand == null || !stand.isValid() || stand.getWorld() != player.getWorld()) {
                finish(session, End.INTERRUPTED);
                continue;
            }
            if (session.equipmentChanged) {
                session.equipmentChanged = false;
                copyEquipment(player, stand);
            }
            boolean done;
            long t0 = System.nanoTime();
            try {
                done = session.tick(now, settings);
                session.tickNanos += System.nanoTime() - t0;
                session.tickCount++;
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Essai de " + player.getName() + " arrêté après une erreur : " + e);
                finish(session, End.INTERRUPTED);
                continue;
            }
            if (session.clickedAt(now)) {
                run(player, session, session.kind.click(), stand.getUniqueId());
            }
            if (done) {
                finish(session, End.NORMAL);
            } else if ((now - session.startTick) % 20 == 0) {
                actionBar(session, settings);
            }
        }
    }

    private void actionBar(Session session, Settings settings) {
        int left = Math.max(0, (session.endTick - tick + 19) / 20);
        String text = plugin.texts().get(session.onSelf ? "barre-sur-soi" : "barre", Map.of(
            "{nom}", session.displayName, "{secondes}", String.valueOf(left)));
        if (!text.isEmpty()) {
            session.player.sendActionBar(Texts.component(text));
        }
    }

    // ---- fin

    /**
     * Fin d'un essai. Le joueur descend de sa monture (son client était à la caméra) puis son corps est placé. NORMAL : la
     * caméra est déjà rentrée dans la tête du double, et le corps le rejoint là ; s'il ne le peut pas (place prise, bloc
     * interdit, vide), la caméra est rentrée dans les yeux du corps, qui reste où il était. INTERRUPTED : le corps reste
     * où il était, la caméra y revient d'un coup. GONE : joueur parti, rien à lui envoyer (le serveur l'a toujours gardé
     * à sa place).
     */
    void finish(@NotNull Session session, @NotNull End end) {
        if (session.ending) {
            return;
        }
        session.ending = true;
        sessions.remove(session.player.getUniqueId(), session);
        Player player = session.player;
        if (plugin.settings().debug()) {
            plugin.getLogger().info("Essai de " + player.getName() + " (" + session.kindName + " " + session.cosmetic + ") terminé : "
                + end + ", " + (tick - session.startTick) + " ticks" + (session.onSelf ? ", sur soi" : "")
                + (session.tickCount > 0 ? String.format(", %.1f µs par tick", session.tickNanos / 1000.0 / session.tickCount) : ""));
        }
        if (!session.onSelf) {
            if (session.mount != null && end != End.GONE) {
                session.mount.destroy(player);
            }
            if (end == End.NORMAL || end == End.INTERRUPTED) {
                Mannequin stand = session.stand;
                boolean joined = end == End.NORMAL && session.joinsStand && stand != null
                    && session.standSpotSafe(stand, plugin.settings()) && teleport(session, stand.getLocation());
                if (!joined && !teleport(session, session.body.clone())) {
                    // Téléportation refusée par un autre plugin : le client, descendu de la monture là où était la
                    // caméra, est remis à la place du corps, où le serveur l'a toujours gardé
                    Mount.placeClient(player, session.body);
                }
                sound(player, plugin.settings().returnSound());
            }
            if (session.hiddenFromSelf) {
                if (end == End.GONE) {
                    plugin.selfView().forget(player.getUniqueId());
                } else {
                    plugin.selfView().show(player);
                }
            }
            removeModifiers(player);
            if (session.stand != null) {
                session.stand.remove();
            }
        }
        UUID carrier = session.stand != null ? session.stand.getUniqueId() : player.getUniqueId();
        run(player, session, session.kind.stop(), carrier);
        if (end == End.NORMAL && player.isOnline()) {
            run(player, session, session.kind.end(), carrier);
        }
    }

    /** Téléportation de l'essai, regard du joueur gardé ; false si un autre plugin l'a refusée. */
    private boolean teleport(Session session, Location to) {
        Player player = session.player;
        Location at = to.clone();
        at.setYaw(player.getYaw());
        at.setPitch(player.getPitch());
        plugin.listener().ownTeleport(player.getUniqueId(), true);
        try {
            if (!player.teleport(at)) {
                return false;
            }
        } finally {
            plugin.listener().ownTeleport(player.getUniqueId(), false);
        }
        player.setFallDistance(0f);
        if (session.flying && player.getAllowFlight() && !player.isFlying()) {
            player.setFlying(true);
        }
        return true;
    }

    /**
     * Le joueur va être téléporté par autre chose que l'essai : la monture disparaît avant la téléportation (sinon
     * son client resterait assis à la caméra), le reste suit au tick (dans un écouteur, pas de téléportation).
     */
    void dismountNow(@NotNull Session session) {
        Mount mount = session.mount;
        if (!session.onSelf && mount != null && !session.ending && !session.awayAsked) {
            session.awayAsked = true;
            mount.destroy(session.player);
        }
    }

    /** Arrêt du plugin : chacun rentre dans son corps tout de suite. */
    void shutdown() {
        task.cancel();
        for (Session session : new ArrayList<>(sessions.values())) {
            finish(session, session.player.isOnline() ? End.INTERRUPTED : End.GONE);
        }
    }

    // ---- commandes et sons

    private void run(Player player, Session session, List<String> lines, UUID carrier) {
        int seconds = (session.endTick - session.startTick) / 20;
        for (String line : lines) {
            String filled = line.replace("{joueur}", player.getName())
                .replace("{type}", session.kindName)
                .replace("{id}", session.cosmetic)
                .replace("{nom}", session.displayName)
                .replace("{duree}", String.valueOf(seconds))
                .replace("{double}", carrier.toString())
                .trim();
            try {
                if (filled.startsWith("[player]")) {
                    if (player.isOnline()) {
                        player.performCommand(filled.substring(8).trim());
                    }
                } else {
                    String command = filled.startsWith("[console]") ? filled.substring(9).trim() : filled;
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.startsWith("/") ? command.substring(1) : command);
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Commande « " + filled + " » de l'essai de " + player.getName() + " en erreur : " + e);
            }
        }
    }

    private static void sound(Player player, @Nullable Settings.Sound sound) {
        if (sound != null && player.isOnline()) {
            player.playSound(player.getLocation(), sound.key(), SoundCategory.MASTER, sound.volume(), sound.pitch());
        }
    }

}
