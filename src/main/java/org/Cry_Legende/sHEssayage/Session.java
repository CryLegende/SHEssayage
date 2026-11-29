package org.Cry_Legende.sHEssayage;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * Un essai en cours. Avec double : le corps du joueur reste sur place (pour le serveur et pour les autres), son client
 * est assis sur une monture invisible qui porte la caméra, et ses touches dirigent un mannequin à son image, qu'il est
 * seul à voir. La caméra sort de ses yeux, suit le double comme la vue F5 (la souris tourne autour de lui, jamais à
 * travers un bloc), puis rentre à la fin dans la tête du double, où le corps vient le rejoindre (ou dans les yeux du
 * corps, si le double est à un endroit où le corps ne peut pas aller). Sur soi (Bedrock, vieux client) : rien de tout
 * cela, le cosmétique est porté par le joueur lui-même pendant la durée de l'essai.
 */
final class Session {

    enum Phase { OUT, FREE, BACK }

    final Player player;
    final String kindName;
    final Settings.Kind kind;
    final String cosmetic;
    final String displayName;
    final boolean onSelf;
    /** Endroit où le corps reste, regard d'origine compris. */
    final Location body;
    final boolean flying;
    final int startTick;
    final int endTick;

    @Nullable volatile Mannequin stand;
    @Nullable volatile Mount mount;

    Phase phase = Phase.OUT;
    int phaseStart;
    private Vector phaseFrom;
    private Vector camera;
    // Têtes du double aux derniers ticks : la caméra vise la position que le client affiche (il lisse les déplacements
    // du mannequin sur quelques ticks), pas celle, en avance, que le serveur connaît
    private final Vector[] heads = new Vector[8];
    private int headCount;
    // Dernier calcul de la place de la caméra : refait seulement si la cible ou le regard ont changé
    private Vector lastTarget;
    private float lastYaw = Float.NaN;
    private float lastPitch = Float.NaN;
    private Vector lastWanted;
    private float standYaw;
    private int lastClickTick = Integer.MIN_VALUE / 2;

    // Écrits par les écouteurs (n'importe quel fil), lus par le tick. Un appui court (entre deux ticks) n'est vu que
    // par l'événement de touches : il est gardé jusqu'au tick suivant
    volatile boolean sneakPressed;
    volatile boolean jumpPressed;
    volatile boolean clickAsked;
    /** Raison d'un arrêt demandé hors du tick (dégâts, mort...) : traité au tick suivant. */
    volatile boolean interruptAsked;
    /** Le joueur part ailleurs (téléportation, mort...) : fin sans retour dans le corps, au tick suivant. */
    volatile boolean awayAsked;
    /** L'objet en main a changé : le double le reprend au tick suivant. */
    volatile boolean equipmentChanged;
    /** Le tick a commencé la fin : plus rien ne doit la relancer. */
    boolean ending;
    /** Le joueur ne se voit plus (corps, bras, objets) : il se revoit à la fin. */
    boolean hiddenFromSelf;
    /** Retour en cours vers la tête du double, que le corps rejoindra (sinon vers les yeux du corps). */
    boolean joinsStand;
    /** Temps passé dans le tick de cet essai (mesure affichée en debug). */
    long tickNanos;
    int tickCount;


    // Fixés au début de l'essai (le corps ne bouge pas)
    private final Vector bodyEye;
    private final double eyeAboveMount;

    Session(Player player, String kindName, Settings.Kind kind, String cosmetic, String displayName, boolean onSelf,
            int now, Settings settings) {
        this.player = player;
        this.kindName = kindName;
        this.kind = kind;
        this.cosmetic = cosmetic;
        this.displayName = displayName;
        this.onSelf = onSelf;
        this.body = player.getLocation().clone();
        this.flying = player.isFlying();
        this.startTick = now;
        this.endTick = now + settings.durationTicks();
        this.phaseStart = now;
        this.standYaw = body.getYaw();
        this.bodyEye = body.toVector().add(new Vector(0, player.getEyeHeight(), 0));
        this.eyeAboveMount = player.getEyeHeight() - Mount.RIDER_DROP * scale(player);
    }

