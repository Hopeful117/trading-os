# Parcours de clôture de la V1

Ce document dit quoi vérifier, dans quel ordre, pour cocher les dernières cases de la
[liste de clôture](../TRADING_OS_V1_TRADER_DEFINITION_OF_DONE.md). Il est fait avec le trader, sur le site installé.
Les résultats vont dans le [rapport des essais](v1-closing-run.md), sans numéro de compte ni identifiant d'ordre, car le dépôt est public.

## Avant de commencer

- [ ] La version installée contient la PR 360 et les outils ajoutés ensuite à la V1. Son commit est noté.
      Un outil fusionné plus tard est installé et essayé à son tour, sans refaire les autres parties.
- [ ] `mcp-adapter` est à jour, Claude a été redémarré et il voit les outils de la partie E.
- [ ] Le compte simulé est synchronisé et n'a aucune position ouverte.
- [ ] L'état de l'exécution des ordres est connu. Le trader l'a activée en continu le 29 décembre 2026, dans son réglage
      local. Elle vaut pour tous les comptes cTrader connectés : bien choisir le compte de chaque plan.

| Partie | Marché ouvert | Ordre envoyé | Accord du trader |
|---|---|---|---|
| A. Lire et comprendre | Oui | Non | Non |
| B. De l'opportunité au plan | Oui, et favorable | Non | Non |
| C. Un ordre, puis les trois essais | Oui | Oui | À chaque ordre |
| D. Pannes et redémarrage | Non | Non | Oui, pour arrêter un service |
| E. Outils d'analyse dans Claude | Oui | Non | Oui, pour les réglages des marchés et de la veille |

La partie E peut être faite avant les autres. `check_idea_overlap` et `follow_positions` s'essaient pendant la
partie C, car il faut une position ouverte.

## A. Lire et comprendre

1. Ouvrir **Opportunities**, choisir le compte et EUR/USD, puis cliquer sur « Run market scan ».
   - [ ] Le résultat du scan est clair, même sans opportunité.
2. Dans la liste, regarder l'opportunité obtenue.
   - [ ] « Stratégie non validée » est visible.
3. Ouvrir l'opportunité.
   - [ ] On comprend pourquoi elle existe : la direction, les preuves pour, contre et manquantes.
   - [ ] La page dit si un plan est possible. Sinon, elle sépare « Information manquante » et « Le marché ne confirme
         pas ».
   - [ ] Elle rappelle que le calendrier ne couvre que les annonces américaines.
   - [ ] Ni la tradeability ni le calendrier ne sont indiqués comme manquants alors que le calendrier est à jour.

Si aucune opportunité n'est trouvée, refaire le scan plus tard. Ce n'est pas une panne.

## B. De l'opportunité au plan

1. Quand la page dit « Un plan peut être préparé », cliquer sur « Prepare trade ».
   - [ ] Le plan s'ouvre, avec « Stratégie non validée ».
2. Accepter le plan et évaluer son risque. S'arrêter là.
   - [ ] La décision du risque et sa raison sont affichées.

Le marché peut refuser pendant plusieurs jours. Aucun seuil n'est modifié pour obtenir un plan.

## C. Un ordre, puis les trois essais

