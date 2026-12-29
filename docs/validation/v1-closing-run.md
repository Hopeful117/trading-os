# Rapport des essais de clôture de la V1

Ce rapport garde les résultats du [parcours de clôture](v1-closing-walkthrough.md), avec de vrais prix cTrader sur un
compte de démonstration. Il ne contient ni numéro de compte, ni identifiant d'ordre, ni limite du compte, car le dépôt est
public.

| Essai | Date | Résultat |
|---|---|---|
| Comparer des stops (Story 0287) | 29 décembre 2026 | Quantités justes. Reste à vérifier sur le site |
| Comparer les marchés sur le site (Story 0285) | 29 décembre 2026 | Deux défauts trouvés, puis corrigés par la PR 367. Le reste est à comparer avec les graphiques |
| Exercice « Refus » | 29 décembre 2026 | Réussi |
| Exercice « Réponse perdue » | 29 décembre 2026 | Réussi. Un défaut trouvé ensuite sur la page Positions |
| Fermer une position cTrader depuis Trading OS | 29 décembre 2026 | Échec au premier essai, puis réussi avec la PR 371 |
| Demande répétée | 29 décembre 2026 | Réussi |
| Messages cTrader comparés à la source officielle | 29 décembre 2026 | Un seul numéro faux : celui de la fermeture, corrigé par la PR 371 |
| Préparer un ordre pour les exercices cTrader | 29 décembre 2026 | Deux défauts trouvés avant l'envoi. Aucun ordre envoyé. Corrections à installer |

## Comparer des stops (`compare_plan_sizes`)

Essai fait par le trader dans Claude, le 29 décembre 2026 à 20 h 35, heure de Paris. Vente d'EUR/USD au marché, entrée
estimée à 1.06263, objectif à 1.0600, 250 USD à risquer. Version installée : `main` au commit `475b5836`, avec la PR 365 et
l'exécution des ordres désactivée.

| | Stop 1.0641 | Stop 1.0669 |
|---|---|---|
| Distance du stop | 0.00147 | 0.00427 |
| Quantité | 170 000 EUR | 58 000 EUR |
| Perte prévue au stop | 249,90 USD | 247,66 USD |
| Gain à l'objectif | 447,10 USD | 152,54 USD |
| Ratio gain/risque | 1,79 | 0,62 |
| Quantité maximale autorisée | 188 000 EUR | 188 000 EUR |

**Vérifié :** les distances, les pertes, les gains, les ratios et la quantité maximale ont été recalculés à partir des prix
de la réponse. Ils sont justes. La quantité est arrondie vers le bas, donc la perte prévue ne dépasse pas 250 USD.

**Dit par la réponse :** aucun plan n'a été créé. Les commissions, les frais de nuit, le glissement, les positions déjà
ouvertes et la marge restante avant les limites de perte ne sont pas comptés.

### Le plan préparé ensuite

Le trader a préparé le plan avec le stop à 1.0641, environ deux minutes plus tard. Le plan est resté à l'état de
proposition. Ni approbation ni exécution n'a été demandée, et aucun ordre n'a été passé. Le trader a
ensuite rejeté ce plan.

| | Comparaison | Plan |
|---|---|---|
| Prix de référence | 1.06263 | 1.06267 |
| Distance du stop | 0.00147 | 0.00143 |
| Quantité | 170 000 EUR | 174 000 EUR |
| Perte prévue au stop | 249,90 USD | 248,82 USD |
| Ratio gain/risque | 1,79 | 1,87 |

**Vérifié :** le prix a bougé de 0,4 pip entre les deux demandes, et cela explique tout l'écart. Le stop est plus proche, donc
250 USD permettent une quantité plus grande : 250 ÷ 0.00143 = 174 825, arrondi à 174 000. Les deux résultats suivent le même
calcul.

**Reste à faire :**

- [x] Préparer le plan avec l'un des deux stops, puis comparer les quantités.
- [ ] Vérifier sur le site que ce plan est le seul créé pendant l'essai.
- [x] Noter le commit installé.

## Comparer les marchés sur le site

Premier essai avec de vrais marchés, le 29 décembre 2026. Il a montré deux défauts :

