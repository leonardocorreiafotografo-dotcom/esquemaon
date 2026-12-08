# EsquemaOn: definição técnica v1

Complementa o `SPEC.md` (regras de produto). Aqui está como o app funciona por dentro.
Status: planejamento. O código em `core/` é um rascunho antigo e será refeito conforme este documento.

---

## 1. Visão geral

App Android de relacionamento local. Pessoas dentro do mesmo lugar (bar, balada, festa) aparecem como bolinhas num mapa animado, marcam interesse, e a outra pessoa aceita ou deixa expirar. Se aceita, os dois combinam o ponto de encontro (Rolê).

Princípios:
- **Sem servidor, sem VPS, sem internet.** Tudo por Bluetooth Low Energy (BLE) e repasse entre celulares (malha), reaproveitando o TunnelBox.
- **Nada em disco além do perfil.** Dados da noite vivem em memória e somem ao sair do lugar ou na virada.
- **Recusa é silêncio.** Não existe pacote de "não". Quem se interessou só vê "Interesse expirado".
- **Nenhum interesse de gênero é transmitido.** O filtro é aplicado no aparelho de quem recebe.
- **Sem coordenadas.** Nem GPS, nem metros. Só zonas escolhidas pela pessoa.

---

## 2. Plataforma e stack

| Item | Escolha |
|---|---|
| Sistema | Android 8.0+ (minSdk 26), targetSdk atual |
| Linguagem | Kotlin |
| Interface | Jetpack Compose (Canvas para radar e mapa) |
| Câmera | CameraX, só câmera frontal, sem permissão de galeria |
| Bluetooth | BLE nativo (GATT + advertising + scan), sem pareamento |
| Cifra | AES-256-GCM, ECDH P-256, SHA-256, HKDF (javax.crypto + Android Keystore) |
| Armazenamento | DataStore + EncryptedFile com chave do Keystore |
| Serviço | Foreground service tipo `connectedDevice` |
| Testes | JUnit no computador (núcleo puro) + 3 aparelhos reais |
| iPhone | Fora da v1 (anúncio BLE em segundo plano é muito limitado) |

Permissões: `BLUETOOTH_SCAN` (com `neverForLocation`), `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, `CAMERA`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE` e `FOREGROUND_SERVICE_CONNECTED_DEVICE`.
**Não pede localização.** Como não usa GPS, o app também não aparece como app de rastreio.

---

## 3. Módulos

```
:core    Kotlin puro. Pacotes, estados, filtros, limites, config do lugar. Testável no PC.
:mesh    Android. Transporte BLE e malha (adaptado do TunnelBox).
:app     Android. Telas, câmera, perfil, serviço, notificações.
```

Camadas (cada uma só conhece a de baixo):

1. **Transporte BLE** (`MeshTransport`): anuncia, busca, conecta, troca bytes.
2. **Protocolo da malha** (`MeshProtocol`): cabeçalho, cifra, deduplicação, repasse.
3. **Cérebro** (`EsquemaManager`): presença, cartões, interesses, rolê, limites.
4. **Estados** (`core`): máquinas de estado puras, com relógio injetado.
5. **Telas**: radar, mapa do lugar, perfil, rolê.

Para testar a lógica sem celular, o `core` roda contra um **rádio falso** em memória (N aparelhos simulados, com perda e atraso de pacotes).

---

## 4. Identidade e chaves

| Chave | Origem | Quem lê | Duração |
|---|---|---|---|
| Identidade | Par EC P-256 gerado na primeira abertura, guardado no Keystore | Só o dono | Permanente |
| Pseudônimo da noite | `HMAC(identidade, "pseudo" + data da noite)` truncado em 8 bytes | Todos no lugar | 1 noite |
| Chave do lugar | Vem no QR (ou do aparelho do lugar). Muda toda noite | Todos no lugar | 1 noite |
| Chave do interesse | ECDH entre chaves efêmeras de quem envia e de quem recebe | Só os dois | 1 interesse |
| Chave do casal | ECDH feito no pareamento, guardada nos dois aparelhos | Só o casal | Até o vínculo acabar |
| Cofre do aparelho | AES-256 no Keystore | Só o aparelho | Permanente |

