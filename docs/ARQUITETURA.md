# EsquemaOn — Arquitetura (como o sistema funciona de verdade)

Este documento descreve o que o código faz hoje. Se algo aqui divergir do código, o código vale e este arquivo deve ser corrigido.

## 1. Peças

| Peça | Onde | O que faz |
|---|---|---|
| App Android | `app/` (Kotlin, Jetpack Compose) | Radar, galeras, esquemas, mapa. Mínimo Android 8.0. Sem Bluetooth: só internet + GPS. |
| Servidor de repasse | `server/relay.js` (Node, sem dependências) | Repasse de pacotes já cifrados (SSE + POST), canais (células do radar, lugares, galeras), lugares e contagens, radar do PWA, painéis. Roda na VPS `srv2189090.hstgr.cloud` atrás do nginx. |
| PWA | `server/pwa/` (servido em `/app/`) | Caminho para iPhone: radar próprio pelo servidor (GPS). Ainda não conversa com o app Android. |
| Site | `site/` | Página de download. |

## 2. Conexões que o app usa

| Canal | Para quê | O que trafega |
|---|---|---|
| **Internet → servidor de repasse** | **Único caminho** de tudo: presença no radar, pedidos de foto, fotos, esquemas, conversa, galera e lugares | Pacotes de 19 bytes de cabeçalho + corpo AES-256-GCM; o servidor não tem as chaves. Lugares: contagens por lugar, sem nome nem foto. Sem internet o app fica parado (mensagens diretas esperam até 2 min numa fila). |
| **GPS (`ACCESS_FINE_LOCATION`)** | Quem está perto (radar), mapa, "estou indo", entrar em ponto avulso (até 100 m), contagem por lugar | Leitura contínua (~10 s / 5 m). A posição que sai no pacote é **borrada** (desvio fixo + salto de até 20 m a cada envio) e só sai com leitura boa (até 60 m). O servidor só sabe a **região** (célula de ~890 m × ~790 m) de quem ouve/fala. |
| **OpenStreetMap** | Blocos do mapa | Pedidos de imagem do mapa (`tile.openstreetmap.org`). |
| **GitHub Releases** | "Verificar atualização" (só quando o usuário toca) | Download do APK, instalado só se a assinatura for a mesma do app instalado. |

Só HTTPS (`network_security_config.xml` proíbe texto puro).

## 3. Cifragem

- **Radar aberto (de fora):** chave pública por noite, `EO-RADAR|v2|<dia>` (dia vira às 06:00). Ela é pública **por desenho**: qualquer app EsquemaOn precisa abrir os anúncios de presença. Rodar por noite só evita reaproveitar capturas de noites anteriores. O app abre ontem/hoje/amanhã por causa da virada e de relógios diferentes.
- **Dentro de um lugar:** chave do QR da noite (`PlaceCode`), só quem leu o QR abre.
- **Galera:** chave de 128 bits do convite `EOG1:` (QR ou texto). O servidor vê só o canal `sha256("EOG-TOPIC|chave")[0..16]` e repassa bytes que não consegue ler.
- **Conversa e esquemas (DM):** ECDH P-256 entre as chaves da noite + AES-GCM (`E2E`). O servidor não lê.
- Pacotes: `MeshCrypto` = AES-256-GCM com `SHA-256("EOMESH1|chave")`.

### Radar por GPS (células)

- O mapa é dividido em células de 0,008° (~890 m × ~790 m no Brasil). Canal da célula = `sha256("EO-CELL|v1|<dia>|<ix>|<iy>")[0..8 bytes]`.
- Cada app **fala** só na sua célula e **ouve** o bloco 2×2 de células mais próximo da sua posição (4 canais): quem está a
  até ~395 m, em qualquer direção, sempre se ouve (testado com 3.000 posições aleatórias no Brasil).
- O Engine filtra pela distância entre as posições borradas: só aparece com foto quem está dentro do menor alcance dos
  dois (50, 100 ou 200 m); até 350 m aparece como ponto. Fora de um lugar, quem não tem posição não aparece.
- Dentro de um lugar o canal é `sha256("EO-PLACE|v1|<chave do QR>")`: vale para quem leu o QR, sem depender do GPS.
- Ao mudar de célula, o app troca os canais (reconecta o fluxo no máximo a cada 15 s, para não oscilar na borda).

## 4. Identidade da noite

- Apelido interno de 8 hex e par de chaves ECDH novos a cada noite (guardados até as 06:00 para não criar "fantasmas" ao reabrir o app).
- Marca do aparelho da noite (`dv`) = `sha256(ANDROID_ID|dia)`: deixa o bloqueio valer a noite toda, mesmo se o outro reinstalar.
- Na galera, cada pessoa tem um `mid` fixo por galera (`sha256(instalação|galera)`), diferente em cada galera.

