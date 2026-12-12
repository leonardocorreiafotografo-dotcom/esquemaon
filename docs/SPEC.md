# EsquemaOn — Especificação do produto

Mini rede social para a noite: baladas, festas e encontros. Para maiores de 18 anos. Android (o PWA em `/app/` cobre o iPhone com radar pelo servidor).

Como funciona: **GPS** para saber quem está perto (posição sempre borrada) e **internet** para tudo o mais (esquemas, conversa, fotos, galera), cifrado de ponta a ponta. Não usa Bluetooth.

## Três pilares, quatro abas

| Aba | Pilar | O que tem |
|---|---|---|
| **Radar** | Radar & Locais | Seletor de presença; **Perto** (quem está a até 50 ou 100 m, pela posição aproximada do GPS, atualizado a cada 3 s) e **Mapa** (lugares com lotação, quem está indo, criar ponto, entrar). Ler QR do lugar. Ficha da pessoa: mandar esquema, apresentar alguém da galera, denunciar/bloquear. |
| **Galera** | Grupos & Casais | Galeras fechadas por convite (QR `EOG1:` ou código): quem está junto, longe, a caminho ou no lugar; ponto de encontro (vale o mais recente); meu par quando o perfil é Casal. Até 4 galeras. |
| **Esquemas** | Esquemas & Conexões | Encontro em andamento (conversa), pedidos de apresentação, recebidos, enviados e conexões feitas. |
| **Eu** | — | Perfil da noite (o que falta para aparecer, fotos, sobre você, Individual/Casal) e Segurança e ajustes. |

## Presença

Um seletor só, no topo do Radar: **Invisível** (padrão de cada noite), **Discreto**, **Visível**. Ver `ARQUITETURA.md` §6.

## Esquema (convite de encontro)

1. Toco numa foto no radar → **Mandar esquema** com tempo de espera (5, 10 ou 15 min). Casal: escolho com quem.
2. A pessoa recebe em Esquemas e decide: **Quero conhecer** ou **Descartar**. Recusa e tempo esgotado aparecem igual
   ("Interesse expirado").
3. Aceito: quem mandou tem 5 min para tocar **Quero conhecer**; abre a conversa do encontro.
4. Conversa em etapas, com respostas prontas: quebra-gelo → resposta → papo → "Bora se encontrar agora?" → ponto e **Cor**.
5. **Esquema feito** → vira uma **conexão** (guardada só neste aparelho) e o app volta Invisível. **Não deu certo** →
   os dois deixam de se ver nesta noite.

## Aproximação (a linha só liga com o sim dela)

Depois do esquema, o chat funciona, mas o **ponto exato e a linha no mapa ficam desligados** até a mulher do encontro
tocar **"Aceito me aproximar"**. Antes disso ninguém vê o ponto exato nem a roupa ("como reconhecer") do outro, e os
recados "estou indo", "vem você" e "cheguei" são recusados. "Agora não" é só não tocar: ela segue no chat, sem aviso e
sem prazo. Se as duas partes têm mulher (ou o casal tem), as duas precisam aceitar. Num encontro sem mulher, a
aproximação já nasce ligada. Só vale na versão por link (PWA e servidor); o app Android ainda não tem a linha.

## Grupos de amigas (aba Grupos, sem conta)

Amigas (ou amigos) que vão juntas a um ponto de encontro, com dia e horário aproximados. Não precisa de conta: o link de
convite do WhatsApp (`#grupo=...`) leva ao grupo e a pessoa entra com o apelido da noite.

- **Fotos, só entre membros.** Antes do dia do encontro vale uma **foto provisória** (a última que a pessoa tinha, enviada
  ao entrar, e que ela pode atualizar). A partir do **dia** (12 h antes do horário) a provisória deixa de valer e é
  apagada: vale a **foto do dia**, a que ela tira ao abrir o app no dia (ao entrar, ver pessoas e confirmar perfil e
  interesses). O app a manda para os grupos nesse momento, mesmo sem a pessoa estar no radar, e ela se atualiza sozinha
  sempre que ela refaz a foto. Quem não é do grupo nunca recebe foto, nome nem lista. A lista de grupos não carrega fotos (elas vêm
  numa chamada à parte, só para membros).

- **O criador decide e pode mudar a qualquer momento:** entrada com aprovação ou livre; só ele convida ou qualquer
  membro convida; fechar e reabrir o grupo; remover membros (quem sai assim não volta); trocar o link (o antigo morre);
  encerrar. Voltar para "só eu convido" também troca o link. Passar para "livre" admite quem estava esperando.