**Dia da noite:** a data conta a partir das 06:00. Uma festa que vai até as 05:00 pertence à noite anterior.

**Pseudônimo diferente por noite:** ninguém consegue ligar a mesma pessoa em noites diferentes pelo que é transmitido. A identidade permanente só aparece dentro do pacote de interesse, cifrado para o alvo (serve para bloqueio, ver seção 13).

---

## 5. Lugar

### 5.1 Configuração do lugar
Arquivo pequeno (CBOR), assinado por uma chave do estabelecimento:

```
id do lugar (8 B)        hash da chave pública do lugar
nome                     até 30 caracteres
noite                    data (dia da noite)
chave da noite           32 B (só no QR, nunca no anúncio)
planta                   polígono em coordenadas 0–1000
zonas                    lista: id, nome, tipo, retângulo
                         tipos: entrada, pista, palco, bar, caixa, banheiro, externa, outro
logo                     WebP/PNG de 48×48, até 1,5 KB (opcional)
assinatura               Ed25519 sobre tudo acima
```

O app valida a assinatura contra o id do lugar. Isso garante que a planta não foi alterada no caminho, mas **não prova que o lugar é real**: qualquer um pode criar um lugar. Lugares conhecidos podem ser fixados por uma lista de ids confiáveis no app (decisão futura).

### 5.2 Como o QR carrega isso
Um QR aguenta cerca de 2,9 KB. Para ficar fácil de ler:
- **No QR:** id, nome, noite, chave da noite e planta com zonas (menos de 700 B).
- **Fora do QR:** o logo. Ele é distribuído pela malha (pacote `CONFIG_LUGAR`) por quem já entrou, e fica em cache na noite.

### 5.3 Dois modos de entrada
- **Modo QR:** a pessoa lê o QR da entrada. Funciona em qualquer lugar.
- **Modo aparelho do lugar:** um tablet ou celular velho, ligado na tomada, roda o app em "Modo Lugar". Ele anuncia o lugar por BLE (nome curto e id, sem chave) e entrega a chave da noite por GATT para quem está em alcance direto, com limite de pedidos por minuto e confirmação opcional. Troca a chave sozinho às 06:00 e mostra o QR do dia na tela.

O aparelho do lugar também é uma **âncora da malha**: fica sempre ligado e repassa pacotes, o que melhora a entrega quando há pouca gente.

### 5.4 Radar de lugares
O app procura anúncios de lugar (UUID próprio). Mostra "Nome do lugar, por perto" com a opção **Entrar** ou **Ficar de fora**. Sem aparelho do lugar, não há anúncio: o lugar só aparece depois de ler o QR.

### 5.5 Entrar, ficar de fora, sair
- **Entrar:** guarda a chave da noite em memória, sobe presença e malha, abre o mapa.
- **Ficar de fora:** não anuncia, não repassa, não recebe a chave. É o estado padrão fora do lugar.
- **Sair:** apaga em memória a chave da noite, cartões, fotos dos outros, interesses e rolê. Interesses pendentes enviados são retirados (seção 8.6).

---

## 6. Bluetooth e malha

Base: TunnelBox 7.4.0. Cada celular é cliente e servidor GATT ao mesmo tempo.

**Trocar obrigatoriamente:** UUIDs do serviço, RX e TX; `magic` do pacote (`0x45`, "E"); prefixos das chaves. Sem isso, o app entra na malha do TunnelBox.

**Ajustes para o EsquemaOn:**

| Parâmetro | TunnelBox | EsquemaOn | Motivo |
|---|---|---|---|
| Chave da malha | QR do grupo | Chave da noite do lugar | Acesso só a quem entrou |
| Malha pública | Existe | **Removida** | Sem mural aberto |
| GPS e radar em metros | Existe | **Removido** | Sem localização |
| Histórico em disco | Existe | **Removido** | Dados só em memória |
| TTL | 8 | Por tipo (seção 7) | Presença não precisa ir longe |
| Memória de repasse | 300 pacotes / 3 MB | 200 pacotes / 2 MB | Pacotes expiram rápido |
| Limite diário de repasse | 20 MB | 20 MB + "só carregando" | Bateria |

