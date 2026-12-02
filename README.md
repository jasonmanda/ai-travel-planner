# AI Travel Planner — Backend MVP

API de démarrage : demandes de voyage, catalogue de destinations et premier moteur de recommandation déterministe.

## Stack
- Java 21 / Spring Boot 4.0.0
- Spring MVC, Spring Data JPA, Validation, Actuator
- PostgreSQL 16 standard (sans PostGIS)
- Maven

> Cette version est un socle backend. Les trois destinations et leurs budgets journaliers sont des données de démonstration, pas des prix vérifiés. Le calcul ne constitue pas encore une recommandation IA. Spring AI/OpenAI, les formalités officielles, les activités détaillées, les itinéraires et les réservations ne sont pas encore intégrés.

## Démarrer
Prérequis : JDK 21+, Maven 3.9+, Docker.

```bash
docker compose up -d
mvn spring-boot:run
```

API : http://localhost:8080 — santé : http://localhost:8080/actuator/health.

Base locale : `travel_planner`, utilisateur `travel_user`, mot de passe `travel_password` (développement uniquement).

## Gestion du schéma SQL

Les évolutions de la base sont conservées sous forme de scripts SQL versionnés dans `src/main/resources/db/migration/` (V1, V2, etc.), mais **ils ne sont pas exécutés automatiquement**.

- Exécuter manuellement chaque nouveau script SQL, dans l'ordre, sur la base cible.
- Ne jamais réexécuter un script déjà appliqué.
- Ne jamais modifier un ancien script déjà appliqué à une base existante : créer un nouveau fichier SQL avec le prochain numéro de version.
- Avant une évolution, vérifier la structure et les données concernées, puis conserver le résultat de l'exécution.
- Hibernate est configuré avec `ddl-auto: validate` : il vérifie la correspondance entre les entités et le schéma, sans créer ni modifier les tables.

Pour appliquer manuellement un script depuis un terminal avec PostgreSQL :

```bash
psql -h "$DB_HOST" -p "$DB_PORT" -U "$DB_USERNAME" -d "$DB_NAME" -v ON_ERROR_STOP=1 -f src/main/resources/db/migration/V18__add_price_verification_transparency.sql
```

Adapter le nom du fichier à la migration à appliquer. Si la variable `DB_URL` n'est pas définie, utiliser explicitement les paramètres de connexion de votre environnement.

## Endpoints
- `GET /api/v1/destinations`
- `POST /api/v1/trips`
- `GET /api/v1/trips/{id}`
- `POST /api/v1/trips/{id}/recommendations`
- `GET /api/v1/trips/{id}/recommendations`

### Exemple de création
```json
{
  "departureCity": "Dakar, Sénégal",
  "nationality": "Sénégalaise",
  "adults": 2, "children": 1,
  "budget": 1500000, "currency": "XOF",
  "duration": 7, "travelPeriod": "Dates flexibles",
  "travelStyle": "En famille",
  "destinationScope": "Afrique et monde",
  "interests": ["Plage", "Culture", "Gastronomie"]
}
```

La réponse POST contient l'UUID `id`; utilisez-le pour appeler le endpoint recommendations.

## Configuration PostgreSQL locale

Le dépôt contient deux configurations de connexion distinctes. **Les valeurs par défaut de Spring Boot ne correspondent pas automatiquement à celles de Docker Compose.**

### Valeurs par défaut de Spring Boot

Lorsque l'application est lancée directement sur la machine avec `mvn spring-boot:run`, et sans variables d'environnement, `src/main/resources/application.yml` utilise :

| Paramètre | Valeur par défaut |
|---|---|
| URL JDBC | `jdbc:postgresql://localhost:5433/traveler` |
| Utilisateur | `postgres` |
| Mot de passe | Valeur de développement définie dans `application.yml` |

Ces paramètres ciblent une instance PostgreSQL locale distincte. Ils ne sont pas ceux du service Docker Compose.

