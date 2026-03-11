# catalog-consumer

Consumer independente (Java 17 + Spring Boot + Maven) para ler JSONL do AutoCrawlerDatasetGenerator e construir catálogo canônico de autopeças com dedupe/merge/enrichment, quality gate e API.

## Stack
- Java 17
- Spring Boot 3.3.5
- PostgreSQL
- Flyway
- Docker Compose
- Testcontainers (integração)

## Estrutura principal
- `src/main/java/com/autocrawler/catalogconsumer/domain/entity`: entidades JPA
- `src/main/java/com/autocrawler/catalogconsumer/service`: ingestão, merge, gates, export
- `src/main/java/com/autocrawler/catalogconsumer/api`: API REST
- `src/main/resources/db/migration`: migrations Flyway
- `src/main/resources/templates/index.html`: UI mínima

## Subir local (PowerShell)
```powershell
cd "C:\Users\ivanf\Cursor projects\AutoCrawlerDatasetGenerator\catalog-consumer"
docker compose up -d postgres
.\mvnw.cmd clean test
.\mvnw.cmd spring-boot:run
```

Aplicação: `http://localhost:8082`

## Rodar import via API
```powershell
$body = @{
  inputPath = "C:\Users\ivanf\Cursor projects\AutoCrawlerDatasetGenerator\datasets\small-autoparts-catalog-v0005.discover.jsonl"
  datasetName = "small-autoparts-catalog"
  datasetVersion = 5
  mode = "DISCOVER"
  persistRawRecords = $true
  target = "marketplace-ml"
  sampleLimit = 0
} | ConvertTo-Json

$run = Invoke-RestMethod -Method Post -Uri "http://localhost:8082/api/import" -ContentType "application/json" -Body $body
$run

Start-Sleep -Seconds 4
Invoke-RestMethod -Method Get -Uri "http://localhost:8082/api/import/runs"
Invoke-RestMethod -Method Get -Uri "http://localhost:8082/api/metrics/latest"
```

## Rodar import via CLI síncrona
```powershell
.\mvnw.cmd -q -DskipTests exec:java `
 "-Dexec.mainClass=com.autocrawler.catalogconsumer.cli.ImportDatasetCli" `
 "-Dexec.args=--input=C:\Users\ivanf\Cursor projects\AutoCrawlerDatasetGenerator\datasets\small-autoparts-catalog-v0005.discover.jsonl --datasetName=small-autoparts-catalog --version=5 --mode=DISCOVER --target=marketplace-ml --sampleLimit=0"
```

### Demo local sem Postgres (profile `h2`)
```powershell
.\mvnw.cmd -q -DskipTests -Dexec.mainClass=com.autocrawler.catalogconsumer.cli.ImportDatasetCli `
 "-Dexec.args=--spring.profiles.active=h2 --spring.datasource.url=jdbc:h2:mem:catalogdemo;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1 --input=..\datasets\small-autoparts-catalog-v0005.discover.jsonl --datasetName=small-autoparts-catalog --version=5 --mode=DISCOVER --target=marketplace-ml --sampleLimit=0" `
 exec:java
```

## Testes
- Unitários (default): `.\mvnw.cmd test`
- Integração com Postgres/Testcontainers (opt-in):
```powershell
$env:RUN_CATALOG_INTEGRATION="true"
.\mvnw.cmd test
```

## Endpoints
- `POST /api/import` inicia import/build assíncrono
- `GET /api/import/runs` últimas runs
- `GET /api/import/runs/{id}` detalhe da run
- `GET /api/parts?query=...&limit=...` busca simples
- `GET /api/parts/{id}` detalhe da peça canônica
- `GET /api/parts/{id}/evidence` evidências por atributo
- `GET /api/metrics/latest` métricas do último gate

## Quality gate `marketplace-ml`
Critério por part:
- `passes` se `(dimensions completas AND código útil)` **ou** evidência cruzada alta.

Métricas persistidas:
- `completeDimensionsRate`
- `usefulCodeRate`
- `productReadyRate`
- `topReasons` com amostras de rejeição (`dimension_missing`, `no_useful_code`, `insufficient_cross_evidence`)

## Export
Saídas por versão e modo:
- `all`: catálogo completo canônico
- `ready.marketplace-ml`: apenas itens que passaram no gate

Pasta padrão:
- `exports/catalog-consumer/{datasetName}/v{version}/`

## Observabilidade
- Actuator: `http://localhost:8082/actuator/health`
- Métricas: `http://localhost:8082/actuator/metrics`

## Resultado esperado com sample small-autoparts
Ao importar `small-autoparts-catalog-v0005.discover.jsonl`:
- `rowsOutAll > 0`
- `rowsOutReady > 0` (dependendo da qualidade dos sinais de dimensão/código)
- relatório da run em `import_run.report_json` com contagens e motivos de reprovação do gate.