**Mantidos:** conexão bidirecional, uma conexão de saída por vez, MTU 247, lote de até 48 KB, vigia de saúde do Bluetooth (reinício da busca a cada 5 min, no máximo 5 inícios em 30 s), deduplicação dos últimos 4000 ids, cabeçalho de 19 bytes com AAD.

**Visão direta:** o app guarda, para cada vizinho em alcance direto (0 saltos), o RSSI suavizado e a hora em que foi visto. Vizinho sem sinal há 30 s é esquecido. Esta lista é a base da **prova de proximidade**.

---

## 7. Pacotes

Todos usam o cabeçalho de 19 bytes do TunnelBox e corpo AES-GCM. A coluna "Selo" diz com qual chave o corpo é cifrado.

| Cód. | Tipo | Selo | TTL | Para quê |
|---|---|---|---|---|
| 30 | PRESENCA | lugar | 2 | "Estou aqui" leve, a cada 10 s |
| 31 | PEDIDO_CARD | lugar | 2 | Pede o cartão de alguém |
| 32 | CARD | lugar | 2 | Apelido, frase, miniatura, chave pública |
| 33 | PEDIDO_FOTOS | lugar | 3 | Pede as fotos grandes |
| 34 | FOTOS | requisitante | 3 | Entrega as fotos (em pedaços) |
| 35 | INTERESSE | alvo | 6 | "Me interessei" |
| 36 | ACEITE | remetente | 6 | "Quero conhecer" |
| 37 | RETIRAR | alvo | 6 | O remetente desistiu do interesse |
| 38 | ROLE | par | 6 | Mensagens do rolê |
| 39 | CASAL | direto | 0 | Pareamento do casal |
| 40 | CONFIG_LUGAR | lugar | 4 | Logo e detalhes do lugar |

**Não existe pacote de recusa.** Recusar é apagar o cartão do interesse no próprio aparelho.

### 7.1 Presença leve (tipo 30), cerca de 25 + 2n bytes

```
pseudônimo        8 B
hash do perfil    4 B     muda quando o perfil muda
flags             1 B     bit 0-1: individual / casal / lugar
                          bit 2: faixa de distância visível
                          bits 3-4: modo de zona (manual / automático)
gênero            1 B     código (lista fixa)
faixa de idade    1 B     18-25, 26-35, 36-45, 46-55, 56+
intenção          1 B     código
zona              1 B     id da zona na planta (0 = fora)
vistos            n × 2 B hash curto dos pseudônimos que eu vi direto nos últimos 20 s
```

O campo **vistos** é o que permite a prova de proximidade de mão dupla (seção 8.2).

### 7.2 Cartão (tipo 32)
```
pseudônimo, hash do perfil
apelido        até 16 caracteres
frase          até 60 caracteres
miniatura      64×64 JPEG, até 2 KB
chave pública  P-256 comprimida (33 B)
casal          id do casal (8 B) e pseudônimo do par, se for casal
```
Cartão é pedido uma vez por vizinho novo e guardado em memória na noite. Só é reenviado se o hash do perfil mudar.

### 7.3 Fotos (tipo 34)
Até 3 fotos de 192 px, cada uma com até 9 KB, em pedaços numerados. Só vão quando alguém toca na bolinha. Cifradas para quem pediu, então quem repassa não lê.

### 7.4 Interesse (tipo 35), cifrado para o alvo
```
id do interesse          8 B
chave efêmera (pública)  33 B
identidade permanente    P-256 comprimida (33 B)   para bloqueio
tempo de espera          2 B (segundos: 300, 600 ou 900)
membro do casal          1 B (0 = individual, 1 ou 2)
```
Para um casal-alvo, o remetente envia **duas cópias**, uma por membro, com o mesmo id.

### 7.5 Aceite (tipo 36), cifrado para o remetente
```
id do interesse, chave efêmera do aceitante, membro (1 ou 2)
```
Com os dois lados trocando chaves efêmeras, nasce a **chave do rolê**, que vale só para este par e este interesse.