### Valeurs de Docker Compose

Le fichier `compose.yaml` démarre PostgreSQL 16 avec :

| Paramètre | Valeur |
|---|---|
| Hôte depuis la machine locale | `localhost` |
| Port publié | `5432` |
| Base de données | `travel_planner` |
| Utilisateur | `travel_user` |
| Mot de passe | `travel_password` |

Ce mot de passe est réservé au développement local et ne doit jamais être réutilisé en production.

### Utiliser la base Docker Compose avec Spring Boot

Pour connecter l'application lancée sur la machine à la base Docker Compose, démarrez le service puis surchargez explicitement les paramètres Spring Boot :

```bash
docker compose up -d

export DB_URL="jdbc:postgresql://localhost:5432/travel_planner"
export DB_USERNAME="travel_user"
export DB_PASSWORD="travel_password"

mvn spring-boot:run
```

Les variables `DB_URL`, `DB_USERNAME` et `DB_PASSWORD` ont priorité sur les valeurs par défaut de `application.yml`. Vous pouvez les adapter pour utiliser une autre instance PostgreSQL sans modifier le fichier de configuration.

Si Spring Boot est exécuté dans un conteneur du même réseau Docker que PostgreSQL, utilisez le nom du service `postgres` comme hôte et le port interne `5432`, par exemple :

```text
jdbc:postgresql://postgres:5432/travel_planner
```

### Configuration de production

Définissez explicitement `DB_URL`, `DB_USERNAME` et `DB_PASSWORD` à partir d'un gestionnaire de secrets. Ne réutilisez pas les identifiants de développement et ne commitez aucun secret.

Hibernate utilise `ddl-auto: validate` : il vérifie la correspondance entre les entités et le schéma existant, mais ne crée ni ne modifie les tables. Les migrations SQL restent à appliquer manuellement selon la procédure documentée ci-dessus.

## Architecture
`destination/` catalogue pays-villes; `trip/` demandes; `recommendation/` scoring; `config/` CORS; `common/` gestion des erreurs.

## Limites connues et suite
- Le budget calculé = budget journalier catalogue × durée × voyageurs; vols, visas, assurances et coûts réels d'hébergement ne sont pas inclus.
- Le score est explicable mais très simple; il devra évoluer et être testé.
- Les formalités d'entrée doivent être alimentées par des sources officielles et datées.
- Ajouter ensuite activités/attractions, itinéraire, tests d'intégration PostgreSQL, sécurité, puis Spring AI compatible avec Boot 4.

## Base de données MVP (sans PostGIS)

Le MVP utilise PostgreSQL 16 standard. Les coordonnées sont stockées dans `cities.latitude` et `cities.longitude`. PostGIS n'est pas requis.

Les scripts SQL versionnés sont appliqués manuellement. Si un script a échoué, examiner l'erreur et l'état réel du schéma avant toute nouvelle tentative. Ne supprimez pas le volume ni les données. Si un script a déjà été appliqué avec succès, ne le modifiez pas : ajoutez un nouveau script correctif.

## Recommendation Engine V2

The deterministic recommendation engine currently ranks destinations with these weights:

- Interests/tags: 45%
- Budget fit: 40%
- Travel style inferred from catalog tags: 10%
- Preferred city/country: 5%

A neutral score is used when a criterion is not supplied or cannot safely be compared. Budget estimates are calculated as `estimated_daily_budget × duration × (adults + children)`. Each city stores the currency of its estimate in `estimated_daily_budget_currency`; V3 initializes existing demo estimates to XOF. If the requested budget uses another currency, the engine does not compare the amounts and returns `CURRENCY_NOT_COMPARABLE` rather than pretending an exchange conversion occurred.

The response includes `scoreBreakdown`, `matchedInterests`, `estimateBasis`, `estimateLimitations`, coordinates, and `notEvaluatedCriteria`. Nationality/entry formalities, seasonality, departure transport cost, and destination scope are not scored yet because the current catalog has no verified data for them. This is intentional: no visa, flight-price, or seasonal claim is invented.

