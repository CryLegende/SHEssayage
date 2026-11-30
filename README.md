<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHEssayage

*Essayer un cosmétique en sortant de son corps, le joueur dirige son double et le regarde de l'extérieur.*

<img src="https://img.shields.io/badge/Paper-26.3-f2a900?style=for-the-badge" alt="Paper 26.3"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale%20%C2%B7%20Lobby-3aa655?style=for-the-badge" alt="SkyHand Opale · Lobby">

</div>

---

## Présentation

Essayer un cosmétique en sortant de son corps, le joueur dirige son double et le regarde de l'extérieur.

Le joueur laisse son corps sur place et dirige un double de lui-même
(son skin, son équipement, sa taille et son nom), qu'il regarde de l'extérieur comme en vue F5. Le double marche, court
et saute avec les touches habituelles (il vole si le joueur volait), et la souris fait tourner la vue autour de lui. Le
cosmétique essayé est porté par le double, et le joueur est seul à le voir. S'accroupir, ou la fin du temps, le fait
rentrer dans son double : la caméra entre dans sa tête et le corps le rejoint là, le joueur reprend la partie où il l'a
laissé.

Les autres joueurs ne voient rien de tout cela : pour eux, le joueur reste immobile là où il était, avec ses vrais
cosmétiques.

Utilisé sur : **Opale · Lobby**.

## Fonctionnement

- **Le corps** ne bouge pas, ni pour le serveur ni pour les autres. Pendant l'essai, il n'a ni gravité ni portée (il ne
  casse, ne pose et ne vise rien) : modificateurs d'attributs temporaires, jamais enregistrés. Aucun clic n'est pris
  dans son inventaire, et un menu qui s'ouvre (commande tapée pendant l'essai) le fait rentrer dans son corps.
- **Le joueur ne se voit pas** (`corps.invisible-pour-soi`) : ni son corps assis à la caméra en vue F5, ni son bras, ni
  ce qu'il tient ou porte. Seuls les paquets qui lui sont envoyés changent : son entité lui est dite invisible, son
  armure, sa seconde main et la case tenue lui arrivent vides (un trou dans sa barre d'objets). Le serveur garde ses
  vrais objets, les autres le voient comme d'habitude, et tout lui revient à la fin de l'essai. Un joueur en créatif ne
  peut pas réécrire son inventaire pendant ce temps.
- **La monture** : le client du joueur est assis sur une entité d'affichage invisible qui n'existe que chez lui (des
  paquets, aucune entité serveur). Assis, son client ne bouge plus le joueur, mais envoie encore à chaque tick ses touches
  et son regard. La monture porte la caméra : le serveur la place derrière la tête du double, sur le regard du joueur, et
  le client lisse chaque déplacement.
- **Le double** est un mannequin (entité du jeu au modèle de joueur), visible du joueur seul. Les touches lui donnent sa
  vitesse, la physique du jeu fait le reste (marches, dalles, murs, gravité). Il s'arrête au bord d'un vide plus haut que
  `chute-max` et reste dans le rayon autour du corps.
- **La caméra** ne traverse jamais un bloc. Contre un mur, elle s'avance devant ; collée à un bloc, elle passe au-dessus
  de la tête du double plutôt que dedans.
- **Les cosmétiques** sont confiés aux plugins qui les gèrent, par les commandes de config.yml (types d'essai) :
  `{double}` y donne l'UUID du mannequin. Ajouter un type d'essai ne demande aucun code.

Sortie et retour sont des glissements de la caméra depuis et vers les yeux du joueur : rien ne saute à l'écran.

## Essai sur soi

Pour un joueur Bedrock, un client plus ancien que `version-minimale` (le mannequin n'existe pas pour lui) ou au-delà de
`essais-max` essais en même temps, l'essai se fait sur le joueur lui-même : `{double}` vaut son propre UUID et la barre
d'action lui dit d'appuyer sur F5.

## Refus

Pas d'essai mort, en spectateur, sur une monture, en vol plané, en nageant, en dormant, en tombant, quelques secondes
après des dégâts (`apres-degats-secondes`), ni quand un placeholder de `bloque-si` a une valeur (une pose de /sit).

## Fin de l'essai

- à son terme, ou le joueur s'accroupit : la caméra entre dans la tête du double et le corps y est téléporté
  (`corps.rejoint-le-double`), puis les commandes `arret` et `fin` du type. Le corps ne rejoint pas un double qui touche
  un bloc de `corps.blocs-interdits` (lave, feu, magma, portail...), qui est au-dessus du vide pour un joueur qui ne
  peut pas voler, ou dont la place est prise par un bloc : la caméra rentre alors dans les yeux du corps, resté sur
  place. Si un autre plugin refuse la téléportation (zone interdite, parcours...), le joueur reste aussi à sa place ;
- dégâts, changement de mode de jeu, `/shessayage stop` : retour immédiat dans le corps, commandes `arret` ;
- téléportation, mort, changement de monde : le joueur descend de la monture et part là où on l'envoie ;
- déconnexion, arrêt du serveur : le corps n'a jamais bougé, rien n'est perdu.

## Exemple de menu (DeluxeMenus)

```yaml
left_click_commands:
  - '[close]'
  - '[console] shessayage start %player_name% compagnon capybara &6Capybara'
left_click_requirement:
  requirements:
    essai:
      type: has permission
      permission: shessayage.essai
  deny_commands:
    - '[player] shdialogs open boutique'
```

## Couleurs

Le nom affiché (`{nom}`) et les messages acceptent les codes `&a`, `&l`... et les couleurs RGB `&#RRGGBB`, `{#RRGGBB}`
ou `<#RRGGBB>`.

## Coût

Par essai, pour le seul joueur qui essaie : un mannequin (une entité suivie par lui seul), au plus un déplacement de
monture par tick, rien quand rien ne bouge. Aucun paquet pour les autres joueurs. Le client envoie son regard à chaque
tick tant qu'il est assis, comme sur n'importe quelle monture.

## Dépendances

- Obligatoires : `packetevents`
- Optionnelles : `PlaceholderAPI` (nom du double, `bloque-si`)

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/shessayage start <joueur> <type> <cosmétique> [nom affiché]` | — | Lance un essai ; le nom peut avoir des espaces et des couleurs. | `shessayage.admin.start` |
| `/shessayage stop <joueur>` | — | Fait rentrer le joueur dans son corps. | `shessayage.admin.stop` |
| `/shessayage list` | — | Liste les essais en cours. | `shessayage.admin.list` |
| `/shessayage reload` | — | Relit `config.yml` et `messages.yml`. | `shessayage.admin.reload` |

La console lance les essais depuis les menus.

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shessayage.essai` | Permission que les menus peuvent demander pour ne proposer l'essai que si le plugin est chargé. Aucune commande ne la vérifie. | `true` |
| `shessayage.admin` | Toutes les commandes d'administration (parent des quatre permissions suivantes). | `op` |
| `shessayage.admin.start` | Lancer l'essai d'un cosmétique pour un joueur. | `op` |
| `shessayage.admin.stop` | Arrêter l'essai d'un joueur. | `op` |
| `shessayage.admin.list` | Voir les essais en cours. | `op` |
| `shessayage.admin.reload` | Relire `config.yml` et `messages.yml`. | `op` |

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHEssayage/
├── <a href="src/main/resources/config.yml">config.yml</a>     durée de l'essai, types d'essai et leurs commandes, réglages du double et de la caméra
└── <a href="src/main/resources/messages.yml">messages.yml</a>   textes du plugin
</pre>

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le jar est généré dans `target/`.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