### 7.6 Rolê (tipo 38), cifrado com a chave do rolê
```
id do interesse, sequência, ação
ações: ESCOLHE_LOCAL(zona) · ESCOLHE_TOM(código) · TEXTO(código) · ENCERRAR · CONFIRMAR
```
Só códigos, nada de texto livre. Os textos prontos vivem no app, por intenção.

---

## 8. Interesse: como funciona

### 8.1 Cartões e bolinhas
- Cada vizinho visto aparece como bolinha com a miniatura.
- Quem não está em alcance direto, mas chegou por 1 ou 2 saltos, também aparece (o lugar parece "vivo"), mas **sem botão de interesse**.
- A bolinha só ganha o botão se a prova de proximidade passar.

### 8.2 Prova de proximidade (mão dupla)
O botão **Marcar interesse** só liga quando as duas coisas são verdadeiras:
1. Eu vi o alvo diretamente nos últimos 20 s (RSSI acima de um piso).
2. A presença do alvo lista o meu pseudônimo em **vistos**, ou seja, ele também me viu.

Se não passar, a bolinha mostra "Aproxime-se". O app não diz quem está perto nem a que distância.

Limite honesto: isso é feito no próprio app. Um app modificado pode forjar presença. A mão dupla e o limite de 3 interesses reduzem o estrago, mas não impedem.

### 8.3 Filtros sem revelar interesse
Nenhum pacote leva "me interesso por". O filtro funciona em duas pontas:
- **Minha grade:** só mostra quem atende ao *meu* filtro (gênero, idade, intenção, casais).
- **Quem recebe:** ao chegar um INTERESSE, o aparelho confere o gênero do remetente contra o *meu* "me interesso por". Se não bate, **descarta em silêncio**. Quem enviou só verá "Interesse expirado".

Resultado: ninguém vê as preferências de ninguém. A diferença em relação ao desenho anterior é que a visibilidade deixa de ser mútua. Uma pessoa pode ver alguém que não se interessa por ela, e o interesse dela simplesmente expira.

### 8.4 Enviar
1. Toca em **Marcar interesse** na bolinha ampliada.
2. Escolhe 5, 10 ou 15 minutos (pode mudar depois).
3. O app confere limites: no máximo 3 ativos, e a regra de "3 sem resposta liberam mais 3".
4. Gera chave efêmera, sela o pacote para o alvo e põe na malha.
5. Se o remetente é parte de casal, o parceiro precisa aprovar antes (seção 11).

### 8.5 Receber
- Aparece um cartão em **Quem se interessou** com a foto e os dados.
- Não há prazo para o recebedor, e ele pode ficar usando o app normalmente.
- O cartão some sozinho quando o tempo do interesse acaba. O relógio local do recebedor termina **10 s antes** do relógio do remetente, para que ninguém aceite algo que o remetente já descartou.
- **Recusar** = apagar o cartão. Nada é enviado.

### 8.6 Quem manda decide a expiração
O remetente é a autoridade do prazo. Se um ACEITE chega depois do vencimento, é ignorado. Ao entrar em rolê, o remetente envia RETIRAR (tipo 37) para os outros interesses pendentes, que desaparecem dos outros aparelhos.

### 8.7 Aceitar
- O alvo toca em **Quero conhecer**. O aparelho envia ACEITE.
- Os outros cartões do alvo somem da tela dele (em até 5 min, conforme o spec, na prática na hora).
- No remetente aparece um alerta com o botão **Quero conhecer**. Ao tocar, abre o Rolê.
- O remetente tem **5 minutos** para tocar (proposta). Passou disso, o interesse vira "Interesse expirado" nos dois.

### 8.8 Limites
- 3 interesses ativos. Quando os 3 expiram ou são recusados, liberam mais 3, até alguém aceitar.
- Aceite não gera pausa. O app fica no Rolê até encerrar, depois volta ao ciclo.

---

## 9. Rolê (encontro combinado)

Estados do interesse:

```
ENVIADO → ACEITO → ROLE → ENCERRADO
   ↓
EXPIRADO  (recusa, falta de entrega, retirada: tudo vira isto)
```

