# Wear Remote Phone — controle o celular pelo Galaxy Watch

> Antes chamado Pulso Remote e WearPhone. O `applicationId` e os ids internos continuam `wearphone`, para a
> atualização automática e o pareamento de quem já usa não quebrarem.

Dois apps com o mesmo `applicationId` (`com.gusdslara.wearphone`) e a mesma chave de assinatura (exigência do Wear Data Layer):

| Módulo | Onde roda | O que faz |
|--------|-----------|-----------|
| `wear` | Galaxy Watch (Wear OS) | Mostra a tela do celular, encaminha toques/arrastos, zoom por pinça ou bezel, tela cheia no círculo, escrita com teclado e voz, launcher de apps, teclado de PIN e ações |
| `phone` | Celular Android | "Ponte": um **serviço de acessibilidade** que captura a tela, executa os comandos e mantém a ponte com o relay E2EE |
| `core` | os dois | Protocolo, framing, cliente WebSocket RFC 6455, handshake HMAC e criptografia AES‑256‑GCM |
| `relay` | Servidor / VPS (opcional) | Relay WebSocket zero-knowledge em Node.js 24+ para acesso remoto fora do Wi‑Fi |

## Instalar (uma vez)

Baixe `wear-remote-phone-<versão>.apk` e `wear-remote-phone-watch-<versão>.apk` na página de
[Releases](https://github.com/gusdslara/wear-remote-phone/releases) (ou em [apps.gustavolara.pro](https://apps.gustavolara.pro)), ou compile:

```bash
./gradlew assembleRelease          # Windows: gradlew.bat assembleRelease
adb -s <CELULAR> install -r phone/build/outputs/apk/release/phone-release.apk
adb -s <RELOGIO> install -r wear/build/outputs/apk/release/wear-release.apk
```

No celular: abra **Wear Remote Phone** e toque em **Ativar em Acessibilidade**. Isso abre Acessibilidade › Apps instalados › Wear Remote Phone.
Instalando por `adb` não aparece "configuração restrita". Por arquivo APK pode aparecer; nesse caso use Info do app › menu de três pontos › Permitir configurações restritas.

Pronto. No relógio, abra **Wear Remote Phone**: ele conecta sozinho (modo **Automático** por padrão).

## Conexão

- **Automático** (padrão):
  - Se o celular estiver próximo via Bluetooth: tenta **Wi‑Fi LAN** (timeout curto de 3 s) → **Bluetooth** → **Remoto (relay E2EE)**.
  - Se o celular estiver longe (sem nó próximo): tenta **Wi‑Fi LAN** → vai direto para **Remoto (relay E2EE)**.
- **Wi‑Fi LAN**: TCP direto na porta `47800`. O celular publica IP, porta e um segredo de 256 bits pelo Data Layer. Usa handshake HMAC mútuo e AES‑256‑GCM em cada pacote.
- **Bluetooth**: canal do Wear Data Layer (`ChannelClient`). Funciona quando o relógio está pareado por perto, com criptografia do próprio Wear OS.
- **Remoto**: conexão pela internet (LTE do relógio ou qualquer Wi‑Fi) usando WebSocket + criptografia ponta a ponta (veja abaixo).

Troque em Ações › Ajustes no relógio.

## Acesso remoto fora da LAN (Relay E2EE)

Quando o relógio está longe do celular (por exemplo, o relógio no Wi‑Fi do trabalho ou LTE e o celular em casa no 4G/Wi‑Fi), o **Wear Remote Phone** usa um relay WebSocket zero-knowledge:

- **Criptografia ponta a ponta (E2EE)**: o segredo de 256 bits gerado no celular é enviado ao relógio via Data Layer e salvo em cache local (`WearPrefs`) no primeiro pareamento perto do celular — assim o relógio continua conectando mesmo completamente longe do alcance Bluetooth.
- **Sala anônima**: o identificador da sala (`room`) é derivado com `SHA-256("wearphone-room:" || secret)` — o relay nunca vê o segredo nem a chave de sessão.
- **Autenticação e sigilo**: mesmo sobre `ws://` ou por um servidor compartilhado, todo o tráfego passa pelo handshake mútuo HMAC-SHA256 (`Handshake`) e pacotes cifrados em AES‑256‑GCM (`SecureLink`).
- **Desconectar o relógio**: no celular, **Desconectar relógio**; no relógio, Ajustes › **Desconectar**. O celular troca a chave, derruba as conexões e recusa Wi‑Fi, Bluetooth e relay até alguém tocar em **Permitir de novo** nele. Pelo relógio sem conexão, só a chave do relógio é apagada: desconecte também no celular.
- **Configuração no celular**: em **Acesso de longe**, você pode ligar/desligar o relay. Em **Avançado**, usar o padrão (`wss://projetos.gustavolara.pro/wearphone/ws`) ou informar a URL e o token opcional da sua própria instância.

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

### Ver

| Modo | O que mostra |
|------|--------------|
| **Tela inteira** | O celular todo, cabendo dentro do círculo |
| **Preencher** | O círculo do relógio todo ocupado pela tela do celular. O zoom é calculado pelo formato de cada um, e dá para arrastar até os quatro cantos |
| **Zoom livre** | Qualquer ampliação até 9×, com minimapa e nível de zoom enquanto a imagem se move |

O botão no canto inferior esquerdo (superior direito, com zoom) alterna entre Tela inteira e Preencher. Com zoom, os botões
somem 3 s depois do último uso; toque na alça da borda de baixo para trazê-los de volta, junto com os de mais e menos. O
modo escolhido fica salvo.

### Usar

| Gesto | Efeito |
|-------|--------|
| Toque | toque no celular |
| Tocar e segurar | toque longo |
| Arrastar, na tela inteira | rola o celular |
| Arrastar, com zoom | move a imagem. O botão no canto inferior esquerdo troca para rolar o celular |
| **Pinça** | zoom em volta dos dedos. Dois dedos também movem a imagem e nunca viram toque no celular |
| **Girar o bezel ou a coroa** | zoom. Sem bezel, toque na alça de baixo e use os botões de mais e menos |
| Arrastar da borda esquerda para dentro | Voltar no celular |
| Arrastar de baixo para cima | menu de ações |

Com o celular bloqueado aparece só o botão **Desbloquear**. Desbloqueado e com um campo de texto em foco, o botão
**Escrever**. Depois de uma queda de conexão, o toque só volta a valer quando chega uma imagem nova.

O menu traz Voltar, Início, Apps e Escrever na primeira tela. Rolando: Recentes, Notificações, Atalhos rápidos, modos de
visualização, Bloquear, volume, captura de tela, modo fluido, menu de energia e Ajustes.

### Escrever

A tela **Escrever** mostra o texto que já está no campo do celular, com o cursor.

- **Teclado** abre o teclado do relógio com o texto atual, para corrigir em vez de redigitar.
- **Ditar** usa o reconhecimento de voz do relógio. Sem ele, abre a entrada de texto do sistema.
- **Apagar** tira um caractere; segurando, apaga palavras.
- Toque no texto ou gire o bezel para mover o cursor. O que você digita ou dita entra ali.
- Rolando: Concluir, Espaço, Apagar palavra, Limpar (com desfazer por 5 s), Enter e respostas rápidas.

O teclado e o ditado ficam presos ao campo em que abriram. Se o foco for para outro campo, nada é escrito nele: o teclado
fecha com um aviso e o texto fica guardado para inserir onde você quiser (senha não fica guardada). O mesmo vale se o campo
recusar a edição.

**Campos de senha**: o celular nunca manda o conteúdo como texto nem o registra em log. O relógio mostra só "Campo protegido", e o que
você digitar substitui tudo. Tocar em "mostrar senha" no celular não muda isso: o campo segue protegido enquanto a janela existir.
Dois limites: a imagem espelhada mostra o que a tela do celular mostra, inclusive uma senha revelada; e uma página web que troca o
campo e os elementos ao lado dele ao revelar a senha, sem rótulo de senha, pode escapar dessa proteção.

**PIN**: ao abrir o teclado, o celular já acorda e mostra a tela de PIN. Os dígitos são clicados nos botões do teclado de bloqueio via acessibilidade (há fallback para campo de senha). Se algum dígito não puder ser clicado, nada é confirmado. O PIN nunca é salvo.

## Captura de tela

- **Leve (padrão)**: `AccessibilityService.takeScreenshot`, até 3 quadros por segundo; cai para 1 com a tela parada. Não pede permissão e funciona na tela de bloqueio.
- **Fluido (opcional)**: MediaProjection, cerca de 10 quadros por segundo. Pede "Iniciar gravação" no celular a cada uso, e o Android 15+ desliga ao bloquear. O app volta sozinho para o modo leve.

O relógio pede só a região visível, já no tamanho do relógio (fluxo: 1 pedido em andamento). Assim, zoom não custa banda extra. Enquanto o quadro novo não chega, o zoom é aplicado localmente.

## Limitações conhecidas

- Telas marcadas como seguras (apps de banco, conteúdo DRM) não podem ser capturadas. No Android 14 ou mais novo o relógio avisa; antes do Android 14 o sistema não informa isso, e a imagem aparece só preta, sem aviso. Se houver um campo em foco, dá para escrever nele mesmo assim.
- O `targetSdk` do app do celular é 33, para que `ACQUIRE_CAUSES_WAKEUP` acorde a tela sem permissão especial. Para sideload isso é suficiente.
- Os dois apps precisam ser assinados com a mesma chave. A de release fica fora do repositório: crie um `keystore.properties`
  na raiz (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); sem ele o build usa a chave debug da máquina, e aí
  phone e wear só conversam se os dois vierem da mesma máquina. Quem tinha uma cópia antiga assinada com outra chave
  precisa desinstalar uma vez antes de instalar a release.

## Compatibilidade entre versões

Relógio e celular atualizam separadamente. Cada lado anuncia o que sabe fazer ao conectar e ignora mensagens que não
conhece, então uma versão nova conversa com a 2.0.1. Só a edição de texto depende dos dois lados atualizados: com um celular
2.0.1, a tela Escrever insere texto, mas não mostra o que já está no campo.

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