- **Privacidade:** quem abre o link só vê nome, lugar e horário. Só membros veem a lista (apelidos). Quem não é do grupo
  não vê nada, nem contagem.
- **No radar:** quem do grupo chega ao ponto (dentro do raio, na janela do horário) aparece como **qualquer pessoa do
  radar**: mesmo tamanho, mesmo ponto de GPS e a mesma regra de distância do app. A única diferença, e só para os outros
  membros, é um **contorno na cor do grupo** em cada pessoa, com o apelido. Não existe círculo nem área do grupo.
  Antes de chegar aparece como qualquer pessoa, sem contorno. Bloqueio vale.
- **Sair:** qualquer membro sai quando quiser e **não entra mais** (nem pelo mesmo link). Se quem sai é o criador, o
  grupo passa para o membro mais antigo; se não sobra ninguém, o grupo acaba.
- Até 3 grupos por criador, 30 membros. Tudo em memória; some 12 h depois do horário.

## App Android = atalho para a versão por link

O app abre o endereço `https://srv2189090.hstgr.cloud/app/` dentro de um WebView (`WebActivity`): toda atualização do site vale na
próxima abertura, como no navegador. Tem GPS (permissão do Android), câmera (prova de rosto), avisos nativos e abre os links de
convite (`/app/...#grupo=` etc.) dentro do app. A versão nativa antiga continua no APK, sem ser a porta de entrada.

## Visibilidade, tela apagada e segundo plano

- **Visível** (com nome e foto, como "Aberto(a)") enquanto a pessoa usa o app com o GPS mandando localização, e por até
  **30 min depois da última localização enviada** (tela apagada ou app inativo).
- Passou disso e o GPS ainda manda posição: vira **ponto invisível**, com as regras do botão Invisível (os outros veem só um ponto sem
  nome e sem foto, e ela(e) vê só pontos). Voltar ao app normaliza na hora (e avisa "Você ficou invisível por inatividade").
- **Navegador (link / PWA):** o celular congela a página com a tela apagada e o GPS para. A pessoa continua **visível no último lugar por
  até 30 min contados da última localização enviada**; depois some do mapa, mas segue **ativa** (esquema, interesses e avisos valem)
  até 2 h. Ao apagar a tela o app avisa o servidor (`POST /v1/radar/bg`). Os chamados chegam por **notificação (Web Push)**, com
  conteúdo cifrado que leva só o tipo do aviso; o texto é montado no aparelho.
- **App Android:** um serviço (aviso fixo discreto) mantém o GPS e a página rodando com a tela apagada: visível até 30 min depois da
  última interação, depois ponto invisível; **teto de 2 h** sem uso, quando serviço e página param ("Radar pausado: abra o app").
- O limite existe para ninguém ficar sendo visto sem estar interagindo.

## Links para divulgar e convidar

- **Divulgação:** `https://srv2189090.hstgr.cloud/app/convite` (página de apresentação, com prévia no WhatsApp; o botão abre o app).
- **Convidar para o app:** Eu › 📣 Convidar para o EsquemaOn (WhatsApp ou copiar o link). É um link geral, sem nada pessoal.
- Convites de grupo (`#grupo=`), de amigo(a) (`#amigo=`) e de casal (`#casal=`) continuam pessoais e passam pela página sem se perder.

## Faixas de idade

Você informa a idade exata; ela fica só no servidor e **nunca sai**. Os outros veem só a faixa:
**18–24 · 25–29 · 30–34 · 35–44 · 45–54 · 55+**. Faixas de 5 anos onde a diferença pesa mais (jovem adulto, início de
carreira e de relação) e de 10 anos depois; sempre com bastante gente em cada faixa, o que também protege a identidade.

## Amigos(as) além do grupo, e bloqueados (valem além da noite)

- **Amigos(as):** você gera um convite por link (`#amigo=...`, uma pessoa só, vale 24 h). Quem abre e aceita vira amigo(a) nos
  dois sentidos e pode ser escolhido(a) para fazer esquema, como quem é do mesmo grupo. Qualquer um remove quando quiser.