    /** Yeux du corps resté sur place. */
    Vector bodyEye() {
        return bodyEye.clone();
    }

    /** Écart vertical entre la monture et les yeux du joueur assis dessus. */
    double eyeAboveMount() {
        return eyeAboveMount;
    }

    void startCamera(int smoothingTicks) {
        camera = bodyEye();
        phaseFrom = camera.clone();
        mount = new Mount();
        mount.spawn(player, camera.clone().subtract(new Vector(0, eyeAboveMount(), 0)), smoothingTicks);
    }

    /**
     * Un tick de l'essai avec double : touches du joueur → déplacement du double, puis place de la caméra. Rend true
     * quand le retour dans le corps est terminé.
     */
    boolean tick(int now, @NotNull Settings settings) {
        Mannequin m = stand;
        Mount carrier = mount;
        if (m == null || carrier == null) {
            return true;
        }
        org.bukkit.Input input = player.getCurrentInput();
        boolean sneak = sneakPressed;
        sneakPressed = false;
        Settings.Camera cam = settings.camera();
        if (phase != Phase.BACK && (sneak || now >= endTick - cam.returnTicks())) {
            phase = Phase.BACK;
            phaseStart = now;
            phaseFrom = camera.clone();
            joinsStand = settings.body().joinsStand() && standSpotSafe(m, settings);
        }
        if (phase == Phase.FREE) {
            steer(m, input, settings.stand());
        } else {
            hold(m);
        }
        keepNearBody(m, settings.stand());

        Vector target = delayedHead(m.getEyeLocation().toVector(), cam.delayTicks());
        Location look = player.getLocation();
        Vector wanted;
        if (lastWanted != null && target.equals(lastTarget) && look.getYaw() == lastYaw && look.getPitch() == lastPitch) {
            wanted = lastWanted.clone();
        } else {
            wanted = chase(target, cam);
            lastTarget = target.clone();
            lastYaw = look.getYaw();
            lastPitch = look.getPitch();
            lastWanted = wanted.clone();
        }
        boolean done = false;
        switch (phase) {
            case OUT -> {
                double t = (double) (now - phaseStart) / cam.exitTicks();
                camera = lerp(phaseFrom, wanted, easeOut(t));
                if (t >= 1) {
                    phase = Phase.FREE;
                    phaseStart = now;
                }
            }
            case FREE -> camera = wanted;
            case BACK -> {
                double t = (double) (now - phaseStart) / cam.returnTicks();
                camera = lerp(phaseFrom, joinsStand ? target : bodyEye(), easeIn(t));
                done = t >= 1;
            }
        }
        if (!awayAsked) {
            carrier.move(player, camera.clone().subtract(new Vector(0, eyeAboveMount(), 0)));
        }


        if (clickAsked) {
            clickAsked = false;
            if (phase != Phase.BACK && now - lastClickTick >= settings.stand().clickCooldownTicks()) {
                lastClickTick = now;
                m.swingMainHand();
                return done;
            }
        }
        return done;
    }

    /** Clic accepté au dernier tick (les commandes « clic » du type sont lancées par le gestionnaire). */
    boolean clickedAt(int now) {
        return lastClickTick == now;
    }

    /** Tête du double il y a « delay » ticks (la plus ancienne connue au début de l'essai). */
    private Vector delayedHead(Vector now, int delay) {
        heads[headCount % heads.length] = now;
        headCount++;
        int back = Math.min(Math.min(delay, heads.length - 1), headCount - 1);
        return heads[(headCount - 1 - back) % heads.length].clone();
    }

    // ---- déplacement du double