## 5. Código do app

```
app/src/main/java/com/esquemaon/
  core/      regras puras (sem Android, testadas na JVM): Codes (Presence, Reach...), Interests (SenderBook, Inbox,
             RoleSession, IntroBook), Crew (galera, convite, conexões), Geo, Place, Fichas, Crowd
  mesh/      Engine (presença, esquemas, encontro, apresentações), CrewBook (galeras), MeshHub (liga Engine/CrewBook à
             internet: canais por célula/lugar/galera e envio direto), Relay (SSE/POST), MeshProtocol (pacote, Cells,
             Seen), E2E, NetLog
  NightService  aviso fixo (serviço do tipo localização) que mantém GPS e conexão vivos com a tela apagada
  Session    controlador: guarda Engine/CrewBook/lugar e publica um retrato imutável (Snap) num StateFlow
  AppState   o retrato (Snap) e os tipos de tela (PeerUi, CrewUi, RoleUi...)
  Places     servidor de lugares (mapa, "estou indo", credenciamento, denúncia)
  ui/        telas: App (4 abas + AppVm), RadarTab, NearbyMap, CityMap, PlaceSheets, CrewTab, EsquemasTab,
             ChatScreen, MeTab (+ Onboarding), ProfileEditor, SettingsSection (+ ferramentas de teste), Safety, Kit
```

**Fluxo de estado:** o Engine e o CrewBook avisam `onChange` → `Session.changed()` junta as mudanças do mesmo quadro →
monta um `Snap` novo → `StateFlow` → `AppVm` → `collectAsStateWithLifecycle()` nas telas. As telas nunca leem o Engine;
agem chamando funções do `Session`. Avisos curtos saem num `SharedFlow` e viram Snackbar.

## 6. Presença (um modelo só)

`Presence` no Engine: `INVISIVEL`, `DISCRETO`, `VISIVEL`. Começa Invisível a cada noite.

| | Fora de um lugar | Dentro de um lugar (QR ou ponto avulso) |
|---|---|---|
| Invisível | não anuncia; vê só pontos | idem |
| Discreto | anuncia como ponto, sem foto; não vê fotos de fora | foto para quem está dentro |
| Visível | foto para quem está perto | foto dentro e fora |

"Quem vê é visto": sem mostrar foto, não se vê foto. Discreto e Visível exigem 18+, apelido, foto do dia e "me interesso por".

## 7. Servidor

`relay.js` (porta interna, nginx na frente):

- `/v1/stream?p&t&g=a,b` (SSE) e `/v1/send`: repasse de pacotes por apelido da noite; dono provado por token.
- `/v1/topic?g&p&t` (também `/v1/crew`): repasse para quem ouve o canal (célula do radar, lugar ou galera); só quem está inscrito no canal envia; até 16 canais por conexão.
- `/v1/places`, `/v1/here`, `/v1/spot`, `/v1/claim`, `/v1/wave`, `/v1/report`: lugares e contagens.
- `/v1/radar/*`: radar do PWA (só na memória, some em 3 min).
- Painéis: `/v1/admin` (dono do app) e `/v1/gerente` (gerente do lugar). **Chaves só em cabeçalho** (`x-admin-key`,
  `x-manager-key`), nunca na URL. A chave do dono vem de `ADMIN_KEY` (variável de ambiente) ou de
  `/var/lib/esquemaon/admin.key` (criada com permissão 600 na primeira vez); não aparece no registro.
- Atrás do nginx, o IP do cliente vem de `X-Forwarded-For` **só** se a conexão veio do próprio servidor (127.0.0.1).

## 8. Build e assinatura

- Debug: chave de debug padrão do Android de cada máquina.
- Release: **só** com `ESQUEMAON_STORE_FILE`, `ESQUEMAON_STORE_PASSWORD`, `ESQUEMAON_KEY_ALIAS`, `ESQUEMAON_KEY_PASSWORD`
  (GitHub Secrets no CI, ou `keystore.properties` fora do Git). Sem elas, qualquer tarefa de release local falha. Não
  existe chave no código atual.
- CI no `main` sem Secrets: assina com a **chave antiga** lida do histórico (commit `96ba9dc`, a mesma dos APKs já
  instalados, por escolha do dono). Ela é pública; para trocar, cadastre os Secrets (quem tem o app precisará reinstalar).
- Publicação: o CI só publica a Release `latest` quando a versão do código é maior que a publicada **e** o servidor da
  VPS já aceita a versão (`/v1/topic` responde 403/400, não 404). Confere a cada 3 h e publica sozinho quando der.

## 9. Testes

- `gradle :app:testDebugUnitTest` — núcleo (`core`) e rede (`mesh`, incluindo `CrewTest` e as células do radar) na JVM.
- `cd server && node test.js && node test-places.js && node test-radar.js`.