- **Bloqueados:** valem para os dois lados, em qualquer noite (o apelido muda, o aparelho não: guardamos só o hash), até quem bloqueou
  desbloquear. Nenhum vê o outro como pessoa, nem dá esquema, apresentação ou grupo; bloquear desfaz a amizade. A pessoa bloqueada
  não é avisada e não vê nada. Só **quem bloqueou** recebe o aviso "pessoa bloqueada por perto" e a vê **em cinza** no mapa (foto
  única em preto e branco, clara, faixa "🚫 Bloqueada"); ao tocar, só há **Desbloquear**. Lista em Eu › Bloqueados.
- Guardado em `contatos.json` (pasta de dados), só com hashes e a foto pequena de quem foi bloqueado.

## Em esquema: só você e a pessoa no mapa

Enquanto há um esquema em andamento, todo o resto do radar vira **ponto** (sem foto, sem nome); só você e a pessoa do esquema
aparecem. A linha só liga no final, quando a aproximação está aceita. Na simulação, grupos e apresentações funcionam só neste
celular (as amigas "chegam" sozinhas) e há uma Esquematizadora fictícia no mapa.

## Convite para sair e grupos com amigos (versão por link)

- **Tela Grupos** (nesta ordem): convites que esperam resposta; convites que eu enviei; cartão Amigos(as); botão "Criar novo grupo"; "Chamar para sair hoje"; cada grupo de que faço parte (cor, nome, dia/hora e ponto, "Visível apenas para membros", quem está, configurações, WhatsApp, Trocar link / Sair / Encerrar). O "⋯" do grupo abre: chamar o grupo para sair, chamar amigos(as), atualizar foto, ver o ponto no mapa.
- **Criar grupo com amigos**: no formulário dá para marcar amigos(as) que estão no app. Eles recebem o convite direto (aviso `gconv`) e respondem "Entrar no grupo" ou "Hoje não" (entrar não precisa de aprovação). Os demais entram pelo link do WhatsApp, como antes. Quem tem permissão de convidar (criador, ou todos se o grupo permitir) também chama amigos depois, pelo grupo.
- **Convidar pra sair** (`/v1/saida/*`): ao tocar num lugar ou num ponto vazio do mapa (Aqui), aparece "🚪 Convidar pra sair". Escolhe-se o horário, amigos(as) e/ou um grupo fixo (todos os membros). Cada convidado recebe um aviso (`sai`, também por Web Push com a tela apagada) e um cartão na aba Grupos com **Aceitar** ou **Hoje não**. Quem convida vê só quem aceitou (apelido); "Hoje não" não gera aviso. Só dá para chamar amigo(a) ou gente de grupo em comum, nunca bloqueados.
- **Link no WhatsApp**: todo convite tem um link `#saida=...` para quem ainda não está no app (ou não é amigo). Quem abre vê quem chamou, o lugar e a hora, e responde Aceitar / Hoje não.
- Tudo só na memória; o convite some 6 h depois do horário. Limites: 5 convites abertos por pessoa, 30 convidados.

### Foto padrão, convites para quem está fora do app e parceiro(a)

- **Foto padrão para amigos**: a foto que a pessoa tira ao abrir o app no dia (a mesma foto da noite) é guardada no servidor, ligada ao aparelho, como foto padrão. Ela **só aparece para amigos(as), para membros dos mesmos grupos e em convites** (nunca no radar nem para estranhos) e vale até a próxima foto. Na hora de sair, com o app ativo, o app já pede a foto nova do dia, e ela atualiza amigos e grupos. Nos grupos a foto do dia vale mais que a padrão; sem nenhuma das duas, aparece um ícone.
- **Convites chegam mesmo com o amigo fora do app**: convites para grupo e para sair são ligados ao aparelho (não ao apelido do dia). Se a pessoa não está com o app aberto, recebe o aviso no celular (Web Push, se ativado) e o cartão aparece na aba Grupos quando ela abrir. A aba Grupos mostra um número com os convites pendentes e os pedidos de entrada nos seus grupos.
- **Parceiro(a)**: quem tem perfil de casal marca, em Amigos(as), qual amigo(a) é o seu parceiro(a) (só um). Só vale como casal confirmado quando os dois marcam um ao outro. O parceiro(a) confirmado já vem marcado ao criar um grupo ou chamar para sair.

## Locais: reivindicar, aba "Local" e edição depois do pagamento