    /** Touches → vitesse du double, dans le repère de la caméra (avant = où le joueur regarde). */
    private void steer(Mannequin m, org.bukkit.Input input, Settings.Stand s) {
        double forward = (input.isForward() ? 1 : 0) - (input.isBackward() ? 1 : 0);
        double left = (input.isLeft() ? 1 : 0) - (input.isRight() ? 1 : 0);
        Location look = player.getLocation();
        double yaw = Math.toRadians(look.getYaw());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double lx = Math.cos(yaw);
        double lz = Math.sin(yaw);
        Vector velocity = m.getVelocity();
        double mx;
        double my;
        double mz;
        if (flying) {
            Vector dir = look.getDirection();
            mx = dir.getX() * forward + lx * left;
            my = dir.getY() * forward;
            mz = dir.getZ() * forward + lz * left;
            double len = Math.sqrt(mx * mx + my * my + mz * mz);
            if (len > 1.0e-6) {
                mx = mx / len * s.fly();
                my = my / len * s.fly();
                mz = mz / len * s.fly();
            }
            if (input.isJump() || jumpPressed) {
                my = Math.max(my, s.flyVertical());
                jumpPressed = false;
            }
        } else {
            mx = fx * forward + lx * left;
            mz = fz * forward + lz * left;
            double len = Math.hypot(mx, mz);
            double speed = input.isSprint() ? s.sprint() : s.walk();
            if (len > 1.0e-6) {
                mx = mx / len * speed;
                mz = mz / len * speed;
            }
            my = velocity.getY();
            if ((input.isJump() || jumpPressed) && m.isOnGround()) {
                my = s.jump();
                jumpPressed = false;
            }
        }
        Location at = m.getLocation();
        // Laisse : la part de la vitesse qui éloigne du corps au-delà du rayon est retirée (le double glisse le long)
        double cx = at.getX() - body.getX();
        double cz = at.getZ() - body.getZ();
        double nx = cx + mx;
        double nz = cz + mz;
        if (nx * nx + nz * nz > s.radius() * s.radius()) {
            double cl = Math.hypot(cx, cz);
            if (cl > 1.0e-6) {
                double ux = cx / cl;
                double uz = cz / cl;
                double radial = mx * ux + mz * uz;
                if (radial > 0) {
                    mx -= radial * ux;
                    mz -= radial * uz;
                }
            }
        }
        double dy = at.getY() - body.getY();
        if ((dy > s.height() && my > 0) || (dy < -s.height() && my < 0)) {
            my = flying ? 0 : my;
        }
        // Bord : à pied, le double s'arrête comme un joueur accroupi devant un vide plus haut que chute-max
        if (!flying && (mx != 0 || mz != 0) && m.isOnGround()) {
            double len = Math.hypot(mx, mz);
            double ax = at.getX() + mx + mx / len * 0.3;
            double az = at.getZ() + mz + mz / len * 0.3;
            if (!supported(at.getWorld(), ax, at.getY(), az, s.maxDrop())) {
                mx = 0;
                mz = 0;
            }
        }
        boolean still = mx * mx + mz * mz < 1.0e-8 && Math.abs(my - velocity.getY()) < 1.0e-6
            && velocity.getX() * velocity.getX() + velocity.getZ() * velocity.getZ() < 1.0e-6 && (flying ? Math.abs(my) < 1.0e-6 : true);
        if (!still) {
            m.setVelocity(new Vector(mx, my, mz));
        }
        if (mx * mx + mz * mz > 1.0e-6) {
            float wantedYaw = (float) Math.toDegrees(Math.atan2(-mx, mz));
            float turned = approach(standYaw, wantedYaw, 30f);
            if (Math.abs(turned - standYaw) > 0.5f) {
                standYaw = turned;
                m.setRotation(standYaw, 0f);
            }
        }
    }

    /** Pendant la sortie et le retour, le double ne bouge pas (il tombe s'il marchait au-dessus du vide). */
    private void hold(Mannequin m) {
        Vector v = m.getVelocity();
        if (v.getX() * v.getX() + v.getZ() * v.getZ() > 1.0e-6 || (flying && Math.abs(v.getY()) > 1.0e-6)) {
            m.setVelocity(new Vector(0, flying ? 0 : v.getY(), 0));
        }
    }

    /** Filet : un double tombé loin sous le corps (vide, trou) revient là où le corps est resté. */
    private void keepNearBody(Mannequin m, Settings.Stand s) {
        if (m.getLocation().getY() < body.getY() - s.height() - 2) {
            m.teleport(body);
            m.setVelocity(new Vector());
        }
    }

