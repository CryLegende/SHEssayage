package org.Cry_Legende.sHEssayage;

import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Événements autour d'un essai. Ils peuvent venir de plusieurs fils : ils ne font que poser des drapeaux lus par le tick,
 * sauf la monture retirée avant une téléportation (un paquet, sans danger depuis n'importe quel fil).
 */
final class EssayageListener implements Listener {

    private final SHEssayage plugin;
    private final Set<UUID> ownTeleports = ConcurrentHashMap.newKeySet();

    EssayageListener(@NotNull SHEssayage plugin) {
        this.plugin = plugin;
    }

    void ownTeleport(@NotNull UUID player, boolean on) {
        if (on) {
            ownTeleports.add(player);
        } else {
            ownTeleports.remove(player);
        }
    }

    /** Essai avec double en cours pour ce joueur (pas sur soi), ou null. */
    @Nullable
    private Session outside(@Nullable Object who) {
        if (!(who instanceof Player player)) {
            return null;
        }
        Session session = plugin.sessions().get(player.getUniqueId());
        return session != null && !session.onSelf && !session.ending ? session : null;
    }

    private void cancelOutside(Object who, Cancellable event) {
        if (outside(who) != null) {
            event.setCancelled(true);
        }
    }

    // ---- gestes du joueur pendant l'essai

    /** Touches : un appui sur la touche pour s'accroupir fait rentrer dans le corps, un saut est gardé pour le tick. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInput(PlayerInputEvent event) {
        Session session = outside(event.getPlayer());
        if (session == null) {
            return;
        }
        if (event.getInput().isSneak()) {
            session.sneakPressed = true;
        }
        if (event.getInput().isJump()) {
            session.jumpPressed = true;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerAnimationEvent event) {
        Session session = outside(event.getPlayer());
        if (session != null && event.getAnimationType() == PlayerAnimationType.ARM_SWING) {
            session.clickAsked = true;
        }
    }

    /** Autre objet en main : le double le prend, et le joueur caché à lui-même ne le voit pas dans sa main. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        Session session = outside(event.getPlayer());
        if (session != null) {
            session.equipmentChanged = true;
            if (session.hiddenFromSelf) {
                plugin.selfView().selected(event.getPlayer(), event.getNewSlot());
            }
        }
    }

    // Le corps resté sur place n'agit pas : rien n'est cassé, posé, utilisé ou jeté pendant l'essai
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        cancelOutside(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        cancelOutside(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        cancelOutside(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        cancelOutside(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        cancelOutside(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        cancelOutside(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        cancelOutside(event.getPlayer(), event);
    }

    // Inventaire ouvert pendant l'essai (le client l'ouvre seul) : il montre des cases vides, aucun clic n'y est pris
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        cancelOutside(event.getWhoClicked(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        cancelOutside(event.getWhoClicked(), event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        cancelOutside(event.getDamager(), event);
        if (event.getEntity() instanceof Mannequin && isStand(event.getEntity().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    private boolean isStand(UUID entity) {
        for (Session session : plugin.sessions().all()) {
            if (session.stand != null && session.stand.getUniqueId().equals(entity)) {
                return true;
            }
        }
        return false;
    }

    // ---- ce qui arrête l'essai

    /** Des dégâts reçus : l'essai s'arrête et le joueur rentre dans son corps ; un nouvel essai attend un peu. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        plugin.sessions().noteDamage(player.getUniqueId());
        Session session = outside(player);
        if (session != null) {
            session.interruptAsked = true;
        }
    }

    /** Téléporté par autre chose que l'essai : il descend de la monture avant de partir, sans revenir à son corps. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (ownTeleports.contains(event.getPlayer().getUniqueId())) {
            return;
        }
        Session session = outside(event.getPlayer());
        if (session != null) {
            plugin.sessions().dismountNow(session);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        Session session = outside(event.getPlayer());
        if (session != null) {
            plugin.sessions().dismountNow(session);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Session session = outside(event.getPlayer());
        if (session != null) {
            plugin.sessions().dismountNow(session);
        }
    }

    /** Un menu s'ouvre (commande tapée pendant l'essai) : le joueur rentre dans son corps pour s'en servir. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        Session session = outside(event.getPlayer());
        if (session != null) {
            session.interruptAsked = true;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent event) {
        Session session = outside(event.getPlayer());
        if (session != null) {
            session.interruptAsked = true;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Session session = plugin.sessions().get(id);
        if (session != null) {
            plugin.sessions().finish(session, Sessions.End.GONE);
        }
        plugin.sessions().forget(id);
        ownTeleports.remove(id);
    }
}