Fluxo:
1. Tela exclusiva, sem voltar para a grade.
2. Mensagens prontas conforme a **intenção** ("Bora pegar uma bebida?" para Companhia pra beber).
3. Escolha do **local** entre as zonas do lugar (entrada, bar 1, bar 2, área externa etc.).
4. Escolha do **tom da aproximação**: educado, romântico, brincalhão ou direto. Sem opção de contato físico.
5. **Encerrar** fica disponível 10 minutos depois de o campo de local abrir. Qualquer um dos dois encerra e os dois voltam ao ciclo.
6. Ao encerrar, a chave do rolê e as mensagens são apagadas.

Pontos para confirmar:
- **Quem escolhe o tom e o local:** no spec você falou "a mulher". Como o gênero é autodefinido, deixei **quem aceitou** escolher. Confirme.
- **Segurança:** o app fica preso na tela até encerrar. Sugiro **Denunciar** e **Sair do rolê agora** sempre visíveis, sem esperar os 10 minutos. Quem precisa sair não pode ficar bloqueado.
- **Encerramento automático:** se ninguém encerrar em 3 horas, o app encerra sozinho (proposta).

---

## 10. Perfil

**Persistente (cifrado no cofre do aparelho):** apelido, frase, faixa de idade, gênero, "me interesso por", tipo (Individual ou Casal), intenção padrão, preferência de zona (manual ou automática), preferência de faixa de distância.

**Só da noite (RAM e arquivo apagado na virada):** de 1 a 3 selfies, miniatura, zona atual.

**Regras:**
- O perfil só entra no lugar com **foto do dia** e **"me interesso por" preenchido**.
- Maioridade confirmada na primeira abertura.
- Selfie tirada na hora pela câmera. O app recorta quadrado, reduz, regrava (isso apaga os metadados EXIF) e guarda só as versões pequenas: 192 px até 9 KB e 64 px até 2 KB.
- Limite honesto: câmera ao vivo não impede que alguém aponte a câmera para uma foto de outra pessoa.

**Gênero e interesse:** gênero com lista fixa e campo livre opcional (a lista de filtro usa códigos). "Me interesso por": Homem, Mulher, Casais.
Aberto: falta uma opção para pessoas não binárias, tanto em gênero quanto em interesse. Sugiro incluir **Outro** nas duas listas.

---

## 11. Casal

1. A pessoa marca **Casal** no perfil. O app gera um **convite**: um QR (e link) com id do casal, id do convite e uma chave de uso único.
2. O par lê o QR com o app (ou instala o app e lê). Os dois aparelhos fazem ECDH, guardam a **chave do casal** e confirmam o vínculo em tela.
3. Convite não aceito expira em 48 horas.
4. Cada pessoa mantém o próprio perfil. O cartão de cada um carrega o id do casal e o pseudônimo do par.
5. **Receber interesse:** o remetente manda uma cópia a cada membro. O app mostra os dois perfis e sinaliza que é casal. O Rolê só abre se **os dois aceitarem**. Se um deixar expirar, o interesse expira.
6. **Enviar interesse:** o parceiro precisa aprovar antes (pacote CASAL, direto entre os dois, cifrado com a chave do casal).
7. **Sair do casal:** qualquer um desfaz o vínculo e os dois voltam a ser Individual. A chave do casal é apagada.
8. Casais só aparecem na grade de quem marcou **Casais** em "me interesso por".

---

## 12. Telas

### 12.1 Radar de lugares
Lista simples dos lugares por perto, com logo, nome e botões **Entrar** e **Ficar de fora**.

### 12.2 Mapa do lugar
- Planta simples desenhada do arquivo do lugar, logo no topo.
- Zonas com nome. Bolinhas das pessoas agrupadas por zona.
- Chips de zona para a pessoa escolher onde está (modo manual).
- Sem avatar e sem movimento livre: é um mapa, não um jogo.

### 12.3 Grade de bolinhas
- Cada pessoa é um círculo com a miniatura. Tamanho cerca de 56 dp.
- Movimento lento e aleatório (soma de deslocamentos pequenos), sem sobreposição.
- A ordem muda a cada poucos segundos, para nenhuma posição ser fixa.
- Mostra até uns 40 círculos de uma vez. Os demais entram e saem em rodízio.
- Quem acabou de aparecer entra com animação curta, e quem saiu de alcance desbota e some.

