package org.Cry_Legende.sHEssayage;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerHeldItemChange;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPlayerInventory;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pendant un essai avec double, le joueur ne se voit pas : ni son corps assis sur la monture (vue F5), ni son bras, ni ce
 * qu'il tient ou porte. Tout se joue dans les paquets envoyés à lui seul : son entité lui est dite invisible, et ses
 * pièces d'armure, sa seconde main et l'objet en main lui sont montrés vides. Les autres le voient comme d'habitude, et
 * son inventaire ne change pas (le serveur garde ses vrais objets ; le client les retrouve à la fin de l'essai).
 * <p>
 * Les paquets passent sur les fils réseau : l'état de chaque joueur caché est lu et écrit sans verrou (champs volatils).
 * Sans essai en cours, chaque paquet ne coûte qu'un test sur une table vide.
 */
final class SelfView extends PacketListenerAbstract {

    private static final byte INVISIBLE = 0x20;
    // Inventaire du joueur (fenêtre 0) : armure de 5 (tête) à 8 (pieds), barre de 36 à 44, seconde main 45
    private static final int MENU_ARMOR_FIRST = 5;
    private static final int MENU_ARMOR_LAST = 8;
    private static final int MENU_HOTBAR = 36;
    private static final int MENU_OFFHAND = 45;
    // Paquet d'un objet de l'inventaire : barre de 0 à 8, armure de 36 (pieds) à 39 (tête), seconde main 40
    private static final int INVENTORY_ARMOR_FIRST = 36;
    private static final int INVENTORY_OFFHAND = 40;

    private static final class Hidden {
        final int entityId;
        /** Case de la barre tenue en main, cachée avec l'armure et la seconde main. */
        volatile int selected;
        /** Vrais drapeaux de l'entité (feu, accroupi, invisible...), rendus au joueur à la fin de l'essai. */
        volatile byte realFlags;

        Hidden(int entityId, int selected, byte realFlags) {
            this.entityId = entityId;
            this.selected = selected;
            this.realFlags = realFlags;
        }
    }

    private final Plugin plugin;
    private final Map<UUID, Hidden> hidden = new ConcurrentHashMap<>();

    SelfView(@NotNull Plugin plugin) {
        super(PacketListenerPriority.HIGH);
        this.plugin = plugin;
    }

    /** Le joueur cesse de se voir (fil du joueur). */
    void hide(@NotNull Player player) {
        Hidden h = new Hidden(player.getEntityId(), player.getInventory().getHeldItemSlot(), flags(player));
        hidden.put(player.getUniqueId(), h);
        sendFlags(player, h.entityId, (byte) (h.realFlags | INVISIBLE));
        // Renvoyé tel quel par le serveur, le contenu passe par le filtre : armure et mains arrivent vides
        player.updateInventory();
    }

    /** Le joueur se revoit : vrais drapeaux et vrai inventaire renvoyés (fil du joueur). */
    void show(@NotNull Player player) {
        Hidden h = hidden.remove(player.getUniqueId());
        if (h == null || !player.isOnline()) {
            return;
        }
        sendFlags(player, h.entityId, h.realFlags);
        player.updateInventory();
    }

    void forget(@NotNull UUID player) {
        hidden.remove(player);
    }

    /** Une autre case de la barre est prise en main : l'objet de l'ancienne revient, celui de la nouvelle est caché. */
    void selected(@NotNull Player player, int slot) {
        Hidden h = hidden.get(player.getUniqueId());
        if (h != null && h.selected != slot) {
            h.selected = slot;
            player.updateInventory();
        }
    }

    // ---- paquets

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (hidden.isEmpty()) {
            return;
        }
        PacketTypeCommon type = event.getPacketType();
        if (type != PacketType.Play.Server.ENTITY_METADATA && type != PacketType.Play.Server.WINDOW_ITEMS
            && type != PacketType.Play.Server.SET_SLOT && type != PacketType.Play.Server.SET_PLAYER_INVENTORY
            && type != PacketType.Play.Server.HELD_ITEM_CHANGE) {
            return;
        }
        UUID id = event.getUser().getUUID();
        Hidden h = id == null ? null : hidden.get(id);
        if (h == null) {
            return;
        }
        try {
            if (type == PacketType.Play.Server.ENTITY_METADATA) {
                invisible(event, h);
            } else if (type == PacketType.Play.Server.WINDOW_ITEMS) {
                WrapperPlayServerWindowItems packet = new WrapperPlayServerWindowItems(event);
                if (packet.getWindowId() == 0) {
                    List<ItemStack> items = new ArrayList<>(packet.getItems());
                    boolean changed = false;
                    for (int slot = 0; slot < items.size(); slot++) {
                        if (hiddenMenuSlot(slot, h) && !items.get(slot).isEmpty()) {
                            items.set(slot, ItemStack.EMPTY);
                            changed = true;
                        }
                    }
                    if (changed) {
                        packet.setItems(items);
                        event.markForReEncode(true);
                    }
                }
            } else if (type == PacketType.Play.Server.SET_SLOT) {
                WrapperPlayServerSetSlot packet = new WrapperPlayServerSetSlot(event);
                if (packet.getWindowId() == 0 && hiddenMenuSlot(packet.getSlot(), h) && !packet.getItem().isEmpty()) {
                    packet.setItem(ItemStack.EMPTY);
                    event.markForReEncode(true);
                }
            } else if (type == PacketType.Play.Server.SET_PLAYER_INVENTORY) {
                WrapperPlayServerSetPlayerInventory packet = new WrapperPlayServerSetPlayerInventory(event);
                int slot = packet.getSlot();
                boolean hide = slot == h.selected || (slot >= INVENTORY_ARMOR_FIRST && slot <= INVENTORY_OFFHAND);
                if (hide && !packet.getStack().isEmpty()) {
                    packet.setStack(ItemStack.EMPTY);
                    event.markForReEncode(true);
                }
            } else {
                // Le serveur change lui-même la case tenue : la nouvelle sera cachée au prochain envoi de l'inventaire
                int slot = new WrapperPlayServerHeldItemChange(event).getSlot();
                if (slot != h.selected && slot >= 0 && slot <= 8) {
                    h.selected = slot;
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        Player player = Bukkit.getPlayer(id);
                        if (player != null && hidden.get(id) == h) {
                            player.updateInventory();
                        }
                    });
                }
            }
        } catch (RuntimeException ignored) {
            // paquet illisible : envoyé tel quel
        }
    }

    /** Joueur caché en mode créatif : son client ne réécrit pas son inventaire avec les cases vides qu'il croit voir. */
    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (hidden.isEmpty() || event.getPacketType() != PacketType.Play.Client.CREATIVE_INVENTORY_ACTION) {
            return;
        }
        UUID id = event.getUser().getUUID();
        if (id != null && hidden.containsKey(id)) {
            event.setCancelled(true);
        }
    }

    @SuppressWarnings("unchecked")
    private static void invisible(PacketSendEvent event, Hidden h) {
        WrapperPlayServerEntityMetadata packet = new WrapperPlayServerEntityMetadata(event);
        if (packet.getEntityId() != h.entityId) {
            return;
        }
        for (EntityData<?> data : packet.getEntityMetadata()) {
            if (data.getIndex() == 0 && data.getValue() instanceof Byte flags) {
                h.realFlags = flags;
                if ((flags & INVISIBLE) == 0) {
                    ((EntityData<Byte>) data).setValue((byte) (flags | INVISIBLE));
                    event.markForReEncode(true);
                }
            }
        }
    }

    private static boolean hiddenMenuSlot(int slot, Hidden h) {
        return (slot >= MENU_ARMOR_FIRST && slot <= MENU_ARMOR_LAST) || slot == MENU_OFFHAND || slot == MENU_HOTBAR + h.selected;
    }

    private static void sendFlags(Player player, int entityId, byte flags) {
        try {
            PacketEvents.getAPI().getPlayerManager().sendPacketSilently(player,
                new WrapperPlayServerEntityMetadata(entityId, List.of(new EntityData<>(0, EntityDataTypes.BYTE, flags))));
        } catch (RuntimeException ignored) {
            // joueur en cours de déconnexion
        }
    }

    /** Drapeaux de l'entité tels que le serveur les connaît (index 0 des données d'entité). */
    private static byte flags(Player player) {
        int flags = 0;
        if (player.getFireTicks() > 0) {
            flags |= 0x01;
        }
        if (player.isSneaking()) {
            flags |= 0x02;
        }
        if (player.isSprinting()) {
            flags |= 0x08;
        }
        if (player.isSwimming()) {
            flags |= 0x10;
        }
        if (player.isInvisible()) {
            flags |= INVISIBLE;
        }
        if (player.isGlowing()) {
            flags |= 0x40;
        }
        if (player.isGliding()) {
            flags |= 0x80;
        }
        return (byte) flags;
    }
}