    /**
     * Le corps peut-il rejoindre le double là où il est ? Pas si un bloc occupe sa place (posé depuis par quelqu'un
     * d'autre), si le double touche un bloc interdit (lave, feu, portail...), ni au-dessus du vide pour un joueur qui ne
     * peut pas voler.
     */
    boolean standSpotSafe(@NotNull Mannequin m, @NotNull Settings settings) {
        if (!m.isValid() || m.getWorld() != player.getWorld()) {
            return false;
        }
        World world = m.getWorld();
        BoundingBox box = m.getBoundingBox();
        if (world.hasCollisionsIn(box.clone().expand(-0.02))) {
            return false;
        }
        Set<Material> forbidden = settings.body().forbidden();
        if (!forbidden.isEmpty()) {
            int x0 = (int) Math.floor(box.getMinX() - 0.05);
            int x1 = (int) Math.floor(box.getMaxX() + 0.05);
            int y0 = (int) Math.floor(box.getMinY() - 0.3);
            int y1 = (int) Math.floor(box.getMaxY());
            int z0 = (int) Math.floor(box.getMinZ() - 0.05);
            int z1 = (int) Math.floor(box.getMaxZ() + 0.05);
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        if (forbidden.contains(world.getBlockAt(x, y, z).getType())) {
                            return false;
                        }
                    }
                }
            }
        }
        if (flying && player.getAllowFlight()) {
            return true;
        }
        Location at = m.getLocation();
        return m.isOnGround() || supported(world, at.getX(), at.getY(), at.getZ(), settings.stand().maxDrop());
    }

    /** Y a-t-il un sol à moins de maxDrop blocs sous ce point ? */
    private static boolean supported(World world, double x, double y, double z, double maxDrop) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int top = (int) Math.floor(y - 0.01);
        int bottom = (int) Math.floor(y - 0.01 - maxDrop);
        for (int by = top; by >= bottom; by--) {
            Block block = world.getBlockAt(bx, by, bz);
            if (block.isCollidable()) {
                return true;
            }
        }
        return false;
    }

    // ---- caméra

    /**
     * Place de la caméra derrière la tête du double, sur le regard du joueur, avancée devant le premier bloc (elle ne
     * traverse jamais un bloc). Avec un bloc juste derrière le double, elle passe plus haut si de là elle voit encore sa
     * tête, sinon elle se met juste au-dessus de la tête plutôt que dedans.
     */
    private Vector chase(Vector target, Settings.Camera cam) {
        Vector back = player.getLocation().getDirection().multiply(-1);
        World world = player.getWorld();
        double free = freeDistance(world, target, back, cam);
        if (free >= CLOSEST) {
            return target.clone().add(back.multiply(free));
        }
        // Par-dessus l'épaule : à droite, puis à gauche de la tête, si le côté est libre et que de là elle voit le double
        Vector right = new Vector(-back.getZ(), 0, back.getX());
        if (right.lengthSquared() > 1.0e-6) {
            right.normalize();
            for (double side : SIDES) {
                Vector step = right.clone().multiply(side);
                if (blocked(world, target, step.clone().normalize(), Math.abs(side) + cam.wallMargin())) {
                    continue;
                }
                Vector from = target.clone().add(step).add(new Vector(0, SHOULDER_UP, 0));
                double aside = freeDistance(world, from, back, cam);
                Vector at = from.clone().add(back.clone().multiply(aside));
                if (aside >= CLOSEST && sees(world, at, target)) {
                    return at;
                }
            }
        }
        for (double up : RAISES) {
            if (blocked(world, target, new Vector(0, 1, 0), up + cam.wallMargin())) {
                break;
            }
            Vector from = target.clone().add(new Vector(0, up, 0));
            double raised = freeDistance(world, from, back, cam);
            Vector at = from.clone().add(back.clone().multiply(raised));
            if (raised >= CLOSEST && sees(world, at, target)) {
                return at;
            }
        }
        if (free >= NEAR) {
            return target.clone().add(back.multiply(free));
        }
        // Collé à un bloc : juste au-dessus de la tête, un peu en arrière si la place y est
        if (!blocked(world, target, new Vector(0, 1, 0), OVER_HEAD + cam.wallMargin())) {
            Vector over = target.clone().add(new Vector(0, OVER_HEAD, 0));
            double room = Math.min(NEAR, freeDistance(world, over, back, cam));
            return over.add(back.multiply(room));
        }
        return target.clone().add(back.multiply(free));
    }

    private static boolean blocked(World world, Vector from, Vector direction, double distance) {
        return world.rayTraceBlocks(from.toLocation(world), direction, distance, FluidCollisionMode.NEVER, true) != null;
    }

    /** La caméra voit la tête du double : ses yeux, ou au moins le haut de sa tête. */
    private static boolean sees(World world, Vector camera, Vector head) {
        return clear(world, camera, head) || clear(world, camera, head.clone().add(new Vector(0, HEAD_TOP, 0)));
    }

    private static boolean clear(World world, Vector from, Vector to) {
        Vector toward = to.clone().subtract(from);
        double length = toward.length();
        return length < 1.0e-3 || !blocked(world, from, toward.multiply(1 / length), length);
    }

    private static final double HEAD_TOP = 0.4;

    // Distance en dessous de laquelle la caméra cherche plus haut, et en dessous de laquelle elle passe au-dessus de la tête
    private static final double CLOSEST = 1.5;
    private static final double NEAR = 0.5;
    private static final double OVER_HEAD = 0.45;
    // Décalages essayés sur les côtés de la tête (à droite puis à gauche du regard) et leur hauteur
    private static final double[] SIDES = {1.2, -1.2};
    private static final double SHOULDER_UP = 0.2;
    // Hauteurs essayées au-dessus de la tête
    private static final double[] RAISES = {0.7, 1.4};
    // Rayon central et quatre rayons décalés : la caméra a une petite épaisseur, comme celle du jeu
    private static final double[][] RAY_OFFSETS = {{0, 0, 0}, {0.1, 0.1, 0.1}, {-0.1, 0.1, -0.1}, {0.1, -0.1, -0.1}, {-0.1, -0.1, 0.1}};

    /** Distance libre depuis ce point dans cette direction, marge devant le bloc déduite, au plus la distance de la caméra. */
    private static double freeDistance(World world, Vector from, Vector direction, Settings.Camera cam) {
        double reach = cam.distance() + cam.wallMargin();
        double free = reach;
        Location start = from.toLocation(world);
        for (double[] o : RAY_OFFSETS) {
            Location ray = start.clone().add(o[0], o[1], o[2]);
            RayTraceResult hit = world.rayTraceBlocks(ray, direction, reach, FluidCollisionMode.NEVER, true);
            if (hit != null) {
                free = Math.min(free, hit.getHitPosition().distance(ray.toVector()));
            }
        }
        return free < reach ? Math.max(0.2, free - cam.wallMargin()) : cam.distance();
    }

    // ---- outils

    static double scale(Player player) {
        AttributeInstance scale = player.getAttribute(Attribute.SCALE);
        return scale == null ? 1.0 : scale.getValue();
    }

    private static Vector lerp(Vector a, Vector b, double t) {
        double k = Math.max(0, Math.min(1, t));
        return new Vector(a.getX() + (b.getX() - a.getX()) * k, a.getY() + (b.getY() - a.getY()) * k,
            a.getZ() + (b.getZ() - a.getZ()) * k);
    }

    /**
     * Sortie : départ vif (la caméra quitte la tête du double, qui est à la place du corps, dès le premier tick) et
     * arrivée en douceur. Retour : l'inverse, elle ne rentre dans la tête qu'au tout dernier tick.
     */
    private static double easeOut(double t) {
        double k = 1 - Math.max(0, Math.min(1, t));
        return 1 - k * k * k;
    }

    private static double easeIn(double t) {
        double k = Math.max(0, Math.min(1, t));
        return k * k * k;
    }

    private static float approach(float from, float to, float step) {
        float delta = ((to - from) % 360 + 540) % 360 - 180;
        if (Math.abs(delta) <= step) {
            return to;
        }
        return from + Math.signum(delta) * step;
    }
}
