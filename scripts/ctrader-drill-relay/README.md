# Relais pour les deux essais cTrader

Ce relais se place entre Broker Service et cTrader. Il laisse passer tous les messages sans changement, sauf pour
**un seul ordre** : le premier après son démarrage. Il ne peut pas créer d'ordre.

| Essai | Ce que fait le relais | Résultat attendu dans Trading OS |
|---|---|---|
| `refus` | Il abaisse le volume de l'ordre sous le minimum du marché, puis transmet la réponse de cTrader | Ordre refusé, avec la raison donnée par cTrader. Aucune position |
| `reponse-perdue` | Il transmet l'ordre sans changement, retient la réponse de cTrader et coupe la connexion | « Résultat de l'ordre inconnu ». Puis la vérification retrouve l'ordre |

L'essai `reponse-perdue` ouvre **une vraie position** sur le compte connecté, avec son stop loss.

## Avant de commencer

- Le trader est présent et donne son accord pour cet essai.
- Le marché est ouvert, et aucune annonce importante n'est proche.
- cTrader est ouvert à côté, sur le même compte, qui est un compte simulé. Aucune position n'est ouverte.
- Le plan utilise EUR/USD, avec 1 000 unités et un stop loss.
- `CTRADER_MARKET_DATA_WEBSOCKET_ENDPOINT` a sa propre valeur dans `.env`. Sinon, les prix peuvent aussi passer par
  le relais.

Toutes les commandes se lancent dans le dossier principal de Trading OS.

## 1. Démarrer un essai

Choisir `refus` ou `reponse-perdue` :

```bash
export CTRADER_DRILL_MODE=refus
export CTRADER_DRILL_EXECUTION=true
local=""; [ -f docker-compose.override.yml ] && local="-f docker-compose.override.yml"
drill="docker compose -f docker-compose.yml $local -f scripts/ctrader-drill-relay/docker-compose.drill.yml"
$drill up -d --no-deps --no-build --force-recreate ctrader-relay broker-service
docker logs -f ctrader-relay
```

La deuxième ligne autorise l'exécution des ordres jusqu'au retour à la normale. La troisième garde les réglages locaux de
`docker-compose.override.yml` : sans elle, Docker les ignore. L'image `python:3.13-slim` est téléchargée la première fois. Attendre le message
« Relais prêt » et environ une minute, le temps que Broker Service redémarre.

## 2. Faire l'essai

Accepter le plan, puis cliquer **une seule fois** sur « Execute Trade ».

### Essai `refus`

1. Le relais affiche « volume abaissé sous le minimum ».
2. Trading OS affiche un ordre refusé, avec une raison qui commence par `CTRADER_REFUSED_`.
3. Vérifier dans cTrader qu'aucune position n'est ouverte. S'il y en a une, la fermer dans cTrader.
4. Ne pas cliquer sur « Réessayer » : l'ordre passerait normalement.

### Essai `reponse-perdue`

1. Le relais affiche que la réponse est retenue et que la connexion est coupée.
2. Trading OS affiche « Résultat de l'ordre inconnu » après environ 15 secondes. Il ne doit pas afficher un refus.
3. Vérifier dans cTrader qu'une seule position est ouverte, avec son stop loss.
4. **Ne pas redémarrer Broker Service**. Cliquer sur « Vérifier auprès du broker ». Si
   l'ordre n'est pas trouvé, attendre une minute et recommencer.
5. L'ordre doit être retrouvé, sans second envoi.
6. Fermer la position dans cTrader.

Si le relais affiche « ATTENTION » ou « a REFUSÉ », l'essai n'est pas valable. Vérifier d'abord cTrader. Si le relais
affiche « NON transmis », aucun ordre n'est parti.

## 3. Revenir à la normale

À faire après **chaque** essai. Cette commande retire le relais et reprend les réglages habituels :

```bash
docker compose up -d --no-deps --no-build --force-recreate broker-service
docker rm -f ctrader-relay
unset CTRADER_DRILL_MODE CTRADER_DRILL_EXECUTION
```

Vérifier le résultat. La première ligne doit commencer par `wss://`. La seconde est `false`, sauf si le trader a activé l'exécution en continu
dans `docker-compose.override.yml` :

```bash
docker exec broker-service printenv CTRADER_WEBSOCKET_ENDPOINT CTRADER_SAFETY_EXECUTION_ENABLED
```

## Arrêt d'urgence

1. Fermer la position **directement dans cTrader**. Trading OS n'est pas nécessaire.
2. Revenir à la normale avec les commandes ci-dessus.

## Ce que le rapport d'essai doit dire

- Pour `refus` : la réponse vient de cTrader, mais la demande a été changée par le relais.
- Aucun numéro de compte ni identifiant d'ordre, car le dépôt est public.

## Sécurité

- Il se connecte seulement à `demo.ctraderapi.com` et `live.ctraderapi.com`, avec une connexion chiffrée et vérifiée.
- Il écoute seulement sur l'ordinateur ou sur le réseau privé des conteneurs. Aucun port n'est ouvert.
- Il n'affiche et n'enregistre ni jeton, ni secret, ni numéro de compte.
- Le relancer prépare un nouvel essai. Il ne redémarre donc jamais seul.

## Tests

```bash
python3 -m unittest discover -s scripts/ctrader-drill-relay
```

Les tests utilisent un faux serveur local. Python 3.11 ou plus récent suffit, sans installation.