- **Aba discreta "🏢 Local"** no topo do app, em qualquer tela (inclusive antes do cadastro). Abre o **radar de locais** (até 1 km, do mais perto ao mais longe, com "Credenciado" ou "Sem dono ainda"), o campo **Marcar meu local** (nome + posição do GPS, abre o painel já preenchido) e o **acesso**: Entrar, Registrar e Acessar meu painel (`/v1/dono#entrar`, `#criar`, sem hash).
- **Reivindicar este local**: botão na ficha de cada local sem dono e no radar de locais. **Não exige estar perto**: o que libera o resto é o pagamento do plano. Abre o painel já buscando o local (`#claim=<id>&n=<nome>`). A conferência final continua sendo do dono do app.
- **Edição só depois do pagamento**: nome e posição só podem ser corrigidos com o plano ativo (ou na tolerância de 3 dias). Antes do pagamento ou com o plano vencido, `/v1/dono/editar` responde 402 e o painel mostra o aviso e trava o campo e o botão. Cadastrar o local e reivindicar continuam livres.

### Cupom de 100% de desconto (uso único)

- O **dono do app** gera cupons no painel de administração (`/v1/admin`, cartão "Cupons"): plano fixo ou qualquer plano mensal, dias de uso (1 a 366), nota (para quem) e, se quiser, validade do código. O código tem o formato `EO-XXXXXXXX` (sem letras que se confundem), vale **uma vez só** e pode ser cancelado enquanto não for usado. A lista mostra quem usou e em qual local.
- O **dono do lugar** digita o código no painel (`/v1/dono`, "🎟️ Tenho um cupom"): em local **já aprovado** o plano vale na hora e libera a edição, a marca e o QR; em **pedido de reivindicação ou local novo** (ainda pendente) o cupom fica reservado e o plano vale **assim que o dono do app aprovar**. Só o dono do lugar resgata (gerente não).
- Cupom de plano de festa só vale em local com a festa (data) cadastrada. Cupom sem plano fixo usa o plano escolhido pelo dono (ou o Presença). Resgatar com plano ativo soma dias.
- 5 códigos errados seguidos bloqueiam novas tentativas daquela conta por 10 minutos.

## Esquematizar: apresentar um amigo(a) (versão por link)

Quem entra no sistema só para fazer esquema para outra pessoa (pode ser casado(a) ou namorando) escolhe **Esquematizar**
no cadastro. Esse perfil:
- **Aparece no radar** pelas regras normais de visão (distância, borrão do GPS), só com a foto pequena e a marca
  **🤝 Esquematizadora**; **não pode ser clicada** (sem esquema, sem fotos, sem apresentação) e nunca é candidata.
  Não tem perfil de paquera (só idade, para o 18+).
- **Vê só a foto pequena** de quem combina com o AMIGO escolhido: sem nome, sem idade, sem dados.
- Só tem uma função: **conectar duas pessoas**. Escolhe o amigo(a) (alguém do mesmo grupo, no app agora), aponta uma
  pessoa e escreve uma frase ("Minha amiga quer ficar com você").
- Pode **mudar o cadastro** a qualquer momento para entrar e fazer esquema para si.

**Qualquer pessoa do app** também apresenta: na ficha de alguém, "Apresentar um amigo(a)".

Regras do pedido:
1. **Nada chega à pessoa apontada antes de o amigo autorizar.** O amigo recebe o pedido em Interesses, com a foto pequena
   de quem foi apontado e a frase, e decide. Recusar ou deixar passar é silêncio (quem apresentou não sabe qual dos dois).
   O pedido vale 10 minutos.
2. Autorizado, vira um interesse do amigo na pessoa, marcado "apresentado por X" e com a frase. A pessoa responde como
   em qualquer esquema ("Também quero" ou "Agora não"). **Só recebe se o perfil dela também combina com o do amigo.**
3. Se ela quiser, vale tudo o que já vale num esquema (a aproximação só liga com o sim dela).
4. **Quem recebeu pode recusar o amigo e escolher quem o apontou** ("Prefiro [quem me apresentou]"). O interesse sai para
   quem apontou, que responde como em qualquer esquema. O amigo **não fica sabendo**: para ele o interesse só acaba no
   fim do prazo. Só vale se quem apontou também está disponível para esquema (pessoa comum no radar que combina com
   quem recebeu e está perto); quem entrou como Esquematizar não tem perfil de paquera, então a opção não existe.
   Vale uma vez por apresentação.
5. Limites: 6 pedidos por noite por quem apresenta; 3 pedidos esperando cada amigo.

Limites: 3 esquemas ativos, 12 por noite. Roupa ("como me reconhecer") e ponto só aparecem depois do aceite.

## Apresentar pessoas (consensual)