### SQL script V3

`V3__add_estimate_currency.sql` adds `estimated_daily_budget_currency` with default `XOF`. Apply it manually once to each database that needs this schema change. Keep `ddl-auto: validate`; Hibernate must not alter the schema.

### Test recommendation generation

Create a trip with `POST /api/v1/trips`, copy the returned `id`, then call:

```bash
curl -X POST http://localhost:8080/api/v1/trips/REPLACE_WITH_TRIP_UUID/recommendations
```

The returned recommendations include a score breakdown and explicit warnings about criteria that are not evaluated. The engine is deterministic and does not call OpenAI yet.


## Vérification administrative des budgets journaliers (V21)

Le endpoint suivant permet à un administrateur de vérifier le budget journalier d'une ville :

`POST /api/v1/admin/catalog/cities/{id}/budget-verifications`

Il exige une authentification HTTP Basic avec le rôle `ADMIN`. Configurez `APP_ADMIN_USERNAME` et `APP_ADMIN_PASSWORD` avant de démarrer l'application.

Exemple de corps JSON :

```json
{
  "dailyBudget": 52000.00,
  "currency": "XOF",
  "sourceName": "Office national du tourisme",
  "sourceUrl": "https://example.org/city-budget-source",
  "verificationNotes": "Budget journalier contrôlé pour un voyageur, hors transport international."
}
```

La requête enregistre un instantané dans `city_budget_verification_history`, puis met à jour la ville en `VERIFIED` dans la même transaction. L'historique est append-only : une correction doit créer un nouvel événement, jamais modifier ou supprimer l'ancien.

La migration `V21__add_city_budget_verification_history.sql` doit être appliquée manuellement après V20. Elle ne valide aucune ville existante.


## Instantané des budgets dans les recommandations (V22)

Chaque recommandation conserve désormais le montant total estimé, la devise, le statut de confiance, la source, l'URL, la date de vérification et les notes tels qu'ils existaient au moment de sa génération. Une vérification ultérieure du budget d'une ville ne réécrit donc pas l'historique des recommandations déjà enregistrées.

Les anciennes recommandations ne sont pas rétroactivement qualifiées : leurs champs d'instantané restent NULL lorsque l'état historique ne peut pas être établi de façon fiable.

Appliquer manuellement `V22__snapshot_recommendation_budget_metadata.sql` après V21.


## Guide IA d'un itinéraire (Spring AI / OpenAI)

L'intégration Spring AI 2.0.2 est facultative et désactivée par défaut. Le moteur de recommandation et le planificateur déterministes continuent de fonctionner sans clé OpenAI.

Pour activer le guide IA :

```bash
export APP_AI_ENABLED=true
export SPRING_AI_MODEL_CHAT=openai
export OPENAI_API_KEY="votre-cle-openai"
export OPENAI_MODEL="gpt-5-mini"
mvn spring-boot:run
```

Ne commitez jamais la clé API. En production, utilisez un gestionnaire de secrets. Les appels IA sont facturés par le fournisseur. Sans `SPRING_AI_MODEL_CHAT=openai`, l'auto-configuration du modèle reste désactivée.

Endpoint : `POST /api/v1/itineraries/{itineraryId}/ai-guide`.

Le guide travaille exclusivement à partir de l'itinéraire déjà généré et d'un sous-ensemble des informations du catalogue. Il fournit une synthèse, des conseils de lecture par journée et des rappels de vérification. Il ne recherche pas sur le web, n'ajoute pas de lieux, ne confirme aucun prix, horaire, accès, formalité ou disponibilité. Les éléments `UNVERIFIED` et les montants estimatifs restent non confirmés. Le planificateur déterministe et ses contrôles d'éligibilité restent la source de vérité.