### 12.4 Bolinha ampliada
- Toque: o círculo cresce e se ramifica em três grupos: **fotos** (as 3 grandes, em arco), **dados** (apelido, idade, frase, intenção, tag Casal) e **ação** (Marcar interesse).
- As fotos grandes são pedidas na hora (tipo 33). Enquanto não chegam, aparece a miniatura.
- Se a prova de proximidade falhar, o botão aparece desligado com "Aproxime-se".

### 12.5 Quem se interessou
Lista de cartões com foto e dados. Botões **Quero conhecer** e **Descartar**. Cartão de casal mostra os dois perfis.

### 12.6 Rolê
Tela exclusiva, descrita na seção 9.

### 12.7 Perfil
Editar dados persistentes, tirar a foto do dia, escolher modo de zona, ver convite de casal, apagar tudo.

---

## 13. Segurança e privacidade

| Tema | Como fica |
|---|---|
| Conteúdo de pacotes | Sempre cifrado. Quem repassa só lê o cabeçalho |
| Localização | Nenhuma coordenada. A zona é escolhida pela pessoa |
| Zona automática | Opcional, só com aparelho do lugar. Aparece aviso na tela |
| Perfil entre noites | Pseudônimo muda toda noite, não dá para rastrear |
| Bloqueio | Guarda a identidade permanente do bloqueado (que chega dentro do interesse). Os interesses dele são descartados em silêncio |
| Denúncia | Guarda um registro local (selfie, apelido, hora, lugar). Pode ser exportado para o responsável do lugar. Sem servidor, **não existe banimento global** |
| Fotos de outros | Só em memória. Sem captura de tela nas telas de perfil (`FLAG_SECURE`) |
| Dado sensível | "Me interesso por" é dado sensível (LGPD). Fica só no aparelho, nunca é transmitido |
| Chave do lugar | Quem tem o QR lê o tráfego da malha daquela noite, mas só abre o que é cifrado para o próprio aparelho. Por isso a chave muda a cada noite |
| Idade | Só declaração. Sem servidor, não há como verificar documento |

**Fora do alcance técnico, mas obrigatório antes de lançar:**
- Política de privacidade e termos, em português.
- Verificar as regras da loja para apps de relacionamento e as exigências legais sobre proteção de menores e verificação de idade (por exemplo, o ECA Digital). Vale confirmar com um advogado, porque a simples declaração de maioridade pode não bastar.
- Registro de marca do nome EsquemaOn e checagem de domínio e loja.

---

## 14. Limites do sistema

- **Alcance direto:** de 10 a 15 m em área aberta, menos com gente e paredes. A malha leva presença e interesse mais longe, **se houver gente com o app no caminho**.
- **Lugar vazio:** poucos aparelhos significam entrega ruim. Por isso o aparelho do lugar como âncora faz diferença.
- **Velocidade:** dezenas de KB por conexão. Fotos pequenas funcionam, vídeo e áudio não.
- **Atraso:** de segundos a minutos com vários saltos. O prazo mínimo de 5 minutos foi escolhido por isso.
- **Bateria:** busca e anúncio contínuos gastam bateria. O app pede para desligar a otimização de bateria e tem modo "só repassar carregando".
- **Android:** fabricantes diferentes matam serviços em segundo plano de formas diferentes. Precisa de teste em Samsung, Xiaomi e Motorola.
- **Forjar proximidade:** um app modificado pode mentir. Aceito para a v1.
- **Lotação:** acima de uns 150 aparelhos num salão, a presença pode congestionar. Mitigação: TTL curto, cartão sob demanda e um teto de vizinhos mostrados.

---

## 15. Plano de construção

