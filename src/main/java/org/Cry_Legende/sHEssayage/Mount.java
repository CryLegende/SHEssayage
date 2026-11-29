package org.Cry_Legende.sHEssayage;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.teleport.RelativeFlag;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerPositionAndLook;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPassengers;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import io.github.retrooper.packetevents.util.SpigotReflectionUtil;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Monture invisible du joueur pendant l'essai, qui n'existe que chez lui (un item_display sans objet). Monté dessus, son
 * client ne bouge plus le joueur, mais envoie encore ses touches et son regard à chaque tick : le double est dirigé avec
 * eux. La monture porte la caméra : le serveur la déplace, le client lisse chaque déplacement.
 */
final class Mount {

    // Indice de la durée de lissage des déplacements d'une entité d'affichage (teleport_duration) sur 26.3
    private static final int POS_ROT_DURATION = 10;
    // Un passager a les pieds à 0,6 bloc (à la taille 1) sous une entité d'affichage
    static final double RIDER_DROP = 0.6;

    private final int id = SpigotReflectionUtil.generateEntityId();
    private final UUID uuid = UUID.randomUUID();
    private double x;
    private double y;
    private double z;

    /** Fait apparaître la monture chez le joueur et l'y fait monter : ses pieds restent où ils sont. */
    void spawn(@NotNull Player player, @NotNull Vector at, int smoothingTicks) {
        x = at.getX();
        y = at.getY();
        z = at.getZ();
        send(player, new WrapperPlayServerSpawnEntity(id, Optional.of(uuid), EntityTypes.ITEM_DISPLAY,
            new Vector3d(x, y, z), 0f, 0f, 0f, 0, Optional.of(new Vector3d(0, 0, 0))));
        send(player, new WrapperPlayServerEntityMetadata(id, List.of(
            new EntityData<>(POS_ROT_DURATION, EntityDataTypes.INT, smoothingTicks))));
        send(player, new WrapperPlayServerSetPassengers(id, new int[] {player.getEntityId()}));
    }

    /** Déplace la monture (et le joueur assis dessus) ; rien n'est envoyé si elle n'a pas bougé. */
    void move(@NotNull Player player, @NotNull Vector to) {
        double dx = to.getX() - x;
        double dy = to.getY() - y;
        double dz = to.getZ() - z;
        if (dx * dx + dy * dy + dz * dz < 1.0e-6) {
            return;
        }
        x = to.getX();
        y = to.getY();
        z = to.getZ();
        send(player, new WrapperPlayServerEntityTeleport(id, new Vector3d(x, y, z), 0f, 0f, false));
    }

    /** Retire la monture : le client fait descendre le joueur là où elle est. */
    void destroy(@NotNull Player player) {
        send(player, new WrapperPlayServerDestroyEntities(id));
    }

    // Numéro de téléportation que le serveur n'attend jamais (les siens sont positifs) : la confirmation du client est
    // ignorée, seule sa position change
    private static final int CLIENT_ONLY_TELEPORT = -1;

    /**
     * Remet le client à cet endroit sans téléportation côté serveur (le serveur y a déjà le joueur), regard gardé : pour
     * un joueur descendu de la monture quand un autre plugin refuse la téléportation de fin d'essai.
     */
    static void placeClient(@NotNull Player player, @NotNull Location at) {
        send(player, new WrapperPlayServerPlayerPositionAndLook(CLIENT_ONLY_TELEPORT,
            new Vector3d(at.getX(), at.getY(), at.getZ()), new Vector3d(0, 0, 0), 0f, 0f,
            RelativeFlag.YAW.or(RelativeFlag.PITCH)));
    }

    private static void send(Player player, PacketWrapper<?> packet) {
        try {
            PacketEvents.getAPI().getPlayerManager().sendPacketSilently(player, packet);
        } catch (RuntimeException ignored) {
            // joueur en cours de déconnexion
        }
    }
}
