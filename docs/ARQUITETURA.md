# EsquemaOn — Arquitetura (como o sistema funciona de verdade)

Este documento descreve o que o código faz hoje. Se algo aqui divergir do código, o código vale e este arquivo deve ser corrigido.

## 1. Peças

| Peça | Onde | O que faz |
|---|---|---|
| App Android | `app/` (Kotlin, Jetpack Compose) | Radar, galeras, esquemas, mapa. Mínimo Android 8.0. Sem Bluetooth: só internet + GPS. |
| Servidor de repasse | `server/relay.js` (Node, sem dependências) | Repasse de pacotes já cifrados (SSE + POST), canais (lugares, galeras), lugares e contagens, radar por GPS (app e PWA), painéis. Roda na VPS `srv2189090.hstgr.cloud` atrás do nginx. |
| PWA | `server/pwa/` (servido em `/app/`) | Caminho para iPhone: radar próprio pelo servidor (GPS). Ainda não conversa com o app Android. |
| Site | `site/` | Página de download. |

## 2. Conexões que o app usa

| Canal | Para quê | O que trafega |
|---|---|---|
| **Internet → servidor de repasse** | **Único caminho** de tudo: presença no radar, pedidos de foto, fotos, esquemas, conversa, galera e lugares | Pacotes de 19 bytes de cabeçalho + corpo AES-256-GCM; o servidor não tem as chaves. Lugares: contagens por lugar, sem nome nem foto. Sem internet o app fica parado (mensagens diretas esperam até 2 min numa fila). |
| **GPS (`ACCESS_FINE_LOCATION`)** | Quem está perto (radar), mapa, "estou indo", entrar em ponto avulso (até 100 m), contagem por lugar | Leitura contínua (2 s / 3 m com o app na tela; 20 s / 10 m fora). A posição que sai no pacote é **borrada** (desvio fixo + salto de até 20 m a cada envio) e só sai com leitura boa (até 60 m). O radar do servidor recebe a posição do GPS para dizer quem está a até 100 m (só memória, some em 3 min), sem nome nem foto. |
| **OpenStreetMap** | Blocos do mapa | Pedidos de imagem do mapa (`tile.openstreetmap.org`). |
| **GitHub Releases** | "Verificar atualização" (só quando o usuário toca) | Download do APK, instalado só se a assinatura for a mesma do app instalado. |

Só HTTPS (`network_security_config.xml` proíbe texto puro).

## 3. Cifragem

- **Radar aberto (de fora):** chave pública por noite, `EO-RADAR|v2|<dia>` (dia vira às 06:00). Ela é pública **por desenho**: qualquer app EsquemaOn precisa abrir os anúncios de presença. Rodar por noite só evita reaproveitar capturas de noites anteriores. O app abre ontem/hoje/amanhã por causa da virada e de relógios diferentes.
- **Dentro de um lugar:** chave do QR da noite (`PlaceCode`), só quem leu o QR abre.
- **Galera:** chave de 128 bits do convite `EOG1:` (QR ou texto). O servidor vê só o canal `sha256("EOG-TOPIC|chave")[0..16]` e repassa bytes que não consegue ler.
- **Conversa e esquemas (DM):** ECDH P-256 entre as chaves da noite + AES-GCM (`E2E`). O servidor não lê.
- Pacotes: `MeshCrypto` = AES-256-GCM com `SHA-256("EOMESH1|chave")`.

### Radar por GPS (radar do servidor)

- O app usa o mesmo radar do servidor que o PWA usa (`/v1/radar/on` e `/v1/radar/near`), que já existe na VPS:
  manda a posição do GPS (só com leitura boa) e recebe os apelidos da noite de quem está a até 100 m, com ponto borrado.
  Vai como "ponto": sem nome e sem foto. Quem está Invisível não aparece (`off`), mas continua perguntando.
- Ritmo: **a cada 3 s com o app na tela** e a cada 20 s fora dela. GPS a cada 2 s / 3 m na tela; 20 s / 10 m fora.
  Toda chamada de rede roda fora da thread da tela; a tela só redesenha quando alguém muda ou quando você anda > 2 m.
- Para quem apareceu, o app manda a sua presença (perfil da noite, cifrado com a chave do radar) direto pelo `/v1/send`;
  depois renova a cada 25 s, em lote, para no máximo os 20 mais perto. Pior caso medido: 25 pedidos em 10 s (limite 60).
- O Engine filtra pela distância entre as posições borradas: com foto, quem está dentro do menor alcance dos dois
  (50 ou 100 m); entre o alcance e 100 m, ponto. Quem o servidor acha mas não manda perfil (ex.: PWA) vira ponto.