Variables supplémentaires : `APP_AI_ENABLED`, `SPRING_AI_MODEL_CHAT`, `OPENAI_API_KEY`, `OPENAI_MODEL`.


## Administration du catalogue et vérification factuelle

L'API d'administration expose une file de revue en lecture seule et réutilise le mécanisme existant d'historique de vérification :

- `GET /api/v1/admin/catalog/items` : fiches actives, source enregistrée, six champs essentiels, valeurs courantes et champs déjà vérifiés.
- `POST /api/v1/admin/catalog/attractions/{id}/verifications`
- `POST /api/v1/admin/catalog/activities/{id}/verifications`

Les routes `/api/v1/admin/catalog/**` sont protégées par HTTP Basic et le rôle `ADMIN`. Aucun compte n'est créé par défaut. Pour activer l'accès local, définir des identifiants hors du dépôt avant de démarrer Spring Boot :

```bash
export APP_ADMIN_USERNAME='catalog-admin'
export APP_ADMIN_PASSWORD='choose-a-long-unique-password'
mvn spring-boot:run
```

Ne pas committer ces valeurs et ne pas exposer HTTP Basic sans HTTPS en production. Le frontend ne conserve pas les identifiants dans le stockage du navigateur ; ils restent en mémoire pendant la session.

La file de revue compte un champ comme vérifié uniquement si un événement non rejeté contient ce champ et la valeur JSONB exacte actuellement présente dans le catalogue. Le formulaire photographie les valeurs de la base côté serveur : les valeurs ne sont jamais acceptées depuis le navigateur. Les six champs essentiels sont le nom, la catégorie, la description, la latitude, la longitude et la durée.

Une validation partielle ne promeut pas une fiche à `VERIFIED`. Les règles de qualité des sources et d'éligibilité aux recommandations restent inchangées. Une source opérateur demeure une source opérateur ; la validation d'un champ ne confirme pas automatiquement horaires, tarifs, disponibilité ou conditions d'accès.


## Destination scope filtering V3

The trip field `destinationScope` is applied by the deterministic recommendation engine:

- `Afrique uniquement`: only cities whose country has `continent = 'AFRICA'` are eligible.
- `Afrique et monde`: all catalogued destinations remain eligible.
- `J’ai une idée précise`: currently treated as a destination preference flow; a concrete preferred destination must be supplied separately before it can be enforced as a hard filter.

Migration `V28__add_country_continent_for_destination_scope.sql` adds `countries.continent` and classifies African countries using ISO alpha-2 codes. Countries with missing/unclassified continent metadata are intentionally excluded from Africa-only results. Apply V28 manually after V27, following the database migration procedure above. The migration is additive and does not modify previous scripts.

Recommendation responses expose the destination `continent`. The `destination_scope` criterion is no longer reported as unevaluated when the selected scope is applied; it remains unevaluated for the specific-destination flow until an actual destination is provided.


## Travel Formalities Engine V1

Migration `V29__create_travel_entry_requirements.sql` creates a nationality/destination-specific store for entry rules. It intentionally inserts no visa rules: missing data returns `NOT_VERIFIED` and `visaRequirement=UNKNOWN`, never a presumed visa exemption.

Read endpoint:

```http
GET /api/v1/travel-formalities?nationality=CF&destination=MA
```

Both parameters are ISO 3166-1 alpha-2 country codes. A populated record returns its visa category, stay/passport/health fields, source, verification timestamp, and validity date. Records that are not verified or whose `valid_until` date has passed are explicitly flagged and accompanied by a warning. The API does not provide legal advice; travelers must reconfirm requirements with the destination country's official authorities before departure.

Supported visa categories: `VISA_REQUIRED`, `VISA_ON_ARRIVAL`, `E_VISA`, `VISA_FREE`, `TRANSIT_ONLY`, `UNKNOWN`. Data must be entered only after review against authoritative government or consular sources.


## Travel Formalities Admin API V1

