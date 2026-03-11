# AutoCrawlerDatasetGenerator

[![CI test-fast](https://img.shields.io/github/actions/workflow/status/ivanf/AutoCrawlerDatasetGenerator/ci.yml?branch=main&event=push&label=CI%20test-fast)](https://github.com/ivanf/AutoCrawlerDatasetGenerator/actions/workflows/ci.yml)
[![CI verify-full](https://img.shields.io/github/actions/workflow/status/ivanf/AutoCrawlerDatasetGenerator/ci.yml?branch=main&event=push&label=CI%20verify-full)](https://github.com/ivanf/AutoCrawlerDatasetGenerator/actions/workflows/ci.yml)

MVP em Java + Spring Boot para crawlear páginas com base em termos e gerar dataset JSONL.

## Comandos rápidos

```bash
./mvnw -q test
./mvnw -q verify
./mvnw -q -DskipITs=true verify
docker compose up -d postgres
```

## Rodar

```bash
./mvnw spring-boot:run
```

No Windows (PowerShell):

```powershell
.\mvnw.cmd spring-boot:run
```

Testes:

```powershell
# unit/contract (rapido, sem IntegrationTest)
.\mvnw.cmd test

# suite completa (inclui *IntegrationTest via Failsafe)
.\mvnw.cmd verify

# smoke IT unico (contexto + flyway + seed + export idempotente)
.\mvnw.cmd -DskipITs=false "-Dit.test=SmokeIntegrationTest" failsafe:integration-test failsafe:verify
```

Package seguro no Windows (evita lock de JAR no `target`):

```powershell
.\ops\package-safe.ps1 -SkipTests
```

### Dev helper script (Windows)

Use o script da raiz para subir engine + consumer com checks automáticos:

```powershell
.\dev-run.ps1
```

Smoke check rápido (sobe engine temporária em `8083`, valida `/admin` e encerra):

```powershell
.\dev-run.ps1 -Smoke
```

Se `8082` estiver ocupado, suba o consumer em outra porta (exemplo `8084`):

```powershell
.\dev-run.ps1 -ConsumerPort 8084
```

Sem Postgres local para o consumer, rode com profile `h2`:

```powershell
.\dev-run.ps1 -ConsumerPort 8084 -ConsumerProfile h2
```

## Convenção de instâncias (local)

- Engine (AutoCrawlerDatasetGenerator): `http://localhost:8080`
- Consumer (`catalog-consumer`): `http://localhost:8082`

Profiles recomendados para evitar mistura de runs/DB/artifacts:

- `engine-a` (porta `8080`, DB default `autocrawler_db_engine_a`)
- `engine-b` (porta `8081`, DB default `autocrawler_db_engine_b`)

Exemplo PowerShell:

```powershell
# engine-a (principal)
$env:SPRING_PROFILES_ACTIVE="engine-a,dev"
.\mvnw.cmd spring-boot:run

# engine-b (somente quando precisar paralelizar outra engine)
$env:SPRING_PROFILES_ACTIVE="engine-b,dev"
.\mvnw.cmd spring-boot:run
```

## Admin datasets source

Configuração de leitura no `/admin/datasets`:

- `crawler.admin.datasets.source=db_first|db_only|fs_only` (default `db_first`)
- `crawler.admin.datasets.allow-fallback-on-empty=false|true` (default `false`)

Regras:

- `db_only`: nunca cai para filesystem.
- `db_first`: cai para filesystem só se DB estiver indisponível (ou se `allow-fallback-on-empty=true` e DB global estiver vazio).
- `fs_only`: força leitura local para debug/legado.

## Fonte de verdade por endpoint

- `/admin/datasets`: segue `crawler.admin.datasets.source` (`db_only|db_first|fs_only`) e `crawler.admin.datasets.allow-fallback-on-empty`.
- `/datasets` (DatasetController API): DB metadata (`CrawlMetadataService`) como fonte principal.
- `/portal/**` catálogo/datasets (PortalController): DB metadata filtrada por visibilidade/owner.
- `/admin/runs`: visão combinada de metadata DB + artefatos locais para inspeção operacional.
- `/admin/files/view`: leitura direta de artefatos no filesystem (debug/forense), sem virar fonte primária de catálogo.

## Endpoint

`POST /crawl`

Exemplo:

```bash
curl -X POST http://localhost:8080/crawl \
  -H "Content-Type: application/json" \
  -d '{
    "terms": ["adas", "acc", "lane keep"],
    "seeds": ["https://example.com/docs/"],
    "maxPages": 200,
    "maxDepth": 3,
    "sameHostOnly": true,
    "delayMs": 600,
    "maxBackoffMs": 120000,
    "maxRetries": 2,
    "retryFastDelayMs": 800,
    "retrySlowDelayMs": 5000,
    "retryOnForbidden": false,
    "progressLogEvery": 50,
    "dropQueryParameters": true,
    "allowedQueryParameters": ["lang", "page"],
    "extractors": ["plain-text", "html-main"],
    "useSitemaps": true,
    "maxSitemapUrls": 2000,
    "chunkSize": 900,
    "chunkOverlap": 150,
    "minChunkChars": 300,
    "allowedPathPrefixes": ["/docs", "/wiki"],
    "blockedPathContains": ["/commits", "/commit/", "/pull", "/issues", "/actions", "/releases", "/branches", "/tags", "/contributors", "/watchers", "/stargazers", "/network", "/forks"],
    "blockedPathPrefixes": ["/login", "/search"],
    "blockedPathRegexes": [".*/page/[2-9][0-9]*(/.*)?$"],
    "pathBucketLimits": {"/news": 10000, "/review": 5000},
    "maxPagesPerHost": 200,
    "maxBytesPerHost": 200000000,
    "maxDepthPerHost": 6,
    "persistState": true,
    "stateDir": ".crawler-state",
    "resumeCrawl": true,
    "frontierSnapshotEnabled": true,
    "frontierSnapshotPath": ".crawler-state/frontier-state.json.gz",
    "frontierSnapshotEveryUrls": 100,
    "frontierSnapshotEverySeconds": 30,
    "enforceQualityGate": true,
    "minQualityScore": 0.35,
    "datasetName": "tudocelular-reviews",
    "datasetDescription": "Reviews e fichas tecnicas de smartphones",
    "datasetOwner": "data-team",
    "crawlFrequency": "daily",
    "datasetVisibility": "private",
    "datasetLicense": "internal",
    "datasetTermsOfUseUrl": "https://example.com/terms",
    "datasetSourceAttribution": "Dados coletados de fontes publicas",
    "enforcePublishGate": true,
    "publishMinQualityScore": 0.35,
    "publishMaxFailureRate": 0.40,
    "publishMaxDuplicateRatio": 0.70,
    "publishMinChunks": 100,
    "publishMinVolumeRatio": 0.30,
    "outputPath": "datasets/{dataset}-{version}.jsonl",
    "outputPathVersioned": true,
    "storeRawPages": true,
    "rawStorageDir": "raw-pages",
    "rawStorageCompress": true
  }'
```

`POST /crawl/job`

Executa job declarativo em YAML (`jobPath` para arquivo no disco ou `yaml` inline):

```bash
curl -X POST http://localhost:8080/crawl/job \
  -H "Content-Type: application/json" \
  -d '{
    "jobPath": "jobs/tudocelular-safe.yaml"
  }'
```

Exemplo de `jobs/tudocelular-safe.yaml`:

```yaml
job:
  name: tudocelular-safe
  allowedDomains: ["tudocelular.com"]
  request:
    datasetName: tudocelular
    seeds: ["https://www.tudocelular.com/"]
    useSitemaps: true
    allowedPathPrefixes: ["/celulares", "/review", "/noticias", "/compare"]
    blockedPathPrefixes: ["/search", "/tag", "/tags", "/login", "/account"]
    outputPath: "datasets/{dataset}-{version}.jsonl"
```

`POST /crawl/job/group`

Executa o mesmo template de job em modo expandido: **1 run por seed**, com isolamento automático de estado/output por seed.

```bash
curl -X POST http://localhost:8080/crawl/job/group \
  -H "Content-Type: application/json" \
  -d '{
    "jobPath": "jobs/tudocelular-safe.yaml"
  }'
```

Regras de isolamento no modo group:

- `seeds`: cada seed vira uma execução independente
- `stateDir`: sufixado com `seedHash`
- `frontierSnapshotPath`: sufixado com `seedHash` (se informado)
- `outputPath`: sufixado com `seedSlug-seedHash` (ou placeholders abaixo)
- `rawStorageDir`: sufixado com `seedSlug` (se informado)

Placeholders suportados para group-run:

- `{seedSlug}`
- `{seedHash}`

## Product Discovery + Product Detail

Novo modo no crawl request: `crawlMode=PRODUCT_DETAIL`.

Pipeline:

1. descoberta de candidatos de produto em páginas seed/listagem
2. fetch de detalhe dos candidatos (`maxProductDetails`)
3. extração estruturada com JSON-LD, microdata, OG/meta e fallback regex
4. export em duas camadas:
   - `*.product.all.jsonl`
   - `*.product.ready.marketplace-ml.jsonl`

Campos novos (opcionais e backward-compatible): `sourceUrl`, `canonicalUrl`, `name`, `brand`, `price`, `images`, `evidence[]`, `ready`.

Relatórios de debug por run:

- `reports/product-candidates-{runId}.json`
- `reports/product-extracted-{runId}.json`

Exemplo de request JSON:

```json
{
  "terms": ["amortecedor", "pastilha", "filtro"],
  "seeds": ["https://www.exemplo-autopecas.com.br/"],
  "crawlMode": "PRODUCT_DETAIL",
  "maxPages": 400,
  "maxDepth": 3,
  "maxProductCandidates": 3000,
  "maxProductDetails": 800,
  "sameHostOnly": true,
  "delayMs": 600,
  "extractors": ["html-main"],
  "outputPath": "datasets/auto-parts-catalog-{version}.jsonl"
}
```

### End-to-End com catalog-consumer

```powershell
cd .\catalog-consumer
.\mvnw.cmd -q -DskipTests exec:java `
  "-Dexec.mainClass=com.autocrawler.catalogconsumer.cli.ImportDatasetCli" `
  "-Dexec.args=--dataset ..\datasets\auto-parts-catalog-v0003.product.all.jsonl --dataset-name auto-parts-catalog --dataset-version v0003 --mode DISCOVER --target marketplace-ml"
```

Métricas-chave no consumer:

- `completeDimensionsRate`
- `usefulCodeRate`
- `productReadyRate`

## Admin Console (Thymeleaf + HTMX)

HAC-lite server-side UI:

- `GET /admin` dashboard
- `GET /admin/runs` runs list
- `GET /admin/runs/{runId}` run detail
- `GET /admin/runs/{runId}/progress` HTMX fragment (auto refresh)
- `GET /admin/runs/{runId}/chunks` HTMX fragment (auto refresh)
- `GET /admin/runs/{runId}/failures` HTMX fragment (auto refresh)
- `GET /admin/runs/{runId}/products/candidates` HTMX fragment (product URL candidates)
- `GET /admin/runs/{runId}/products/extracted` HTMX fragment (product entities extracted)
- `GET /admin/crawl` start-crawl form
- `POST /admin/crawl` starts crawl asynchronously (returns to run detail when runId is available)
- `POST /admin/runs/{runId}/stop` cooperative cancel
- `POST /admin/runs/{runId}/export?format=jsonl|parquet` async export trigger
- `GET /admin/datasets` dataset list

As telas `/admin/*` exibem um banner de instância com `INSTANCE`, `PORT`, `DB` e `BUILD` para evitar confusão entre processos.

`catalog-consumer` continua independente do HAC Lite: a integração é por arquivo de dataset (`JSONL/Parquet`) + import via API/CLI do consumer.

Legacy static admin is still available at:

- `GET /admin/legacy`

`GET /datasets`

Lista datasets registrados (metadata + versão mais recente).

`GET /datasets/{name}/versions`

Lista histórico de versões do dataset.

`GET /datasets/{name}/versions/{version}/search?q=...`

Busca textual de chunks persistidos da versão.

`GET /datasets/{name}/versions/{version}/pages?urlContains=...&q=...`

Lista páginas agregadas por URL da versão.

`GET /datasets/{name}/latest/search?q=...`

Busca textual usando automaticamente a última versão publicada.

`GET /datasets/{name}/latest/pages?urlContains=...&q=...`

Lista páginas da última versão.

`GET /datasets/{name}/changes?from=12&to=13&sampleLimit=20&publishedOnly=true`

Calcula diff entre versões: páginas novas, removidas, alteradas e `changeScore`.

`GET /datasets/{name}/versions/{version}/export?format=jsonl|parquet&force=false`

Dispara export assíncrono da versão (ou reutiliza o último job se já existir) e retorna `exportId`, `status`, `downloadUrl`, `manifestUrl`, `checksumSha256` e `fileSizeBytes`.

`GET /exports/{exportId}`

Consulta status do job de export.

`GET /exports/{exportId}/download?expires=...&sig=...`

Baixa o arquivo gerado quando estiver em storage local (URL assinada).

`GET /exports/{exportId}/manifest?expires=...&sig=...`

Baixa `dataset-card.json` (manifest com metadados da versão e checksum).

`POST /normalization/preview`

Executa pipeline de normalização com profile/extractors configuráveis.
Aceita dois modos:

- payload inline (`url/title/html/text`)
- preview por `runId` (`runId + sample`) puxando chunks do metadata store

Exemplo:

```bash
curl -X POST http://localhost:8080/normalization/preview \
  -H "Content-Type: application/json" \
  -d '{
    "url": "https://example.com/pastilha-freio",
    "title": "Pastilha de freio dianteira",
    "contentType": "text/html",
    "html": "<html><body><h1>Pastilha de freio</h1><p>EAN 7891234567890 OEM ABC-123 Gol 2012-2018</p></body></html>",
    "profile": "autoparts",
    "extractors": ["dom", "regex", "llm_optional"]
  }'
```

Exemplo por `runId`:

```bash
curl -X POST http://localhost:8080/normalization/preview \
  -H "Content-Type: application/json" \
  -d '{
    "runId": "11111111-1111-1111-1111-111111111111",
    "sample": 25,
    "profile": "autoparts",
    "extractors": ["dom", "regex", "llm_optional"]
  }'
```

`GET /normalization/config`

Retorna profile/extractors ativos, escopo de dedupe, policy de LLM e profiles disponíveis.

`POST /normalization/run`

Executa normalização com `quality gates`, grava artifact no `artifact store` e persiste metadados fortes em `normalization_run` (quando `crawler.metadata.enabled=true` e `persist=true`).

Exemplo:

```bash
curl -X POST http://localhost:8080/normalization/run \
  -H "Content-Type: application/json" \
  -d '{
    "runId": "11111111-1111-1111-1111-111111111111",
    "sample": 50,
    "profile": "autoparts",
    "extractors": ["dom", "regex", "llm_optional"],
    "persist": true
  }'
```

`POST /apikeys`

Cria API key (requer header `X-Admin-Token` válido).

`GET /apikeys`

Lista API keys (requer `X-Admin-Token`).

`POST /apikeys/{keyId}/rotate`

Rotaciona API key e retorna novo segredo (requer `X-Admin-Token`).

`POST /apikeys/{keyId}/revoke`

Revoga API key (requer `X-Admin-Token`).

`GET /apikeys/{keyId}/usage?date=YYYY-MM-DD`

Consulta uso diário para billing (`requests`, `bytes_out`, `export_request_count` por grupo).

`GET /billing/plans`

Lista catálogo de planos (Free/Basic/Pro/Enterprise) com quotas e preço mensal.

`POST /billing/customers`

Cria/atualiza customer de billing por `owner` e plano (requer `X-Admin-Token`).

`GET /billing/customers/{customerId}`

Consulta customer de billing (requer `X-Admin-Token`).

`GET /billing/customers/by-owner?owner=...`

Consulta customer de billing por owner (requer `X-Admin-Token`).

`POST /billing/customers/{customerId}/plan`

Troca plano (`applyNow=true|false`) e registra histórico (`billing_subscription_change`) (requer `X-Admin-Token`).

`POST /billing/checkout`

Cria sessão de checkout (Stripe quando configurado, fallback mock) (requer `X-Admin-Token`).

`POST /billing/portal`

Cria sessão do customer portal Stripe (ou fallback mock) (requer `X-Admin-Token`).

`POST /billing/webhooks/stripe`

Webhook Stripe para atualizar status da assinatura, período e plano.
Quando `crawler.billing.auto-provision.enabled=true`, no `checkout.session.completed` executa fulfillment automático:
`pagamento -> tenant -> API key -> plano -> email`.

`POST /portal/auth/request-link`

Solicita magic link para login no portal self-service.

`POST /portal/auth/consume`

Consome token do magic link e cria sessão (`HttpOnly` cookie `PORTAL_SESSION`) + `csrfToken`.

`GET /portal/me`

Retorna sessão atual do portal.

`GET /portal/plans`

Lista planos disponíveis para o usuário autenticado no portal.

`GET /portal/keys`

Lista API keys do owner autenticado no portal.

`POST /portal/keys`

Cria API key para o owner autenticado.

`POST /portal/keys/{keyId}/rotate`

Rotaciona API key do owner autenticado.

`POST /portal/keys/{keyId}/revoke`

Revoga API key do owner autenticado.

`GET /portal/usage/today`

Mostra uso agregado diário do owner autenticado.

`GET /portal/datasets`

Lista datasets visíveis no portal (`public/unlisted` + datasets do próprio owner).

`GET /portal/datasets/{name}/versions`

Lista versões de um dataset visível.

`GET /portal/datasets/{name}/versions/{version}/search`

Playground de busca textual para dataset/versão visível.

`GET /portal/datasets/{name}/versions/{version}/pages`

Playground de listagem de páginas para dataset/versão visível.

`POST /portal/exports`

Solicita export com controle por API key do owner (`keyId` + quotas/plano).

`GET /portal/exports`

Lista jobs de export visíveis no portal.

`GET /portal/exports/{exportId}`

Status de job de export visível no portal.

`GET /portal/admin/summary`

Resumo admin por sessão portal com RBAC (`global_admin` ou `tenant_admin`).

`GET /portal/admin/runs`

Runs visíveis para o escopo do admin logado (global ou tenant).

`GET /portal/admin/datasets/status`

Status de datasets filtrado por escopo RBAC.

`GET /portal/admin/queue/dead-letter`

DLQ visível por escopo do admin logado.

`GET /catalog/datasets`

Catálogo público (`visibility=public|unlisted`) com dataset cards.

`GET /catalog/datasets/{name}`

Detalhe público com versões, amostras e changelog.

## Formato de saída (`dataset.jsonl`)

```json
{"id":"...","url":"...","title":"...","chunk":"...","terms":["adas","acc"],"ts":"...","runId":"...","dataset":"...","datasetVersion":3}
```

O `CrawlResult` também inclui `runId`, `datasetName` e `datasetVersion` para auditoria/reprocessamento.

## Fase 2.1 Hardening

Metadata Postgres (run/page) é opcional e controlado por env vars:

```bash
CRAWLER_METADATA_ENABLED=true
CRAWLER_METADATA_JDBC_URL=jdbc:postgresql://localhost:5432/crawler
CRAWLER_METADATA_USERNAME=postgres
CRAWLER_METADATA_PASSWORD=postgres
CRAWLER_METADATA_FLYWAY_ENABLED=true
CRAWLER_METADATA_FLYWAY_VALIDATE_ON_MIGRATE=true
CRAWLER_METADATA_FLYWAY_BASELINE_ON_MIGRATE=true
CRAWLER_METADATA_AUTO_CREATE=false
```

Migrations Flyway:

- `db/migration/V1__init.sql`
- `db/migration/V2__crawl_page_quality_encoding_columns.sql`
- `db/migration/V3__crawl_run_control_columns.sql`
- `db/migration/V4__dataset_registry.sql`
- `db/migration/V5__dataset_content_and_policy.sql`
- `db/migration/V6__dataset_publish_and_diff.sql`
- `db/migration/V7__api_access_control.sql`
- `db/migration/V8__billing_and_plans.sql`
- `db/migration/V9__portal_auth_persistence.sql`
- `db/migration/V10__ops_queue_tenant_and_source_registry.sql`
- `db/migration/V11__job_queue_idempotency_and_recovery.sql`
- `db/migration/V12__job_queue_leasing_and_dead_letter.sql`
- `db/migration/V13__crawl_run_event_log.sql`
- `db/migration/V14__portal_rbac_compliance_snapshot_and_cost_controls.sql`

Auto-create de schema fica como fallback DEV (`crawler.metadata.auto-create=true`) e não é recomendado em produção.

Flyway safety (prod recomendado):

- `crawler.metadata.flyway.validate-on-migrate=true`
- `crawler.metadata.flyway.baseline-on-migrate=true`

Tabelas versionadas:

- `dataset_version_counter`
- `crawl_run`
- `crawl_page`

Controle operacional em `crawl_run`:

- `pause_requested_at`
- `cancel_requested_at`
- `stopped_at`

Dataset registry:

- `dataset`
- `dataset_version`
- `dataset_stats`
- `dataset_chunk`

Quality gate de publicação por versão:

- `dataset_version.publish_status` (`PUBLISHED`/`REJECTED`)
- `dataset_version.publish_reason`
- `dataset_version.published_at`
- `dataset_version.quality_gate_json`
- `dataset.latest_published_version`

Raw pages são gravadas em filesystem (MVP) por dataset/version:

```text
raw-pages/<dataset>/v0001/<sha256(url)>.html.gz
```

Snapshot/resume de frontier (MVP):

- estado salvo em `frontier-state.json.gz`
- inclui fila por prioridade, `bucketCounts` e estado de politeness por host
- para retomar, use `resumeCrawl=true`

Controle de run via API:

- `GET /runs/{runId}`
- `POST /runs/{runId}/pause`
- `POST /runs/{runId}/cancel`
- `POST /runs/{runId}/resume`

Semântica:

- `pause`: snapshot + flush + stop seguro (status `PAUSED`)
- `cancel`: stop por solicitação (status `CANCELLED`)
- `resume`: inicia novo worker usando `request_json` persistido com `resumeCrawl=true`

Compliance por fonte:

- `GET /compliance/sources` (admin)
- `GET /compliance/sources/{host}` (admin)
- `POST /compliance/sources` (admin)
- `POST /compliance/onboarding/preview` (admin, valida compliance + limites safe-prod)
- `GET /compliance/runs/{runId}/snapshots` (admin, prova versionada de policy/robots/ToS/terms por run)

Observação de compliance:

- quando `allowCrawl=true`, o cadastro exige `sourceAttribution`, `legalBasis` e (`sourceTermsUrl` ou `tosUrl`)
- `takedown_status` em `REQUESTED`/`ACTIVE` força `allowCrawl=false`

Job queue operacional:

- `POST /queue/crawl` (admin)
- `POST /queue/export` (admin)
- `GET /queue/jobs` (admin)
- `GET /queue/jobs/{jobId}` (admin)
- `POST /queue/jobs/{jobId}/cancel` (admin)
- `POST /queue/jobs/{jobId}/requeue` (admin, para `DEAD_LETTER`/`FAILED`)
- `GET /queue/dead-letter` (admin)
- `POST /queue/workers/run-once` (admin)
- `GET /queue/health` (admin)

Idempotência de fila:

- `jobKey` opcional em `POST /queue/crawl` e `POST /queue/export`
- se um job com o mesmo `jobType + jobKey` já estiver `QUEUED`, `RUNNING` ou `SUCCEEDED`, o enqueue retorna o job existente

Regra de cancelamento (best-effort):

- cancelamento é cooperativo: o worker interrompe em checkpoints
- para jobs já em execução, a interrupção ocorre por checkpoint e por timeout
- comportamento esperado: “cancelamento best-effort, interrompe em checkpoints e no máximo em N segundos por timeout”

Leasing + dead-letter:

- claim usa lease (`locked_until`) com renew via heartbeat
- jobs sem heartbeat/lease válido são recuperados automaticamente (requeue/fail conforme tentativas)
- falhas terminais vão para `DEAD_LETTER` e são auditadas em `job_dead_letter`
- reprocessamento manual: `POST /queue/jobs/{jobId}/requeue`
- ajuste de lease: `CRAWLER_JOB_QUEUE_LEASE_SECONDS` (default `30`)
- limite de concorrência por tenant na fila: `CRAWLER_JOB_QUEUE_MAX_RUNNING_PER_TENANT` (safe-prod default `1`)

`crawl_page` agora guarda também:

- `quality_score`, `reason_skipped`
- `original_bytes_sha`, `decoded_text_sha`, `detected_charset`, `decode_fallback_used`, `response_bytes`

Profile seguro de produção:

```bash
SPRING_PROFILES_ACTIVE=safe-prod
```

Configuração de export (local + S3/MinIO opcional):

```bash
CRAWLER_EXPORT_WORKERS=2
CRAWLER_EXPORT_DIR=exports
CRAWLER_EXPORT_PRESIGN_TTL_SECONDS=3600
CRAWLER_EXPORT_SIGNING_SECRET=troque-esse-segredo

CRAWLER_EXPORT_S3_ENABLED=false
CRAWLER_EXPORT_S3_ENDPOINT=http://localhost:9000
CRAWLER_EXPORT_S3_REGION=us-east-1
CRAWLER_EXPORT_S3_BUCKET=crawler-datasets
CRAWLER_EXPORT_S3_ACCESS_KEY=minioadmin
CRAWLER_EXPORT_S3_SECRET_KEY=minioadmin
CRAWLER_EXPORT_S3_PATH_STYLE=true
```

Configuração de access control (Fase 8):

```bash
CRAWLER_ACCESS_CONTROL_ENABLED=true
CRAWLER_ACCESS_CONTROL_ADMIN_TOKEN=troque-esse-token-admin
CRAWLER_ACCESS_CONTROL_KEY_HEADER=X-API-Key
CRAWLER_ACCESS_CONTROL_KEY_QUERY_PARAM=apiKey
```

Quando habilitado, endpoints de consulta (`/datasets/**`, `/exports/**`) exigem API key e aplicam:

- rate limit por `apiKey + IP` (`requests_per_minute` + `burst_capacity`)
- quotas diárias por key (`daily_request_quota`, `daily_search_quota`, `daily_export_quota`)
- quota diária de tráfego (`bytes_out_per_day`)
- bloqueio de export por plano (`export_allowed`)
- controle de limite por request (`max_results_per_request`)
- limite de concorrência por key (`concurrent_requests`)
- tracking de uso em `api_usage_daily` (requests/bytes/exports)

Configuração de billing (Fase 11):

```bash
CRAWLER_BILLING_ENABLED=true
CRAWLER_BILLING_PROVIDER=stripe
CRAWLER_BILLING_DEFAULT_GRACE_DAYS=3
CRAWLER_BILLING_AUTO_PROVISION_ENABLED=true
CRAWLER_BILLING_MOCK_BASE_URL=http://localhost:8080

CRAWLER_BILLING_STRIPE_API_BASE_URL=https://api.stripe.com
CRAWLER_BILLING_STRIPE_SECRET_KEY=sk_live_or_test
CRAWLER_BILLING_STRIPE_WEBHOOK_SECRET=whsec_xxx
```

Configuração do portal self-service:

```bash
CRAWLER_PORTAL_ENABLED=true
CRAWLER_PORTAL_MAGIC_LINK_TTL_SECONDS=900
CRAWLER_PORTAL_SESSION_TTL_SECONDS=86400
CRAWLER_PORTAL_MAGIC_LINK_BASE_URL=http://localhost:8080/portal
CRAWLER_PORTAL_DEV_RETURN_MAGIC_LINK=true
CRAWLER_PORTAL_GLOBAL_ADMIN_EMAILS=admin@empresa.com

CRAWLER_PORTAL_CLEANUP_CRON="0 15 3 * * *"
CRAWLER_PORTAL_CLEANUP_RETENTION_DAYS=7

CRAWLER_PORTAL_RATE_WINDOW_SECONDS=600
CRAWLER_PORTAL_RATE_REQUEST_LINK_MAX_PER_IP=10
CRAWLER_PORTAL_RATE_REQUEST_LINK_MAX_PER_EMAIL=5
CRAWLER_PORTAL_RATE_CONSUME_MAX_PER_IP=20
CRAWLER_PORTAL_RATE_CONSUME_MAX_PER_EMAIL=10

CRAWLER_PORTAL_EMAIL_ENABLED=false
CRAWLER_PORTAL_EMAIL_PROVIDER=resend
CRAWLER_PORTAL_EMAIL_FROM=noreply@example.com
CRAWLER_PORTAL_EMAIL_SUBJECT="Your magic link"
CRAWLER_PORTAL_EMAIL_RESEND_API_KEY=
CRAWLER_PORTAL_EMAIL_SENDGRID_API_KEY=
```

Controles adicionais de custo/operação:

```bash
CRAWLER_JOB_QUEUE_MAX_QUEUED_PER_TENANT=200
CRAWLER_JOB_QUEUE_MAX_QUEUED_PER_DATASET=100
CRAWLER_CATALOG_CACHE_TTL_SECONDS=60
CRAWLER_COMPLIANCE_SNAPSHOT_FETCH_TIMEOUT_MS=6000
SERVER_COMPRESSION_ENABLED=true
```

Configuração do módulo de normalização:

```bash
NORMALIZATION_ENABLED=true
NORMALIZATION_PERSIST_RUNS=true
NORMALIZATION_PROFILE=autoparts
NORMALIZATION_EXTRACTORS=dom,regex,llm_optional
NORMALIZATION_DEDUPE_SCOPE=run
NORMALIZATION_CODE_VERSION=unknown
NORMALIZATION_LLM_ENABLED=false
NORMALIZATION_LLM_TIMEOUT_MS=4000
NORMALIZATION_LLM_MAX_CALLS_PER_MINUTE=30
NORMALIZATION_LLM_BUDGET_PER_MINUTE=50
NORMALIZATION_ARTIFACT_STORE_ENABLED=true
NORMALIZATION_ARTIFACT_STORE_DIR=normalization-artifacts
NORMALIZATION_ARTIFACT_STORE_COMPRESS=true
NORMALIZATION_QUALITY_GATE_ENABLED=true
NORMALIZATION_QUALITY_GATE_MIN_ENTITIES=5
NORMALIZATION_QUALITY_GATE_MIN_AVERAGE_CONFIDENCE=0.55
NORMALIZATION_QUALITY_GATE_MAX_REJECTED_RATE=0.40
NORMALIZATION_QUALITY_GATE_MAX_DUPLICATE_RATE=0.90
NORMALIZATION_QUALITY_GATE_REQUIRED_ENTITY_TYPES=part
```

Exemplo equivalente em YAML:

```yaml
normalization:
  persistRuns: true
  profile: autoparts
  extractors: [dom, regex, llm_optional]
  dedupeScope: run
  artifactStore:
    enabled: true
    dir: normalization-artifacts
    compress: true
  qualityGate:
    enabled: true
    minEntities: 5
    minAverageConfidence: 0.55
    maxRejectedRate: 0.40
    maxDuplicateRate: 0.90
    requiredEntityTypes: [part]
  llm:
    enabled: false
    timeoutMs: 4000
    maxCallsPerMinute: 30
    budgetPerMinute: 50
```

Persistência de autenticação portal (sem token/sessão em claro no banco):

- `portal_magic_link` (`token_hash`, `email`, `expires_at`, `consumed_at`, `ip`, `user_agent`)
- `portal_session` (`session_hash`, `csrf_hash`, `user_id`, `expires_at`, `last_seen_at`, `revoked_at`)
- `portal_auth_attempt` (rate-limit/lockout por `ip` e `email`)

Entitlement aplicado em runtime:

- `api_key` vinculada a `customer_id` e `plan_id`
- limites do plano: requests/searches/exports por dia, `max_results_per_request`, `bytes_out_per_day`, `concurrent_requests`
- assinatura com período mensal (`current_period_start`/`current_period_end`) e `grace_until`
- upgrade/downgrade imediato (`applyNow=true`) ou próximo ciclo (`applyNow=false`)

Pricing page:

- `GET /pricing.html`
- `GET /portal` (UI self-service)
- `GET /portal/index.html` (fallback direto)
- `GET /catalog` (catálogo público)
- `GET /catalog/index.html` (fallback direto)
- Documento de planos: `docs/pricing-plans.md`
- Snippets de onboarding: `docs/api-snippets.md`

OpenAPI / Swagger:

- Spec JSON: `GET /v3/api-docs`
- UI: `GET /swagger-ui/index.html`

Health checks reais (Actuator):

- `GET /actuator/health`
- componentes custom:
  - `crawlerDb` (ping SQL)
  - `crawlerStorage` (writable raw/export storage)
  - `crawlerExportWorker` (estado de worker/queue de export)
  - `crawlerJobQueueWorker` (inclui `deadLetter`)

Dashboard admin ops:

- UI: `GET /admin`
- API:
  - `GET /admin/ops/summary`
  - `GET /admin/ops/datasets/status`
  - `GET /admin/ops/datasets/{name}/status`
  - `GET /admin/ops/runs`
  - `GET /admin/ops/runs/{runId}/events`
  - `GET /admin/ops/queue/dead-letter`
- Portal RBAC API (cookie de sessão):
  - `GET /portal/admin/summary`
  - `GET /portal/admin/runs`
  - `GET /portal/admin/datasets/status`
  - `GET /portal/admin/queue/dead-letter`
  - roles: `global_admin` (escopo total), `tenant_admin` (escopo tenant), `tenant_user` (sem acesso admin)

Run logs por execução:

- persistidos em `crawl_run_event` (eventos de lifecycle, pause/cancel/resume e finalização)

## Observabilidade

O endpoint agora retorna `stats` no `CrawlResult` com contadores de progresso (`enqueued`, `dequeued`, `fetchedOk`, `fetchedFail`, `skipped*`, `chunksWritten`, `status200/status403/...`).

Durante o crawl, logs de progresso são emitidos a cada `progressLogEvery` páginas dequeued:

```text
progress: fetched=... ok=... fail=... chunks=... queue=... uniqueVisited=...
```

Métricas Prometheus:

- Endpoint: `GET /actuator/prometheus`
- Exemplos:
  - `crawler.fetch.ok.total`, `crawler.fetch.fail.total`
  - `crawler.fetch.latency`, `crawler.extract.latency`, `crawler.export.latency`
  - `crawler.fetch.host.latency`, `crawler.fetch.host.status.total` (inclui 403/429 por host)
  - `crawler.job-queue.enqueued.total`, `crawler.job-queue.succeeded.total`, `crawler.job-queue.failed.total`
  - `portal.auth.request_link.success.total`, `portal.auth.consume.success.total`, `portal.auth.consume.rate_limited.total`
  - `crawler.frontier.queue.depth`, `crawler.duplicate.ratio`

Logs estruturados/correlação:

- Header `X-Request-Id` é aceito e retornado em toda resposta (se ausente, o servidor gera um UUID).
- Logs HTTP são emitidos em JSON com `requestId`, `path`, `status`, `durationMs`, `runId` e `apiKeyId` (quando disponível).
- MDC inclui `requestId`, `runId`, `apiKeyId` para logs de aplicação.

CI com Testcontainers:

- Workflow: `.github/workflows/ci.yml`
- Executa `mvn test` (unit + integração com Postgres container quando Docker está disponível).

Alertas Prometheus (base):

- Regras: `ops/prometheus-alerts.yml`
- Cobre login abuse/rate-limit, falha de export, 403/429 por host, latência de fetch, dead-letter e lease-lost da fila.

## Guardrails e backup

Timeouts fortes de fetch (request-level):

- `fetchConnectTimeoutMs` (default `4000`)
- `fetchRequestTimeoutMs` (default `8000`)
- `fetchReadTimeoutMs` (default `8000`)

No profile `safe-prod`, guardrails conservadores são aplicados automaticamente no `CrawlRequest`:

- `maxPages`
- `maxPagesPerHost`
- `maxBytesPerHost`
- `maxDepthPerHost`
- `delayMs`
- `maxRetries`
- `maxRuntimeSeconds`
- força `sameHostOnly=true`
- força `retryOnForbidden=false`

Backups operacionais (PowerShell):

- Postgres: `ops/backup-postgres.ps1`
- Raw/exports: `ops/backup-storage.ps1`
- Full backup: `ops/backup-all.ps1`

Exemplo (Windows):

```powershell
.\ops\backup-all.ps1
```

Deploy padrão:

```powershell
docker compose up -d --build
```

Serviços:

- API: `http://localhost:8080`
- Worker: `http://localhost:8081`
- Prometheus: `http://localhost:9090`
- Grafana: `http://localhost:3000`

Helm chart mínimo:

- `deploy/helm/autocrawler`
- instalação:

```bash
helm upgrade --install autocrawler ./deploy/helm/autocrawler \
  --set image.repository=your-repo/autocrawler \
  --set image.tag=latest
```

Guia rápido de deploy: `docs/deploy.md`