- Dentro de um lugar: canal `sha256("EO-PLACE|v1|<chave do QR>")` (servidor novo) e, enquanto isso, o radar de 100 m.
- Galera: precisa dos canais do servidor novo (`/v1/crew`). No servidor antigo o app mostra que chega na próxima
  atualização da VPS, sem quebrar o resto.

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
             internet: radar do servidor, envio direto e canais de lugar/galera), NearRadar, Relay (SSE/POST), MeshProtocol (pacote, Topics,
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
- `/v1/topic?g&p&t` (também `/v1/crew`): repasse para quem ouve o canal (lugar ou galera); só quem está inscrito no canal envia; até 16 canais por conexão.
- `/v1/places`, `/v1/here`, `/v1/spot`, `/v1/claim`, `/v1/wave`, `/v1/report`: lugares e contagens.
- `/v1/radar/*`: radar do PWA (só na memória, some em 3 min).
- Painéis: `/v1/admin` (dono do app) e `/v1/gerente` (gerente do lugar). **Chaves só em cabeçalho** (`x-admin-key`,
  `x-manager-key`), nunca na URL. A chave do dono vem de `ADMIN_KEY` (variável de ambiente) ou de
  `/var/lib/esquemaon/admin.key` (criada com permissão 600 na primeira vez); não aparece no registro.
- Atrás do nginx, o IP do cliente vem de `X-Forwarded-For` **só** se a conexão veio do próprio servidor (127.0.0.1).

## 7.1 Versão por link (sinal + esquema)

Página em `https://<servidor>/app/`, sem instalar nada (Android e iPhone). Regra única: **ninguém chega sem os dois
terem visto a foto um do outro e dito sim**.

- **Cadastro básico** fica só no aparelho (navegador): apelido, idade 18+, quem sou (homem, mulher, casal, outro), o que
  topo e quem quero conhecer. **Foto é sempre da hora**, pela câmera, e vale só para a noite (a noite vira às 6 h). O
  apelido interno (8 hex) muda a cada noite.
- **Sinal**: 💜 aberto(a) a conhecer ou ⚪ só com meus amigos (não aparece).
- **Radar** (`radar.js`): o `/on` leva `sg={w,a,tp,sk,rc}`. Só aparece quem combina dos dois lados; sem perfil de sinal
  (app Android antigo) não vê nem é visto. Ponto borrado para todos; **exato só entre quem deu esquema** (`m=1`). "Como me
  reconhecer hoje" (`rc`) só vai depois do esquema.
- **Esquema** (`esquema.js`): interesse em segredo, decidido no servidor (nenhum aparelho recebe interesses alheios).
  Se for dos dois, o servidor avisa os dois pelo `/v1/stream` (JSON em base64). Recados só entre quem deu esquema
  (indo, vem você, cheguei, desisti). Bloquear some um para o outro. Tudo na memória, vale 12 h.
- `demo.html`: demonstração com pessoas fictícias, sempre marcada como tal.
- **Casal**: cada um entra pelo próprio celular, com a própria foto, e diz quem é (ela/ele), com quem fica (`rl`) e
  com quem o casal sai (meninas, meninos, outro casal). Um cria o casal e manda o link (`#casal=<segredo>`); o servidor
  só vê o resumo (`ck`). Com os dois ON, viram um perfil só (duas fotos, "Lu & Dani"); com um só, o casal não aparece.
  Vale o que os dois aceitam (interseção). Quem está sozinho só vê casal se aceitar casal e disser com quem do casal
  fica (`cr`); só aparece se houver um par, um de cada lado, que se queira dos dois lados. O interesse do casal só vale
  quando os dois marcam; quando um marca, o outro recebe "seu par curtiu". Um terceiro com a mesma chave desfaz o casal.
- Ainda não: galera e "amigo apresenta" na versão por link, conta com chave de acesso (rosto/digital) para não perder o
  cadastro.

## 8. Build e assinatura

- Debug: chave de debug padrão do Android de cada máquina.
- Release: **só** com `ESQUEMAON_STORE_FILE`, `ESQUEMAON_STORE_PASSWORD`, `ESQUEMAON_KEY_ALIAS`, `ESQUEMAON_KEY_PASSWORD`
  (GitHub Secrets no CI, ou `keystore.properties` fora do Git). Sem elas, qualquer tarefa de release local falha. Não
  existe chave no código atual.
- CI no `main` sem Secrets: assina com a **chave antiga** lida do histórico (commit `96ba9dc`, a mesma dos APKs já
  instalados, por escolha do dono). Ela é pública; para trocar, cadastre os Secrets (quem tem o app precisará reinstalar).
- Publicação: cada envio ao `main` publica a Release `latest` (o app vê em "Verificar atualização"). Não depende de
  atualizar a VPS: o app funciona com o servidor atual.

## 9. Testes

- `gradle :app:testDebugUnitTest` — núcleo (`core`) e rede (`mesh`, incluindo `CrewTest` e o leitor do radar do servidor) na JVM.
- `cd server && node test.js && node test-places.js && node test-radar.js`.
