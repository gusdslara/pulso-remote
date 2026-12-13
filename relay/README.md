# Pulso Relay (WearPhone WebSocket)

Relay WebSocket **zero-knowledge** para o modo **WearPhone** do Pulso. Toda a criptografia (handshake HMAC mútuo + AES-256-GCM ponta a ponta) acontece entre o celular e o relógio; o servidor apenas encaminha pacotes binários opacos por sala (`/wearphone/ws`) sem conseguir ler o conteúdo.

- Sem dependências externas (Node.js 24+ puro)
- Endpoint de saúde: `GET /health`
- Endpoint WebSocket: `GET /wearphone/ws?role=phone|watch&room=<64-hex>`

## 1. Rodar direto com Node 24

```bash
node server.ts
```

Variáveis de ambiente suportadas:

| Variável | Padrão | Descrição |
|----------|--------|-----------|
| `PORT` | `8787` | Porta HTTP/WebSocket |
| `BIND` | `0.0.0.0` | Interface de escuta |
| `WEARPHONE_MAX_ROOMS` | `64` | Limite simultâneo de salas |
| `WEARPHONE_TOKEN_HASH` | *(vazio)* | Opcional: SHA-256 hex (64 chars) de um token secreto |

Para gerar um token opcional e seu hash SHA-256:

```bash
node -e "const c=require('node:crypto'); const t=c.randomBytes(32).toString('base64url'); console.log({token:t, hash:c.createHash('sha256').update(t).digest('hex')})"
```

## 2. Rodar com Docker Compose

```bash
docker compose up -d --build
```

Com token opcional:

```bash
WEARPHONE_TOKEN_HASH="<sha256-hex>" docker compose up -d --build
```

## 3. Como usar no Pulso

- **IP público direto** (útil em testes ou sem domínio — os dados continuam protegidos pela camada E2EE interna):
  ```
  ws://SEU_IP:8787/wearphone/ws
  ```
- **Domínio próprio com TLS** (recomendado em produção; veja o exemplo em [`Caddyfile`](Caddyfile)):
  ```
  wss://seu-dominio/wearphone/ws
  ```