| Etapa | Entrega | Como validar |
|---|---|---|
| M0 | `core` com pacotes, cifra, estados e filtros, mais o rádio falso | Testes no PC |
| M1 | Transporte BLE e malha (UUIDs e chaves novos) | 2 aparelhos trocando presença |
| M2 | Perfil, câmera e cartão com miniatura | 2 aparelhos, foto aparece |
| M3 | Prova de proximidade, interesse, aceite e expiração | 3 aparelhos (A e C fora de alcance, B no meio) |
| M4 | Rolê com textos, local e tom | 2 aparelhos até o encerramento |
| M5 | Grade de bolinhas e mapa do lugar | Teste em casa com 4 a 6 aparelhos |
| M6 | Casal | 4 aparelhos |
| M7 | Modo Lugar, QR e rotação de chave | Aparelho do lugar mais 3 clientes |
| M8 | Piloto num evento pequeno com amigos | Medir interesses, aceites, denúncias, bateria |

Métricas do piloto: pessoas por noite, interesses enviados, taxa de aceite, taxa de entrega, bateria gasta por hora, denúncias, relatos de "estranho".

---

## 16. Pontos abertos

1. Quem escolhe local e tom no Rolê: quem aceitou (proposto) ou outra regra?
2. Prazo de 5 minutos para o remetente tocar em **Quero conhecer** depois do aceite.
3. Encerramento automático do rolê em 3 horas e botão de saída imediata.
4. Opção **Outro** em gênero e em "me interesso por".
5. Visibilidade deixa de ser mútua (seção 8.3). Aceita?
6. Convite de casal para quem ainda não usa o app só funciona presencialmente (leitura do QR).
7. Como denúncias chegam ao responsável do lugar, já que não há servidor.

---

# 17. Revisão de 08/12 (prevalece sobre as seções anteriores)

## 17.1 Mudanças no protocolo
- **PRESENCA (30):** o campo **zona** e o modo de zona **saem**. Ninguém transmite onde está dentro do lugar.
- **ROLE (38):** ganha as ações `DESCRICAO(texto até 40)` e `ESCOLHE_LOCAL(zona)`. A descrição de roupa só trafega aqui, depois do aceite.
- **Novos pacotes:**

| Cód. | Tipo | Selo | TTL | Para quê |
|---|---|---|---|---|
| 41 | AMIGO | direto | 0 | Vínculo de amigos da noite (QR + ECDH) |
| 42 | APRESENTACAO | amigo | 3 | A pede autorização a B |
| 43 | AUTORIZA | apresentador | 3 | B autoriza (ou não responde) |

- **INTERESSE (35)** ganha o campo opcional `apresentador` (pseudônimo de A e código da ficha). A cifra continua para o alvo.
- Apresentação sem autorização de B **nunca gera INTERESSE**. A checagem é feita no aparelho de B (B é quem envia o interesse em seu nome).

## 17.2 Esquema de Amigo: fluxo técnico
1. Vínculo: QR de uso único, ECDH, chave do amigo guardada na RAM até a virada.
2. A manda APRESENTACAO a B (alvo, ficha). B vê a foto do alvo (miniatura vem do cartão).
3. B toca em Autorizar: o **aparelho de B** envia o INTERESSE ao alvo, com selo de apresentação. Conta nos limites de B.
4. Aceite do alvo vai para B. B então avisa A (`AUTORIZA`/ACEITE com ficha "deu certo") e abre o Rolê com o alvo.

## 17.3 Zona
Zonas da planta aparecem apenas no Rolê. A grade e o mapa não mostram zona. Contagem por zona **não existe**.

## 17.4 Tema (Compose, Material 3 escuro)

| Token | Valor | Uso |
|---|---|---|
| `background` | #0D0E12 | Fundo das telas |
| `surface` | #181A20 | Cards e blocos |
| `outline` | #262932 | Bordas |
| `primary` / `onPrimary` | #00E676 / #0D0E12 | Botões principais, "ON" |
| `tertiary` | #7C4DFF | Esquema de Amigo |
| `onBackground` / `onSurface` | #F4F4F6 | Texto principal |
| `onSurfaceVariant` | #9CA3AF | Texto secundário |

- Contraste: o texto #0D0E12 sobre #00E676 e o #9CA3AF sobre #181A20 passam do mínimo de acessibilidade. O roxo #7C4DFF com texto claro fica no limite; usar **#FFFFFF e fonte em negrito** nos botões roxos.
- Bolinhas com borda #262932. A bolinha de amigo/apresentação ganha anel roxo.
- Animações lentas e curtas. Sem sons por padrão.
