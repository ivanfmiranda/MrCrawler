# Deploy Copy-Paste

## Docker Compose (local/prod-like)

```powershell
docker compose up -d --build
```

Services:

- API: `http://localhost:8080`
- Worker: `http://localhost:8081`
- Prometheus: `http://localhost:9090`
- Grafana: `http://localhost:3000`

## Build image

```powershell
docker build -t autocrawler:latest .
```

## Helm (Kubernetes)

```bash
helm upgrade --install autocrawler ./deploy/helm/autocrawler \
  --set image.repository=your-registry/autocrawler \
  --set image.tag=latest \
  --set env.adminToken=change-me-admin-token \
  --set env.jdbcUrl=jdbc:postgresql://postgres:5432/crawler \
  --set env.jdbcUser=crawler \
  --set env.jdbcPassword=crawler
```

## Post-deploy checks

```bash
curl -s http://localhost:8080/actuator/health
curl -s -H "X-Admin-Token: change-me-admin-token" http://localhost:8080/admin/ops/summary
```
