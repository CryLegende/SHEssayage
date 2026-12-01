package org.Cry_Legende.sHEssayage;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** /shessayage start|stop|list|reload, utilisable depuis la console (c'est elle qui lance les essais des menus). */
final class EssayageCommand implements TabExecutor {

    private static final List<String> SUBCOMMANDS = List.of("start", "stop", "list", "reload");

    private final SHEssayage plugin;

    EssayageCommand(@NotNull SHEssayage plugin) {
        this.plugin = plugin;
    }

    private List<String> usable(CommandSender sender) {
        return SUBCOMMANDS.stream().filter(s -> sender.hasPermission("shessayage.admin." + s)).toList();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        Texts texts = plugin.texts();
        List<String> usable = usable(sender);
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (!usable.contains(sub)) {
            if (usable.isEmpty()) {
                texts.send(sender, "pas-la-permission");
            } else {
                texts.send(sender, "usage", Map.of("{commandes}", String.join("|", usable)));
            }
            return true;
        }
        switch (sub) {
            case "start" -> start(sender, args);
            case "stop" -> stop(sender, args);
            case "list" -> list(sender);
            default -> reload(sender);
        }
        return true;
    }

    private void start(CommandSender sender, String[] args) {
        Texts texts = plugin.texts();
        if (args.length < 4) {
            texts.send(sender, "usage-start");
            return;
        }
        Player player = Bukkit.getPlayerExact(args[1]);
        if (player == null) {
            texts.send(sender, "joueur-absent", Map.of("{joueur}", args[1]));
            return;
        }
        String kind = args[2];
        String cosmetic = args[3];
        String name = args.length > 4 ? String.join(" ", Arrays.copyOfRange(args, 4, args.length)) : cosmetic;
        String refusal = plugin.sessions().start(player, kind, cosmetic, name);
        if ("type-inconnu".equals(refusal)) {
            texts.send(sender, "type-inconnu", Map.of("{type}", kind,
                "{types}", String.join(", ", plugin.settings().kinds().keySet())));
        } else if (refusal != null) {
            texts.send(player, refusal);
        } else if (!(sender instanceof org.bukkit.command.ConsoleCommandSender)) {
            texts.send(sender, "lance", Map.of("{id}", cosmetic, "{joueur}", player.getName()));
        }
    }

    private void stop(CommandSender sender, String[] args) {
        Texts texts = plugin.texts();
        if (args.length < 2) {
            texts.send(sender, "usage-stop");
            return;
        }
        Player player = Bukkit.getPlayerExact(args[1]);
        Session session = player == null ? null : plugin.sessions().get(player.getUniqueId());
        if (session == null) {
            texts.send(sender, "pas-d-essai", Map.of("{joueur}", args[1]));
            return;
        }
        if (session.onSelf) {
            plugin.sessions().finish(session, Sessions.End.INTERRUPTED);
        } else {
            session.interruptAsked = true;
        }
        texts.send(sender, "arrete", Map.of("{joueur}", player.getName()));
    }

    private void list(CommandSender sender) {
        Texts texts = plugin.texts();
        List<Session> all = new ArrayList<>(plugin.sessions().all());
        if (all.isEmpty()) {
            texts.send(sender, "liste-vide");
            return;
        }
        int now = plugin.sessions().now();
        String onSelf = texts.get("liste-sur-soi", Map.of());
        String text = all.stream()
            .map(s -> texts.get("liste-essai", Map.of("{joueur}", s.player.getName(), "{type}", s.kindName,
                "{id}", s.cosmetic, "{secondes}", String.valueOf(Math.max(0, (s.endTick - now) / 20)),
                "{sur-soi}", s.onSelf ? onSelf : "")))
            .collect(Collectors.joining(texts.get("liste-separateur", Map.of())));
        texts.send(sender, "liste", Map.of("{nombre}", String.valueOf(all.size()), "{essais}", text));
    }

    private void reload(CommandSender sender) {
        String broken = plugin.reload();
        if (broken != null) {
            plugin.texts().send(sender, "reload-erreur", Map.of("{fichier}", broken));
        } else {
            plugin.texts().send(sender, "reload-ok", Map.of("{types}", String.valueOf(plugin.settings().kinds().size())));
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, String @NotNull [] args) {
        if (args.length == 1) {
            return filter(usable(sender), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (!usable(sender).contains(sub)) {
            return List.of();
        }
        if (args.length == 2 && (sub.equals("start") || sub.equals("stop"))) {
            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        }
        if (args.length == 3 && sub.equals("start")) {
            return filter(new ArrayList<>(plugin.settings().kinds().keySet()), args[2]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String start) {
        String low = start.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(low)).toList();
    }
}