| Défaut | Correction (PR 367) | Vu après l'installation |
|---|---|---|
| Une cassure de l'or à 3613.28 restait affichée alors que le prix était revenu sous ce niveau | Une bougie terminée de l'autre côté du niveau met fin à la cassure | La cassure n'apparaît plus |
| EUR/USD apparaissait deux fois sous le même nom | Le type de produit suit le nom du marché | Les deux lignes affichent CFD et Spot |

Version installée après la correction : `main` au commit `82a4e63f`, avec l'exécution des ordres désactivée. Market Data n'a
pas été redémarré.

**Reste à faire :**

- [ ] Comparer deux situations, l'ordre des devises et trois liens avec les graphiques cTrader.
- [ ] Vérifier que le site et Claude donnent les mêmes situations.
- [ ] Noter la durée pour les dix marchés.

## Préparer un ordre pour les exercices cTrader

Première séance réelle, le 29 décembre 2026, avec l'exécution des ordres activée. L'ordre de l'exercice « Refus » n'est pas
parti : deux défauts ont empêché de le créer. L'exercice recommence avec un nouveau plan.

| Défaut | Cause | Correction |
|---|---|---|
| Un plan dont le risque a été approuvé deux fois ne pouvait plus être exécuté. La page affichait à tort « Les services de trading sont temporairement indisponibles » | Un plan accepté n'est lié qu'à une seule approbation, la première. Après un rechargement, la page en demandait une seconde, qui ne pouvait pas servir | La page reprend l'approbation existante, et une nouvelle demande la renvoie. Un refus de ce type a maintenant sa propre explication |
| La session du site s'est terminée entre le contrôle du risque et l'ordre. Il a fallu retrouver le plan après la reconnexion | La session a une durée fixe, et la page de connexion renvoyait toujours à l'accueil | Un message avertit 30 minutes avant la fin, et la reconnexion ramène à la page ouverte. La durée de la session n'a pas changé |

Le contrôle du risque n'est pas affaibli : Trading OS le refait avec les données du moment juste avant d'envoyer un ordre
d'entrée, et bloque l'ordre s'il n'est plus approuvé.

**Reste à faire, après l'installation :**

- [ ] Recharger la page d'un plan approuvé : le bouton « Execute Trade » est toujours là, sans nouvelle évaluation.
- [ ] Se reconnecter après la fin d'une session : la page du plan s'ouvre de nouveau.

## Exercices cTrader

Faits par le trader sur le compte de démonstration le 29 décembre 2026, avec le relais d'essai devant cTrader. À chaque
étape, le trader a regardé l'état du compte dans cTrader.

| Exercice | Vu dans Trading OS | Vu dans cTrader | Résultat |
|---|---|---|---|
| Refus | Ordre refusé avec le code `CTRADER_REFUSED_TRADING_BAD_VOLUME` et la phrase « La quantité ne respecte pas les règles du broker pour ce marché. » | Aucune position | Réussi |
| Réponse perdue | Résultat inconnu, encore affiché après un rechargement. « Vérifier auprès du broker », environ une minute plus tard, retrouve l'ordre exécuté. Un seul ordre est enregistré | Une seule position | Réussi |
| Demande répétée | La demande du dernier ordre, refaite trois fois par le script, est refusée trois fois. Le nombre d'exécutions n'a pas changé | Non précisé | Réussi |

Le relais a été retiré après les exercices.

### Défauts trouvés après l'ordre retrouvé

| Défaut | Cause | Correction |
|---|---|---|
| Le compte n'était pas relu après l'ordre retrouvé : la position manquait sur la page Positions | Le compte est relu après un ordre accepté par le broker. Un ordre retrouvé est déjà exécuté, et la recherche l'oubliait | Un ordre exécuté dont le prix n'est pas encore connu déclenche aussi une lecture |
| Le prix et les frais d'un ordre retrouvé n'auraient jamais été enregistrés, et l'ordre manquait dans l'historique des décisions. Vu en lisant le code | Seul un ordre accepté tout de suite recevait ces informations | L'ordre retrouvé les reçoit aussi |
| « Aucune position ouverte. » sans heure ni avertissement | L'heure n'était donnée qu'après cinq minutes | L'heure de lecture est toujours affichée pour cTrader, avec ou sans position, et l'avertissement accompagne chaque liste vide |
| La page du plan affichait « Accepted by broker » pour un ordre exécuté | Le titre ne tenait pas compte de l'état de l'ordre | Elle affiche « Filled by broker » |

