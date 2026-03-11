# API Snippets

## 1) Create API Key (admin flow)

```bash
curl -X POST "http://localhost:8080/apikeys" \
  -H "Content-Type: application/json" \
  -H "X-Admin-Token: ${ADMIN_TOKEN}" \
  -d '{
    "owner": "team@example.com",
    "name": "main",
    "plan": "pro"
  }'
```

## 2) Search Dataset

```bash
curl "http://localhost:8080/datasets/phones/latest/search?q=snapdragon&limit=10" \
  -H "X-API-Key: ${API_KEY}"
```

## 3) Request Export

```bash
curl "http://localhost:8080/datasets/phones/versions/12/export?format=parquet" \
  -H "X-API-Key: ${API_KEY}"
```

## Portal Self-Service (cookie + CSRF)

1. `POST /portal/auth/request-link` com email.
2. `POST /portal/auth/consume` com token (retorna cookie de sessão + `csrfToken` no JSON).
3. Envie `X-CSRF-Token: <csrfToken>` em qualquer `POST /portal/**` autenticado.

## Java (HttpClient)

```java
HttpRequest request = HttpRequest.newBuilder()
    .uri(URI.create("http://localhost:8080/datasets/phones/latest/search?q=snapdragon&limit=10"))
    .header("X-API-Key", apiKey)
    .GET()
    .build();

HttpResponse<String> response = HttpClient.newHttpClient()
    .send(request, HttpResponse.BodyHandlers.ofString());
System.out.println(response.body());
```

## Node.js (fetch)

```javascript
const res = await fetch(
  "http://localhost:8080/datasets/phones/latest/search?q=snapdragon&limit=10",
  { headers: { "X-API-Key": process.env.API_KEY } }
);
console.log(await res.json());
```

## Python (requests)

```python
import os
import requests

resp = requests.get(
    "http://localhost:8080/datasets/phones/latest/search",
    params={"q": "snapdragon", "limit": 10},
    headers={"X-API-Key": os.environ["API_KEY"]},
    timeout=30,
)
print(resp.json())
```
