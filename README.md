# Pulso — controle o celular pelo Galaxy Watch

Dois apps com o mesmo `applicationId` (`com.wearports.pulso`) e a mesma chave de assinatura (exigência do Wear Data Layer):

| Módulo  | Onde roda | O que faz |
|---------|-----------|-----------|
| `wear`  | Galaxy Watch 7 (Wear OS) | Mostra a tela do celular, encaminha toques/arrastos, zoom no bezel, teclado de PIN, ações |
| `phone` | Galaxy S23 | "Ponte": um **serviço de acessibilidade** que captura a tela e executa os comandos |
| `core`  | os dois | Protocolo, framing e criptografia do Wi‑Fi |

## Instalar (uma vez)

Baixe `pulso-remote-phone-<versão>.apk` e `pulso-remote-wear-<versão>.apk` na página de
[Releases](https://github.com/gusdslara/pulso-remote/releases) (ou em [apps.gustavolara.pro](https://apps.gustavolara.pro)), ou compile:

```bash
./gradlew assembleRelease          # Windows: gradlew.bat assembleRelease
adb -s <CELULAR> install -r phone/build/outputs/apk/release/phone-release.apk
adb -s <RELOGIO> install -r wear/build/outputs/apk/release/wear-release.apk
```

No celular: abra **Pulso** e toque em **Ativar**. Isso abre Acessibilidade › Apps instalados › Pulso.
Instalando por `adb` não aparece "configuração restrita". Por arquivo APK pode aparecer; nesse caso use Info do app › ⋮ › Permitir configurações restritas.

Pronto. No relógio, abra **Pulso**: ele conecta sozinho.

## Conexão

- **Bluetooth** (padrão): canal do Wear Data Layer (`ChannelClient`). Funciona sempre que o relógio está pareado, e o próprio Wear OS cuida da criptografia.
- **Wi‑Fi LAN**: TCP direto na porta 47800. O celular publica IP, porta e um segredo de 256 bits pelo Data Layer, então não há nada para digitar. Usa handshake HMAC mútuo e AES‑256‑GCM em cada pacote.
- **Automático**: tenta o Wi‑Fi e cai para Bluetooth.

Troque em Ações › Ajustes no relógio.

## Uso no relógio

| Gesto | Efeito |
|-------|--------|
| Toque | toque no celular (com o anel de feedback) |
| Tocar e segurar | toque longo |
| Arrastar | deslizar/rolar no celular (o rastro aparece na tela) |
| **Girar o bezel** | zoom (1× = tela inteira cabendo no círculo, até 9×) |
| Botão ✋/✥ (canto inferior esquerdo) | alterna **Tocar** ↔ **Mover** (no Mover, arrastar move a vista e tocar alterna zoom 3× / tela inteira) |
| Arrastar da borda esquerda → | Voltar |
| Arrastar de baixo ↑ | menu de ações |
| Botão ⊞ (canto inferior direito) | menu de ações |
| Botão 🔓 (aparece com o celular bloqueado) | teclado de PIN |

Menu de ações: Voltar, Início, Recentes, Notificações, Atalhos rápidos, Digitar (teclado/voz do relógio), PIN, Acordar, Bloquear, Ver tudo, Zoom 3×, Modo fluido, Volume −/+, Enter, Print, Menu de energia, Ajustes.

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
por cima, sem desinstalar e sem perder dados. Ids no hub: `pulso-remote` (celular, canal `android`) e
`pulso-remote-wear` (relógio, canal `wearos`).

```bash
../apps-hub/publish.py android pulso-remote phone/build/outputs/apk/release/phone-release.apk
../apps-hub/publish.py android pulso-remote-wear wear/build/outputs/apk/release/wear-release.apk --channel wearos
```

## Licença

GPL-3.0. Veja [LICENSE](LICENSE).
