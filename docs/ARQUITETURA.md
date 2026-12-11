# EsquemaOn — Arquitetura (como o sistema funciona de verdade)

Este documento descreve o que o código faz hoje. Se algo aqui divergir do código, o código vale e este arquivo deve ser corrigido.

## 1. Peças

| Peça | Onde | O que faz |
|---|---|---|
| App Android | `app/` (Kotlin, Jetpack Compose) | Radar, galeras, esquemas, mapa. Mínimo Android 8.0. |
| Servidor de repasse | `server/relay.js` (Node, sem dependências) | Repasse de pacotes já cifrados (SSE + POST), canais das galeras, lugares e contagens, radar do PWA, painéis. Roda na VPS `srv2189090.hstgr.cloud` atrás do nginx. |
| PWA | `server/pwa/` (servido em `/app/`) | Caminho para iPhone: radar pelo servidor (GPS), sem Bluetooth. |
| Site | `site/` | Página de download. |

## 2. Conexões que o app usa

| Canal | Para quê | O que trafega |
|---|---|---|
| **Bluetooth LE (GATT + anúncio)** | Ver quem está perto e repassar pacotes entre celulares (malha) | Pacotes de 19 bytes de cabeçalho + corpo AES-256-GCM. Sem pareamento. |
| **Internet → servidor de repasse** | Entregar os mesmos pacotes mais rápido; canais das galeras; lugares | Os pacotes vão cifrados; o servidor não tem as chaves. Lugares: contagens por lugar, sem nome nem foto. |
| **GPS (`ACCESS_FINE_LOCATION`)** | Mapa, "estou indo", entrar em ponto avulso (até 100 m), contagem por lugar | O app manda só posição **borrada** (salto de até 20 m a cada envio) e só com leitura boa. Também é exigido pelo Android ≤ 11 para procurar por Bluetooth. |
| **OpenStreetMap** | Blocos do mapa | Pedidos de imagem do mapa (`tile.openstreetmap.org`). |
| **GitHub Releases** | "Verificar atualização" (só quando o usuário toca) | Download do APK, instalado só se a assinatura for a mesma do app instalado. |

Só HTTPS (`network_security_config.xml` proíbe texto puro).

## 3. Cifragem

- **Radar aberto (de fora):** chave pública por noite, `EO-RADAR|v2|<dia>` (dia vira às 06:00). Ela é pública **por desenho**: qualquer app EsquemaOn precisa abrir os anúncios de presença. Rodar por noite só evita reaproveitar capturas de noites anteriores. O app abre ontem/hoje/amanhã por causa da virada e de relógios diferentes.
- **Dentro de um lugar:** chave do QR da noite (`PlaceCode`), só quem leu o QR abre.
- **Galera:** chave de 128 bits do convite `EOG1:` (QR ou texto). O servidor vê só o canal `sha256("EOG-TOPIC|chave")[0..16]` e repassa bytes que não consegue ler.
- **Conversa e esquemas (DM):** ECDH P-256 entre as chaves da noite + AES-GCM (`E2E`). Nem a malha nem o servidor leem.
- Malha: `MeshCrypto` = AES-256-GCM com `SHA-256("EOMESH1|chave")`.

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
             malha e ao repasse), MeshTransport (BLE), Relay (SSE/POST), PacketStore, E2E, MeshProtocol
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
- `/v1/crew?g&p&t`: repasse para o canal da galera (só quem está inscrito no canal envia; até 8 canais por conexão).
- `/v1/places`, `/v1/here`, `/v1/spot`, `/v1/claim`, `/v1/wave`, `/v1/report`: lugares e contagens.
- `/v1/radar/*`: radar do PWA (só na memória, some em 3 min).
- Painéis: `/v1/admin` (dono do app) e `/v1/gerente` (gerente do lugar). **Chaves só em cabeçalho** (`x-admin-key`,
  `x-manager-key`), nunca na URL. A chave do dono vem de `ADMIN_KEY` (variável de ambiente) ou de
  `/var/lib/esquemaon/admin.key` (criada com permissão 600 na primeira vez); não aparece no registro.
- Atrás do nginx, o IP do cliente vem de `X-Forwarded-For` **só** se a conexão veio do próprio servidor (127.0.0.1).

## 8. Build e assinatura

- Debug: chave de debug padrão do Android de cada máquina.
- Release: **só** com `ESQUEMAON_STORE_FILE`, `ESQUEMAON_STORE_PASSWORD`, `ESQUEMAON_KEY_ALIAS`, `ESQUEMAON_KEY_PASSWORD`
  (GitHub Secrets no CI, ou `keystore.properties` fora do Git). Sem elas, qualquer tarefa de release falha. Não existe
  mais chave no repositório.

## 9. Testes

- `gradle :app:testDebugUnitTest` — núcleo (`core`) e malha (`mesh`, incluindo `CrewTest`) na JVM.
- `cd server && node test.js && node test-places.js && node test-radar.js`.
