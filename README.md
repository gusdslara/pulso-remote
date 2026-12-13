# WearPhone — controle o celular pelo Galaxy Watch

Dois apps com o mesmo `applicationId` (`com.gusdslara.wearphone`) e a mesma chave de assinatura (exigência do Wear Data Layer):

| Módulo | Onde roda | O que faz |
|--------|-----------|-----------|
| `wear` | Galaxy Watch (Wear OS) | Mostra a tela do celular, encaminha toques/arrastos, zoom no bezel com minimapa, launcher de apps, teclado de PIN e ações |
| `phone` | Celular Android | "Ponte": um **serviço de acessibilidade** que captura a tela, executa os comandos e mantém a ponte com o relay E2EE |
| `core` | os dois | Protocolo, framing, cliente WebSocket RFC 6455, handshake HMAC e criptografia AES‑256‑GCM |
| `relay` | Servidor / VPS (opcional) | Relay WebSocket zero-knowledge em Node.js 24+ para acesso remoto fora do Wi‑Fi |

## Instalar (uma vez)

Baixe `wearphone-phone-<versão>.apk` e `wearphone-wear-<versão>.apk` na página de
[Releases](https://github.com/gusdslara/pulso-remote/releases) (ou em [apps.gustavolara.pro](https://apps.gustavolara.pro)), ou compile:

```bash
./gradlew assembleRelease          # Windows: gradlew.bat assembleRelease
adb -s <CELULAR> install -r phone/build/outputs/apk/release/phone-release.apk
adb -s <RELOGIO> install -r wear/build/outputs/apk/release/wear-release.apk
```

No celular: abra **WearPhone** e toque em **Ativar**. Isso abre Acessibilidade › Apps instalados › WearPhone.
Instalando por `adb` não aparece "configuração restrita". Por arquivo APK pode aparecer; nesse caso use Info do app › ⋮ › Permitir configurações restritas.

Pronto. No relógio, abra **WearPhone**: ele conecta sozinho (modo **Automático** por padrão).

## Conexão

- **Automático** (padrão):
  - Se o celular estiver próximo via Bluetooth: tenta **Wi‑Fi LAN** (timeout curto de 3 s) → **Bluetooth** → **Remoto (relay E2EE)**.
  - Se o celular estiver longe (sem nó próximo): tenta **Wi‑Fi LAN** → vai direto para **Remoto (relay E2EE)**.
- **Wi‑Fi LAN**: TCP direto na porta `47800`. O celular publica IP, porta e um segredo de 256 bits pelo Data Layer. Usa handshake HMAC mútuo e AES‑256‑GCM em cada pacote.
- **Bluetooth**: canal do Wear Data Layer (`ChannelClient`). Funciona quando o relógio está pareado por perto, com criptografia do próprio Wear OS.
- **Remoto**: conexão pela internet (LTE do relógio ou qualquer Wi‑Fi) usando WebSocket + criptografia ponta a ponta (veja abaixo).

Troque em Ações › Ajustes no relógio.

## Acesso remoto fora da LAN (Relay E2EE)

Quando o relógio está longe do celular (por exemplo, o relógio no Wi‑Fi do trabalho ou LTE e o celular em casa no 4G/Wi‑Fi), o **WearPhone** usa um relay WebSocket zero-knowledge:

- **Criptografia ponta a ponta (E2EE)**: o segredo de 256 bits gerado no celular é enviado ao relógio via Data Layer e salvo em cache local (`WearPrefs`) no primeiro pareamento perto do celular — assim o relógio continua conectando mesmo completamente longe do alcance Bluetooth.
- **Sala anônima**: o identificador da sala (`room`) é derivado com `SHA-256("wearphone-room:" || secret)` — o relay nunca vê o segredo nem a chave de sessão.
- **Autenticação e sigilo**: mesmo sobre `ws://` ou por um servidor compartilhado, todo o tráfego passa pelo handshake mútuo HMAC-SHA256 (`Handshake`) e pacotes cifrados em AES‑256‑GCM (`SecureLink`).
- **Configuração no celular**: no passo **4. Acesso remoto (fora do Wi‑Fi)**, você pode ligar/desligar o relay, usar o padrão (`wss://projetos.gustavolara.pro/wearphone/ws`) ou informar a URL e o token opcional da sua própria instância.

### Self-hosting do relay

Você pode hospedar o relay por conta própria usando o diretório [`relay/`](relay/README.md) (Node.js 24+, Docker Compose + Caddy) ou habilitando o endpoint `/wearphone/ws` integrado no `project-otg`:

```bash
cd relay
docker compose up -d --build
```

Com token de acesso opcional (`WEARPHONE_TOKEN_HASH` = SHA-256 hex do token configurado no celular):

```bash
WEARPHONE_TOKEN_HASH="<sha256-hex>" docker compose up -d --build
```

Para mais detalhes (variáveis de ambiente, geração de token e `Caddyfile`), veja [`relay/README.md`](relay/README.md).

## Uso no relógio

| Gesto | Efeito |
|-------|--------|
| Toque | toque no celular (com o anel de feedback) |
| Tocar e segurar | toque longo |
| Arrastar | deslizar/rolar no celular (o rastro aparece na tela) |
| **Girar o bezel** | zoom (1× = tela inteira cabendo no círculo, até 9×, com minimapa acima de 1,25× e háptico nos limites) |
| Botão ✋/✥ (canto inferior esquerdo) | alterna **Tocar** ↔ **Mover** (no Mover, arrastar move a vista e tocar alterna zoom 3× / tela inteira) |
| Arrastar da borda esquerda → | Voltar |
| Arrastar de baixo ↑ | menu de ações |
| Botão ⊞ (canto inferior direito) | menu de ações |
| Botão 🔓 (aparece com o celular bloqueado) | teclado de PIN |

Menu de ações: **Apps** (lista e abre aplicativos instalados no celular), Voltar, Início, Recentes, Notificações, Atalhos rápidos, Digitar (teclado/voz do relógio), PIN, Acordar, Bloquear, Ver tudo, Zoom 3×, Modo fluido, Volume −/+, Enter, Print, Menu de energia, Ajustes.

**PIN**: ao abrir o teclado, o celular já acorda e mostra a tela de PIN. Os dígitos são clicados nos botões do teclado de bloqueio via acessibilidade (há fallback para toque pelas coordenadas e para campo de senha). O PIN nunca é salvo.

## Captura de tela

- **Leve (padrão)**: `AccessibilityService.takeScreenshot`, ~3 quadros/s. Não pede permissão e funciona na tela de bloqueio.
- **Fluido (opcional)**: MediaProjection, ~10 quadros/s. Pede "Iniciar gravação" no celular a cada uso, e o Android 15+ desliga ao bloquear. O app volta sozinho para o modo leve.

O relógio pede só a região visível, já no tamanho do relógio (fluxo: 1 pedido em andamento). Assim, zoom não custa banda extra. Enquanto o quadro novo não chega, o zoom é aplicado localmente.

## Limitações conhecidas

- Telas marcadas como seguras (apps de banco, conteúdo DRM) aparecem pretas: o Android não deixa capturar.
- O `targetSdk` do app do celular é 33, para que `ACQUIRE_CAUSES_WAKEUP` acorde a tela sem permissão especial. Para sideload isso é suficiente.
- Os dois apps precisam ser assinados com a mesma chave. A de release fica fora do repositório: crie um `keystore.properties`
  na raiz (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); sem ele o build usa a chave debug da máquina, e aí
  phone e wear só conversam se os dois vierem da mesma máquina. Quem tinha uma cópia antiga assinada com outra chave
  precisa desinstalar uma vez antes de instalar a release.

## Atualização automática

Os dois apps usam o módulo `gl-updater` (cópia de `apps-hub/android/gl-updater`): ao abrir, se houver versão nova em
[apps.gustavolara.pro](https://apps.gustavolara.pro), **perguntam** se você quer atualizar; aceitando, baixam e instalam
por cima, sem desinstalar e sem perder dados. Ids no hub: `wearphone` (celular, canal `android`) e
`wearphone-wear` (relógio, canal `wearos`).

```bash
../apps-hub/publish.py android wearphone phone/build/outputs/apk/release/phone-release.apk
../apps-hub/publish.py android wearphone-wear wear/build/outputs/apk/release/wear-release.apk --channel wearos
```

## Licença

GPL-3.0. Veja [LICENSE](LICENSE).