The read endpoint remains public and read-only. Administrative write operations are protected by HTTP Basic authentication and the `ADMIN` role at `/api/v1/admin/travel-formalities/**`. Configure `APP_ADMIN_USERNAME` and `APP_ADMIN_PASSWORD` as deployment secrets; if either is absent, no admin account is provisioned.

- `GET /api/v1/admin/travel-formalities` — list rules; optional `nationality`, `destination`, and `status` filters.
- `POST /api/v1/admin/travel-formalities` — create a rule in `REVIEW_REQUIRED`.
- `PUT /api/v1/admin/travel-formalities/{id}` — update a rule and return it to `REVIEW_REQUIRED`.
- `POST /api/v1/admin/travel-formalities/{id}/verify` — verify a rule; requires an HTTPS source URL and a non-empty decision reason.
- `POST /api/v1/admin/travel-formalities/{id}/reject` — reject a rule with a reason.
- `GET /api/v1/admin/travel-formalities/{id}/history` — view immutable before/after snapshots and actor/action metadata.

Migration `V30__create_travel_entry_requirement_audit.sql` adds the audit history table and allows `verified_at` to remain null until a rule is explicitly verified. Create/update never mark data as verified. Only the explicit verification action stamps `verified_at`.

## Destination cost breakdown V1 (V34)

Migration `V34__create_city_cost_components.sql` adds source-traceable cost components for each destination city. Apply it manually after V33 using the SQL migration procedure above. It does not seed any prices: no amount is inferred or invented.

Supported city-level categories:
- `ACCOMMODATION`
- `MEALS`
- `LOCAL_TRANSPORT`
- `ACTIVITIES`
- `OTHER`

Supported pricing bases:
- `PER_PERSON_PER_DAY`: amount × trip duration × number of travellers.
- `PER_PERSON_PER_TRIP`: amount × number of travellers.
- `PER_TRIP`: amount once for the whole group.

Each component has a trust status (`VERIFIED`, `INDICATIVE`, or `UNKNOWN`), currency, source metadata and notes. A `VERIFIED` component requires a source name, HTTP(S) URL and verification timestamp. Updates are recorded in an append-only history table.

### Administrative API

The following routes require HTTP Basic authentication and the `ADMIN` role:

- `GET /api/v1/admin/catalog/cities/{cityId}/cost-components` — list the current cost components for a city.
- `PUT /api/v1/admin/catalog/cities/{cityId}/cost-components/{category}` — create or update a component and append a history event.

Example request:

```json
{
  "amount": 25000,
  "currency": "XOF",
  "pricingBasis": "PER_PERSON_PER_DAY",
  "dataStatus": "VERIFIED",
  "sourceName": "Source tarifaire officielle",
  "sourceUrl": "https://example.org/pricing",
  "notes": "Tarif vérifié par personne et par jour; préciser les inclusions."
}
```

Use `INDICATIVE` only for a clearly labelled estimate and `UNKNOWN` when no amount is available. Never promote an indicative amount to verified without checking its source.

### Recommendation calculation

When a city has cost components, recommendation responses include:
- `costBreakdown`: each component, its pricing basis, trust status, source and calculated trip amount.
- `estimatedStayCost`: subtotal for the configured destination-stay components; `estimatedTripBudget` remains available for compatibility.
- `costCoverage`: configured and verified component counts, missing required categories, currency comparability and excluded categories.

The subtotal is not a complete end-to-end trip price. International flights, visa fees and travel insurance are deliberately excluded because they depend on the departure route, nationality or traveller profile. They are not filled with generic city averages.

The budget score uses the component subtotal only when accommodation, meals and local transport are all present and verified, all priced components are verified, and their currencies are comparable with the requested trip budget. Otherwise the component subtotal may be displayed as partial, but it does not influence the recommendation score. If no component data exists, the legacy daily-budget calculation remains in place for backward compatibility.

Each recommendation stores a snapshot of the component values used at generation time. Later catalogue edits do not rewrite historical recommendation cost breakdowns.