Un plan manuel suffit : EUR/USD, 1 000 unités, avec un stop loss et un objectif. Suivre le
[mode d'emploi du relais](../../scripts/ctrader-drill-relay/README.md) pour les essais 1 et 2.

1. **Refus par cTrader.** Relais en mode `refus`.
   - [ ] Trading OS affiche un ordre refusé, avec la raison de cTrader.
   - [ ] Aucune position dans cTrader.
2. **Réponse perdue.** Relais en mode `reponse-perdue`, avec un nouveau plan.
   - [ ] Trading OS affiche un résultat inconnu, jamais un refus.
   - [ ] Après un rechargement de la page du plan, l'ordre est toujours affiché.
   - [ ] « Vérifier auprès du broker » retrouve l'ordre.
   - [ ] Une seule position dans cTrader.
   - [ ] Avant de la fermer, demander à Claude si une idée répète cette position (`check_idea_overlap`), à l'achat puis
         à la vente, sur EUR/USD et sur GBP/USD. Les réponses sont cohérentes avec la position et les graphiques.
   - [ ] Avant de la fermer, demander à Claude de suivre les positions ouvertes (`follow_positions`, Story 0283, une
         fois installée). La position doit avoir un stop et un objectif. Le stop, l'objectif et les niveaux sont ceux du
         graphique cTrader, les distances sont justes, et les annonces des prochaines 24 heures sont celles du calendrier.
   - [ ] Sur le site, « Suivi de la position » (Story 0284, une fois installée) donne les mêmes distances en ATR, le même
         rapport et les mêmes obstacles que Claude.
   - [ ] En dernier, si les règles du compte le permettent, retirer le stop dans cTrader, puis relire la position. Claude
         et le site disent qu'il n'y a pas de stop. Fermer la position juste après.
   - [ ] La position est fermée à la fin, dans cTrader. La fermeture depuis Trading OS a échoué le 29 décembre 2026 et
         attend une correction.
3. **Retour à la normale.** Le relais est retiré et les réglages habituels sont de retour.
4. **Demande répétée.** À faire peu après un ordre exécuté. L'exécution peut être active ou non.
   Sur une page de Trading OS où le trader est connecté, lancer
   [`repeat-last-order-request.js`](../../scripts/repeat-last-order-request.js) dans le navigateur.
   - [ ] Le résultat contient `reussi: true` : trois refus et aucune nouvelle exécution.
   - [ ] Aucun nouvel ordre dans cTrader.

5. **Fermeture depuis Trading OS.** Seulement après la correction du numéro de message, avec une petite position.
   - [ ] Trading OS confirme la fermeture.
   - [ ] La position n'existe plus dans cTrader.

Pour la demande répétée, un refus avec un autre code ne prouve rien. L'essai est alors à refaire après un autre ordre.

## D. Pannes et redémarrage

1. Arrêter News Service, lancer un scan, puis redémarrer le service.
   - [ ] La page dit que le calendrier manque, et aucun plan n'est possible.
2. Arrêter Market Intelligence, ouvrir **Opportunities**, puis redémarrer le service.
   - [ ] La page dit que l'analyse est indisponible. Elle ne dit pas qu'il n'y a pas d'opportunité.
3. Redémarrer tous les services.
   - [ ] Les opportunités encore valables, les plans, les ordres et les trades sont toujours là.
   - [ ] Le compte est de nouveau synchronisé.

## E. Outils d'analyse dans Claude

Le trader pose la question à Claude, puis compare la réponse avec cTrader. Pour chaque outil, noter l'heure, le marché,
le résultat et la durée. Une différence qui reste inexpliquée bloque la clôture.

1. **Les dix marchés.** Comparer les noms et les types avec la liste du compte, puis allumer les marchés confirmés.
   - [ ] Chaque marché est lisible, ou laissé éteint par un choix noté.
   - [ ] Un plan sur un marché sans contrat accepté est refusé, avec une raison claire.
2. **Lire un marché** (`read_market`). « Lis EUR/USD. »
   - [ ] La tendance, trois niveaux et l'ATR de chaque unité de temps correspondent au graphique.
   - [ ] Le jour et la semaine précédents ont le même plus haut et le même plus bas que le graphique journalier.
3. **Comparer les marchés** (`compare_markets`). « Quels marchés méritent un regard ? »
   - [ ] Deux situations annoncées se voient sur les graphiques.
   - [ ] La réponse ne présente aucune situation comme un signal. Un marché non lu est nommé.
   - [ ] La durée pour tous les marchés allumés est notée.
4. **Vérifier une idée** (`check_trade_idea`), avec une entrée, un stop et deux objectifs.
   - [ ] Les distances et les niveaux sur le chemin correspondent au graphique.
   - [ ] Pour le même prix d'entrée, le rapport gain/risque du premier objectif est celui du plan sur le site.
   - [ ] Un stop du mauvais côté est refusé avec une phrase claire.
5. **Comparer des stops** (`compare_plan_sizes`, Story 0287, une fois installée). Donner un montant à risquer et deux
   stops, puis préparer le plan avec l'un des deux.
   - [x] La quantité du plan est celle de la comparaison, sauf si le prix a bougé entre les deux.
   - [ ] La comparaison seule n'a créé aucun plan.
6. **Calendrier** (`read_economic_calendar`), pour EUR/USD sur sept jours.
   - [ ] Les annonces américaines ont la même heure et les mêmes valeurs que la page du site.
   - [ ] La prochaine décision de la BCE a la date du calendrier officiel. Si elle est à plus de sept jours, une
         publication d'Eurostat suffit.
   - [ ] Une valeur avec un multiplicateur, par exemple en milliers, est juste.
   - [ ] Pour USD/JPY, le yen est indiqué comme non couvert.
7. **Devises et marchés liés** (`read_market_links`).
   - [ ] L'ordre des devises et trois liens correspondent aux graphiques.
8. **Veille** (`read_market_watch`). Remplir `MARKET_WATCH_MARKETS`, puis laisser l'ordinateur allumé une journée.
   Quand un nom est présent en CFD et en Spot chez cTrader, comme EUR/USD, la veille suit le CFD.
   - [ ] Le soir, Claude donne les nouvelles situations, et elles se voient sur les graphiques.
   - [ ] Les périodes sans lecture sont nommées.
9. **Sur le site** (Stories 0284 et 0285, une fois installées). Ouvrir la page d'EUR/USD, partie « Lecture du marché ».
   - [ ] La tendance, les niveaux, le jour et la semaine précédents et les annonces sont ceux de Claude et du graphique.
   - [ ] « Comparer les marchés » (Story 0285, une fois installée) donne les mêmes situations, devises et liens que Claude.
         La durée pour les dix marchés est notée, et un marché s'ouvre depuis cette page.
10. **Données anciennes.** Refaire la question 2 quand le marché est fermé.
   - [ ] La réponse dit que les prix sont anciens.
11. **Rien n'est créé.**
   - [ ] Après les essais, aucun plan ni aucun ordre n'existe, sauf ceux que le trader a préparés.

## Pour clore

- [x] La vérification manuelle d'un ordre au résultat inconnu est acceptée par le trader (29 décembre 2026).
- [x] Les limites après un redémarrage sont acceptées par le trader (29 décembre 2026).
- [ ] Le rapport est écrit et les cases de la liste de clôture sont à jour.
