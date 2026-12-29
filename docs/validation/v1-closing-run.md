# Rapport des essais de clôture de la V1

Ce rapport garde les résultats du [parcours de clôture](v1-closing-walkthrough.md), avec de vrais prix cTrader sur un
compte de démonstration. Il ne contient ni numéro de compte, ni identifiant d'ordre, ni limite du compte, car le dépôt est
public.

| Essai | Date | Résultat |
|---|---|---|
| Comparer des stops (Story 0287) | 29 décembre 2026 | Quantités justes. Reste à vérifier sur le site |
| Comparer les marchés sur le site (Story 0285) | 29 décembre 2026 | Deux défauts trouvés, puis corrigés par la PR 367. Le reste est à comparer avec les graphiques |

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