- A vê alguém (T) no radar e quer apresentar um amigo (B) da sua galera.
- A pede; **B recebe "Pedido de apresentação" e decide**. Nada chega a T antes de B autorizar.
- Autorizado, T recebe um esquema de B com a marca "Apresentado por A" e a frase escolhida.
- Só amigos individuais (não casal) podem ser apresentados. B não precisa estar no radar de A (o pedido vai pela galera),
  mas precisa ver T para que o esquema saia.

## Casal

Cada um tem seu perfil; ligam os perfis lendo o código do par. No radar aparecem juntos; quem manda esquema escolhe
"com o casal", "só com ela" ou "só com ele". Em casal, quem responder primeiro decide pelos dois.

## Locais

- Casas credenciadas: QR da noite (gerado pelo gerente), painel do gerente, ajuste do tamanho do lugar.
- Pontos avulsos: qualquer um cria a até 50 m; entra-se direto a até 100 m; fica fixo depois de duas entradas.
- Mapa: contagens anônimas (abaixo de 10 não mostra número), quem está indo, "avise quando encher".

## Segurança e moderação

- Denunciar (assédio, insistência, perfil falso/menor) — leva só apelido da noite e marca do aparelho; bloqueia junto.
- Bloquear — os dois somem um do outro pela noite toda.
- Na conversa do encontro: **Avisar alguém de confiança** (texto pronto) e **Ligar 190** sempre no topo; depois de 1 h,
  "Está tudo bem?". No dia seguinte: "Foi tranquilo?" com denúncia de um toque.
- "Sair do radar até as 06:00" em Eu › Segurança.

## Ferramentas de teste

Simulador de aglomeração, último erro e registro da conexão ficam fora do fluxo comum: aparecem só no build de debug ou
depois de 7 toques na versão (Eu › Segurança e ajustes › Sobre).

## Liberação sob pedido com 100% de desconto

No painel do dono do app (`/v1/admin`), cada pedido de reivindicação pendente tem o botão **Aprovar com 100% de desconto**, com escolha do plano e dos dias. O local é aprovado e o plano fica ativo na hora, sem cobrança e sem cupom (`POST /v1/admin/conta/aprovar?cid&gratis=1&plan=&dias=`). Planos de festa exigem a data cadastrada; sem ela nada muda (400). Na lista de planos ativos aparece "(100% de desconto)".

## Endereço do local

No painel do dono, o local é achado pelo **CEP** ou pela **cidade + estado** (rua opcional): `GET /v1/dono/endereco?rua&cidade&uf` devolve `{end, lat, lng}` (OpenStreetMap). Depois a pessoa confere e toca no ponto exato do mapa.

## Festa: divulgação 15, 30, 45 ou 60 dias antes

O dono do app define, por local, quantos dias antes a festa aparece no mapa (15, 30, 45 ou 60). No painel `/v1/admin`: campo "Divulgar a festa N dias antes" ao aprovar com 100% de desconto, ou o botões "Divulgar N dias antes" nos planos ativos (`POST /v1/admin/pago?id&plan&antes=60`). Sem valor, vale o padrão do plano.

## Mapas sem travas

No app, o mapa pode ser arrastado sem limite de distância; os lugares são buscados em volta do ponto que o mapa mostra (não só em volta de você). No mapa de criação do local (painel do dono): um dedo arrasta, dois dedos fazem zoom contínuo (pinça), a roda do mouse também, e um toque marca o ponto exato. Zoom de 2 a 21.

## Selo de local/festa pago visto de longe

Local ou festa com plano (e o que tem data) não encolhe com o zoom: vira um selo redondo em tamanho padrão (logo, nome, data). Quando vários ficam perto, os selos se afastam sem se cobrir e cada um é ligado por uma linha ao ponto exato do local (marcado por um pontinho). Perto o bastante, volta a ser o retângulo normal.

## Convite de festa

Convidar a partir de uma festa paga (com data) cria um convite de festa: o servidor confere e leva no convite o nome, a data/hora, o lugar e a marca (cor e logo) (`/v1/saida/new?pid=<festa>`). O texto do WhatsApp/copiar traz nome e data. Quem recebe vê o cartão (logo, nome, data, hora) e "Ver no mapa do app". **Aceitar e agendar**: a festa fica destacada (contorno irradiando) no mapa, entra na contagem de quem vai e dá para salvar na agenda do celular (.ics). O convite de festa vale até 6 h depois do fim da festa (e pode ser feito até 200 dias antes).
