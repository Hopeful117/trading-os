# Trading OS

Trading OS est une plateforme personnelle d'aide au trading, construite autour de cTrader. Elle lit les marchés,
calcule le risque et prépare les plans de trade. Le trader décide, et aucun ordre ne part sans son accord.

Claude est l'assistant et l'interface de conversation : il lit les données et les idées de Trading OS, les explique
et prépare un plan à la demande. Le site web permet de suivre le même parcours sans Claude.

> **Aucun avantage prouvé.** Les règles de trading testées jusqu'ici n'ont montré aucun gain démontré après les frais.
> Trading OS n'est pas un robot de trading, ne donne pas de conseil financier et ne promet aucun résultat.

![Page d'un plan de trade, avec des données d'exemple](docs/images/plan-de-trade.png)

## Ce que fait Trading OS

| Besoin | Fonctions |
| --- | --- |
| Choisir un marché | Comparer jusqu'à dix marchés, voir les devises fortes et faibles, les marchés liés et les situations apparues pendant une absence |
| Lire un marché | Tendance, niveaux de prix, volatilité, annonces économiques et amplitude probable des quatre prochaines heures |
| Trouver des idées | Market Intelligence propose dans Claude des idées sur EUR/USD et GBP/USD, avec une entrée, un stop et un objectif, puis enregistre leur résultat. Sa règle n'est pas prouvée |
| Vérifier une idée | Distance du stop et des objectifs, spread, probabilité de les toucher et répétition d'une position déjà ouverte |
| Préparer un plan | Quantité calculée à partir du risque accepté, limites du compte et prix limite d'entrée |
| Décider et envoyer | Acceptation ou refus du plan, contrôle du risque, stop et objectif attendus au prix du moment sur cTrader, puis envoi de l'ordre par le trader |
| Suivre | Positions, historique, fermeture d'une position cTrader et suivi d'un challenge FTMO |

L'amplitude et les probabilités sont affichées avec leurs résultats vérifiés. Elles ne donnent pas la direction du
marché.

![Comparaison des marchés, avec des données d'exemple](docs/images/comparer-les-marches.png)

## De l'idée à l'ordre

```mermaid
flowchart TD
    A[Données de marché] --> B[Market Intelligence : analyses et idées]
    B --> C[Discussion avec Claude ou lecture sur le site]
    C --> D[Plan de trade]
    D --> E{Le trader accepte ?}
    E -- Non --> F[Aucun ordre]
    E -- Oui --> G{Contrôle du risque}
    G -- Refusé --> F
    G -- Accepté --> H[Le trader envoie l'ordre]
    H --> I[Dernier contrôle, puis cTrader ou simulation]
```

- Les règles de risque sont déterministes : les mêmes données donnent toujours la même réponse. Aucune IA ne peut les
  contourner.
- Claude ne peut ni envoyer un ordre, ni modifier une position, ni lire les identifiants du broker. Il n'accède qu'aux
  comptes et aux actions autorisés dans la page Agents.
- Un ordre sans réponse claire du broker n'est jamais renvoyé automatiquement. Son état doit d'abord être vérifié.

Un compte `PAPER` reste entièrement simulé dans Trading OS. Un compte `LIVE` est relié à un broker, même s'il s'agit
d'un compte de démonstration ou d'un challenge.

## État du projet

La V1 est en cours de clôture. Trading OS reste un prototype.

- **Vérifié sur cTrader en démonstration :** l'envoi d'ordres au marché, un refus du broker, la perte d'une réponse et la
  fermeture d'une position.
- **Limites actuelles :** seuls les ordres au marché sont envoyés à cTrader. L'exécution sur Kraken ne fait pas partie de
  la V1. Chaque service doit tourner en une seule instance.
- **Recherche :** les 42 règles testées sur EUR/USD et GBP/USD, de janvier 2021 à juin 2026, n'ont pas montré d'avantage
  prouvé. Un premier filtre par apprentissage automatique n'a pas amélioré le résultat. Voir les stories
  [0294](docs/architecture/stories/0294-test-bench-for-plan-rules/story.md) et
  [0296](docs/architecture/stories/0296-machine-learning-filter-for-plan-rules/story.md).

Le détail est dans la [définition de la V1 terminée](docs/TRADING_OS_V1_TRADER_DEFINITION_OF_DONE.md) et dans les
[limites connues et procédures](docs/V1_KNOWN_LIMITS_AND_OPERATIONS.md).

## Architecture

Services Java 21 et Spring Boot, site Angular 21, outils Python et bases PostgreSQL.

| Composant | Rôle |
| --- | --- |
| [`gateway`](gateway) | Entrée unique, authentification et routage |
| [`trading-core`](trading-core) | Comptes, décisions, exécution, positions et challenges |
| [`risk-domain`](risk-domain/README.md) | Règles de risque déterministes |
| [`broker-service`](broker-service) | Échanges avec les brokers et identifiants chiffrés |
| [`market-data`](market-data) | Catalogue, prix, bougies et état des marchés |
| [`market-intelligence`](market-intelligence) | Analyses, idées, opportunités, plans et prévisions |
| [`news-service`](news-service) | Calendrier économique et actualités |
| [`trading-os-web`](trading-os-web/README.md) | Site web |
| [`mcp-adapter`](mcp-adapter/README.md) | Outils de Trading OS pour Claude et les autres clients MCP |
| [`ai-engine`](ai-engine) | Interprétation par IA, désactivée par défaut et sans autorité |
| [`research/ml`](research/ml/README.md) | Tests hors ligne des règles et des modèles |
| [`eureka-server`](eureka-server) | Découverte des services |

## Démarrage rapide

Il faut Docker avec Docker Compose, et OpenSSL.

1. Créez `.env` et les secrets JWT :

   ```bash
   ./scripts/bootstrap-local-env.sh
   ```

2. Dans `.env`, donnez à `BROKER_MASTER_KEY` une clé créée avec `openssl rand -base64 32`. Broker Service ne démarre pas
   sans elle.
3. Démarrez les services :

   ```bash
   docker compose up --build
   ```

Le site est ensuite disponible sur <http://localhost:17085>.

Pour relier cTrader, complétez les variables `CTRADER_*` dans `.env`. `CTRADER_MARKET_DATA_TOKEN_MASTER_KEY` demande une
autre clé, créée de la même façon. L'envoi d'ordres à cTrader est désactivé dans `docker-compose.yml` et doit être activé
volontairement.

La veille des marchés et les idées de Market Intelligence sont désactivées par défaut. Pour les activer, indiquez les marchés
dans `MARKET_WATCH_MARKETS`, par exemple `EUR/USD,GBP/USD`. Ce réglage sert seulement à créer la première liste : ensuite,
choisissez les marchés sur la page « Marchés suivis » du site, sans redémarrage.

- [Connecter Claude ou un autre client MCP](mcp-adapter/README.md)
- [Prérequis, ports, tests et accès depuis une autre machine](TOOLS.md)

N'exposez pas ces ports sur Internet : la configuration locale utilise HTTP.

## Documentation

- [Guide de l'architecture](docs/architecture/README.md)
- [Décisions d'architecture (ADR)](docs/architecture/adr/README.md)
- [Stories](docs/architecture/stories/README.md)
- [Règles de contribution](AGENTS.md)

Les modifications passent par une pull request, relue et fusionnée par un humain. Ne committez jamais de secret, de clé
API ni d'identifiant de broker.

## Licence

[Apache 2.0](LICENSE)
