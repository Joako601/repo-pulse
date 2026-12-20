# repo-pulse

Automation and insights for GitHub repositories, built as a GitHub App. It receives webhooks in real
time and acts on them.

- **Labels** every pull request by type, size and breaking changes.
- **Measures** how pull requests flow through each repository: time to merge, time to first review,
  sizes and more, through a [REST API](#metrics-api).
- **Writes** the changelog of what is not released yet and keeps a [draft release](#changelogs-and-releases)
  with it, ready for you to publish.

**Planned:** a health dashboard per repository.

## Labels

| Label | When |
|---|---|
| `type/feat`, `type/fix`, `type/docs`, `type/refactor`, `type/test`, `type/chore`, `type/perf`, `type/ci`, `type/build`, `type/style`, `type/revert` | The title follows [Conventional Commits](https://www.conventionalcommits.org), e.g. `feat(api): add search` |
| `breaking-change` | The title has `!` (`feat!: ...`) or the body contains `BREAKING CHANGE` |
| `size/XS` `size/S` `size/M` `size/L` `size/XL` | Added plus deleted lines: under 10, 50, 250, 1000, or more |

Labels are created in the repository if missing and updated when the pull request changes. Labels
added by people are never touched.

## Changelogs and releases

In the repositories you list in `RELEASES_REPOSITORIES`, every merge into the main branch updates a
draft release with the notes and the next version. **You review it and publish it on GitHub**, which
creates the tag; the next merge starts a new draft.

| Merged since the last version | Next version | In `0.x` |
|---|---|---|
| Any breaking change | `2.0.0` | `0.5.0` |
| Otherwise, any `feat` | `1.5.0` | `0.5.0` |
| Anything else | `1.4.3` | `0.4.3` |

(From `1.4.2` and `0.4.2`.) The last version is the highest tag such as `v1.4.2` or `1.4.2`; without
any, the first one is `v0.1.0`.

You can edit the draft. Text outside the two HTML comments around the generated notes is kept, and so
is a version or name you change. Delete the comments and the App leaves that draft alone.

Any repository where the App is installed, listed or not, can be queried through the API, with a
[key](#metrics-api):

```bash
API=http://localhost:8080/api/v1/repositories
curl -H "Authorization: Bearer $KEY" "$API/OWNER/REPO/changelog"
curl -H "Authorization: Bearer $KEY" -H "Accept: text/markdown" "$API/OWNER/REPO/changelog"
```

## Architecture

A modular monolith on Java 25 and Spring Boot 4, with boundaries enforced by Spring Modulith. The
reasons behind each choice are in [docs/adr](docs/adr).

```mermaid
flowchart LR
    GH[GitHub] -- "signed webhook" --> WEB

    subgraph APP[Application]
        subgraph ingestion
            WEB["POST /webhooks/github"]
            WORKER[Inbox worker]
        end
        subgraph github
            CATALOG[Catalog sync]
            HISTORY[History import]
            API["API clients: tokens, rate limit, ETag"]
        end
        subgraph labeling
            LABELER[Labeling rules]
        end
        subgraph metrics
            METRICS["GET .../metrics/pull-requests"]
        end
        subgraph changelog
            CHANGELOG["GET .../changelog"]
            DRAFTS[Draft release updates]
        end
    end

    subgraph DB[PostgreSQL]
        INBOX[(webhook_inbox)]
        EVENTS[(event_publication)]
        TABLES[(repositories, pull requests, reviews)]
    end

    WEB -- "store, then 202" --> INBOX
    INBOX -- "claim" --> WORKER
    WORKER -- "domain event" --> EVENTS
    EVENTS -- "async" --> CATALOG
    EVENTS -- "async" --> LABELER
    CATALOG --> TABLES
    CATALOG -- "pull request merged" --> DRAFTS
    LABELER --> API
    CHANGELOG --> API
    DRAFTS --> API
    API -- "REST" --> GH
    HISTORY -- "GraphQL" --> GH
    HISTORY --> TABLES
    TABLES --> METRICS
    TABLES --> CHANGELOG
    TABLES --> DRAFTS
    CLIENT[API client] -- "API key" --> METRICS
    CLIENT -- "API key" --> CHANGELOG
```

- **Nothing is lost:** a webhook is stored before it is acknowledged. Failures are retried with
  backoff, both when processing the inbox and in each listener.
- **Duplicates are ignored:** the delivery id is unique, so a repeated webhook is stored only once.
- **History is complete:** the last year is imported on installation, and a daily pass recovers
  changes whose webhook never arrived.

| Module | Responsibility |
|---|---|
| `ingestion` | Webhook endpoint, signature check, inbox, and translation of payloads into domain events |
| `github` | App authentication, API clients, history import, and stored repositories, pull requests and reviews |
| `labeling` | Labeling rules and their application |
| `metrics` | Pull request metrics and their REST API |
| `changelog` | Release notes, next version, their REST API and draft releases |
| `shared` | API keys, clock, scheduling, event retries and common types |

Inside each module: `domain` (plain Java), `application` (use cases) and `adapters`.

## Create the GitHub App

1. Go to **Settings → Developer settings → GitHub Apps → New GitHub App**.
2. **Webhook URL:** the public address of the service plus `/webhooks/github`. For local work, see
   [Receive webhooks locally](#receive-webhooks-locally).
3. **Webhook secret:** generate one with `openssl rand -hex 32`.
4. **Repository permissions:**
   - Pull requests: Read and write
   - Issues: Read and write (labels belong to the issues API)
   - Contents: Read and write, for [changelogs and releases](#changelogs-and-releases). GitHub has no
     narrower permission for releases: this one also allows changing code, which the App never does.
     Read-only is enough to query changelogs without drafts; without it, everything else works
   - Metadata: Read-only
5. **Subscribe to events:** Pull request and Pull request review. Installation events arrive without subscribing.
6. Create the App, note its **App ID** and generate a **private key**, which downloads a `.pem` file.
7. **Install App** on the repositories you want to use it with.

If you add a permission later, each installation has to accept it: GitHub shows the request in
**Settings → Applications → Configure**.

## Run it locally

You need Docker. To run it from Gradle you also need a JDK 17 or later; the JDK 25 used to build is
downloaded automatically.

```bash
cp .env.example .env    # fill in the App ID, webhook secret and private key
docker compose up --build
```

| URL | What |
|---|---|
| `http://localhost:8080/webhooks/github` | Webhook endpoint |
| `http://localhost:8080/swagger-ui.html` | API documentation (not in production) |
| `http://localhost:8081/actuator/health` | Health |
| `http://localhost:8081/actuator/prometheus` | Metrics |

If a port is taken, set `APP_PORT`, `MANAGEMENT_HOST_PORT` or `POSTGRES_PORT`.

To run the application from Gradle, with a temporary database:

```bash
set -a; source .env; set +a
./gradlew bootTestRun
```

### Receive webhooks locally

GitHub has to reach your machine. With [smee.io](https://smee.io), open a channel there, use its
address as the App's webhook URL and run:

```bash
npx smee-client --url https://smee.io/YOUR_CHANNEL --target http://localhost:8080/webhooks/github
```

smee re-encodes the JSON body, which can occasionally break the signature (401). A tunnel forwards
it untouched; use the address it prints plus `/webhooks/github`:

```bash
cloudflared tunnel --url http://localhost:8080
```

Then open a pull request titled `feat: try labels` in a repository where the App is installed.

### Send a webhook by hand

This checks reception without GitHub. Use the secret from your `.env`:

```bash
SECRET=your-webhook-secret
BODY='{"zen":"Keep it logically awesome."}'
SIGNATURE=$(printf '%s' "$BODY" | openssl dgst -sha256 -hmac "$SECRET" | awk '{print $NF}')

curl -i http://localhost:8080/webhooks/github \
  -H 'Content-Type: application/json' \
  -H 'X-GitHub-Event: ping' \
  -H "X-GitHub-Delivery: $(uuidgen)" \
  -H "X-Hub-Signature-256: sha256=$SIGNATURE" \
  -d "$BODY"
```

It returns `202`, or `401` if you change the signature. To see what was stored:

```bash
docker compose exec postgres psql -U repopulse -c \
  'select delivery_id, event_type, status, attempts, last_error from webhook_inbox'
```

## Metrics API

Create a key for each client. The service only needs its hash:

```bash
KEY=$(openssl rand -hex 32); echo "key: $KEY"
printf %s "$KEY" | sha256sum    # add to .env: API_KEYS=my-client:<this hash>
```

```bash
API=http://localhost:8080/api/v1/repositories
curl -H "Authorization: Bearer $KEY" "$API"
curl -H "Authorization: Bearer $KEY" "$API/OWNER/REPO/metrics/pull-requests?from=2026-11-01&to=2026-12-01"
curl -H "Authorization: Bearer $KEY" "$API/OWNER/REPO/metrics/pull-requests/trend?interval=month"
```

Dates are whole days in UTC and `to` is exclusive. By default the period is the last 30 days; the
maximum is 366.

| Field | Meaning |
|---|---|
| `opened`, `merged`, `closedWithoutMerge` | Pull requests to which that happened in the period |
| `mergedWithoutReview` | Merged before anyone but the author or a bot reviewed them |
| `timeToMerge` | From opening to merging, of those merged in the period |
| `timeToFirstReview` | Until someone other than the author or a bot reviews, of those opened in the period. Drafts count from the moment they are ready |
| `mergedBySize` | Merged pull requests by size, with the same limits as the labels |
| `openNow` | Open at this moment, whatever the period |
| `historyComplete` | `false` while history is being imported, or if the period starts before `dataSince` |

Times are the median, 75th and 90th percentiles in hours. `pullRequests` is how many were measured:
with few, the percentiles say little.

## Configuration

Secrets are read only from the environment.

| Variable | Required | Description |
|---|---|---|
| `GITHUB_APP_ID` | Yes | App ID or Client ID |
| `GITHUB_WEBHOOK_SECRET` | Yes | Webhook secret of the App |
| `GITHUB_APP_PRIVATE_KEY` | One of the two | Private key as PEM text (`\n` is accepted for line breaks) |
| `GITHUB_APP_PRIVATE_KEY_PATH` | One of the two | Path to the `.pem` file |
| `API_KEYS` | For the API | `name:sha256` of each client's key, separated by commas |
| `RELEASES_REPOSITORIES` | No | Where to keep draft releases: `owner/repo` or `owner/*`, separated by commas. Empty: nowhere |
| `SPRING_PROFILES_ACTIVE` | In production | `local` (default) or `prod` |
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | In production | PostgreSQL connection |
| `MANAGEMENT_PORT` | No | Port for health and metrics (8081). Do not expose it to the internet |
| `GITHUB_API_URL`, `GITHUB_GRAPHQL_URL` | No | For GitHub Enterprise Server |

Other settings (`app.webhook.*`, `app.inbox.*`, `app.events.*`, `app.github.*`, `app.history.*`,
`app.releases.*`) have defaults, documented in their `*Properties` classes.

## Development

```bash
./gradlew build                              # compile and run every test (needs Docker)
./gradlew test --tests '*ModularityTests'    # check module boundaries
```

Integration tests use a real PostgreSQL (Testcontainers) and a simulated GitHub (WireMock). The
module test also writes diagrams to `build/spring-modulith-docs`.

Commits follow [Conventional Commits](https://www.conventionalcommits.org).

### Rename the project

The name is provisional. With a clean working tree:

```bash
scripts/rename-project.sh new-name com.example.newname
```