La lecture se fait au plus tôt deux minutes et dix secondes après la précédente, à cause de la limite entre deux lectures du
compte. Pendant ce temps, l'avertissement de la page Positions reste utile.

Le même jour, après un ordre exécuté normalement, la position a manqué sur la page Positions pendant environ deux minutes.
La lecture automatique a bien eu lieu ensuite. Ce délai est normal : seule l'absence d'avertissement était un défaut.

**Reste à faire :**

- [x] Avec la correction de la PR 371, fermer une position depuis Trading OS, puis vérifier dans cTrader.
- [x] Répéter la demande d'un ordre déjà exécuté.
- [ ] Après l'installation, juste après un ordre, la page Positions donne l'heure de lecture et demande de vérifier dans cTrader.
- [ ] Après l'installation, vérifier que l'ordre retrouvé affiche son prix et ses frais après une lecture du compte.

### Fermeture depuis Trading OS : échec, puis réussite

La fermeture demandée depuis la page Positions (Story 0269) n'a pas fermé la position. Trading OS a répondu
`CTRADER_CLOSE_OUTCOME_UNKNOWN`. Le trader a ensuite fermé la position dans cTrader.

**Cause :** Trading OS envoyait le message numéro 2110. Dans la liste officielle de Spotware, ce numéro modifie le stop loss
et l'objectif d'une position. La fermeture porte le numéro 2111. La demande ne contenait ni stop loss ni objectif, donc elle
a peut-être retiré ceux de la position. Cela n'a pas été vérifié.

**Pourquoi les tests ne l'ont pas vu :** le faux serveur cTrader des tests attendait lui aussi le numéro 2110.

**Second essai, le même soir :** avec la PR 371 installée (`main` au commit `8c69fd9f`), le trader a ouvert une position de
1 000 unités avec un stop et un objectif, puis l'a fermée depuis Trading OS. cTrader a accepté la fermeture en une seconde
environ. Le trader avait cTrader ouvert et a validé l'essai. À la lecture suivante du compte, moins de deux minutes plus
tard, la position n'existait plus. Seule la fermeture complète a été essayée.

### Attente après un ordre ou une fermeture

| Défaut | Correction |
|---|---|
| Après un ordre, la page Positions ne disait pas qu'une lecture du compte était attendue. Le trader a cru à une erreur | La page dit qu'un ordre a été accepté, que sa position n'apparaît pas encore et vers quelle heure le compte sera relu |
| Après une fermeture acceptée, la position et le bouton de fermeture restaient affichés jusqu'à la lecture suivante | La page dit que la fermeture est acceptée, et ce message remplace le bouton |
| La demande de fermeture restait « Reconnue » (nommée maintenant « Acceptée ») après la disparition de la position, sauf en cliquant sur « Réconcilier » | La lecture du compte termine la demande quand la position a disparu et que ses transactions prouvent la fermeture |

La limite de deux minutes entre deux lectures ne change pas. L'évaluation du risque peut lire le compte juste avant l'ordre,
ce qui repousse d'autant la lecture suivante.

**Reste à faire, après l'installation :**

- [ ] Après un ordre, la page Positions annonce la prochaine lecture, puis affiche la position.
- [ ] Après une fermeture, la demande se termine sans cliquer sur « Réconcilier ».

## Messages cTrader comparés à la source officielle

Les numéros des messages cTrader étaient recopiés dans le code et dans les tests, sans lien avec une source officielle. Ils
ont été comparés le 29 décembre 2026 aux définitions publiées par Spotware dans son paquet Python `ctrader_open_api` 0.9.2.
C'est une lecture du code, pas un essai avec cTrader.

| Élément | Résultat |
|---|---|
| Numéros des messages, dans Broker Service, Market Data et le relais d'essai | Tous justes, sauf la fermeture |
| Champs de la demande d'ordre et de la demande de fermeture | Justes |
| Types d'ordre, sens, états d'exécution, états des ordres et des transactions | Justes pour les valeurs utilisées |
| Périodes des bougies et volumes en centièmes | Justes |

Depuis la PR 371, un test compare les numéros communs aux deux services à la liste officielle. Les numéros écrits
directement dans Broker Service (2139, 2140) et dans Market Data (51, 2147, 2148) n'y sont pas. Ils ont été vérifiés à la main.
