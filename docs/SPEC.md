# EsquemaOn: spec v1 ("o app é a amiga")

Status: arquitetura confirmada. Sem código ainda.

## 0. Arquitetura
- **Sem servidor e sem VPS.** Tudo acontece entre celulares, por Bluetooth e repasse em malha (base: TunnelBox).
- **Lugar = grupo:** o QR da entrada do evento gera a chave da malha daquela noite. Só quem leu o QR entra. A chave muda a cada noite.
- **Presença:** quem está por perto e no mesmo lugar aparece na lista pelo Bluetooth e pelo repasse.
- **Interesse, aceite e encontro:** trafegam como pacotes cifrados de ponta a ponta, repassados pela malha.
- **Sem localização:** nenhuma coordenada sai do celular. A grade mostra só "no seu raio".
- **Plataforma:** Android primeiro. iPhone fica para depois, por limite de Bluetooth em segundo plano.

## 0.2 Lugar como mapa animado
- Ao tocar em **Entrar**, a tela vira um **mapa animado** do lugar: planta simples, com as pontos principais e as bolinhas das pessoas dentro.
- O mapa é **simples e intuitivo**, no estilo de um pequeno metaverso 2D: sem avatar, sem movimento livre, só bolinhas com foto dentro de zonas.
- O lugar define:
  - **formato** da planta (retangular, em L, com área externa etc.);
  - **pontos básicos**: banheiro, palco, caixa, bar 1, bar 2, entrada, área externa, pista (pode acrescentar outros);
  - **logo da casa**, mostrada no topo da tela.
- A configuração do lugar é um **arquivo pequeno** (formato, pontos e logo em tamanho reduzido), entregue no QR code ou no anúncio do lugar. Ele não precisa de servidor.

### Posições
- As bolinhas ficam **dentro de zonas**, não em coordenadas.
- A pessoa escolhe o modo de zona, nas configurações do perfil:
  - **Manual (padrão):** ela escolhe a zona onde está ("pista", "bar 1", "fora") e pode trocar a qualquer momento.
  - **Automática:** o app usa o sinal Bluetooth de um ponto fixo do lugar (beacon ou celular da casa) para estimar a zona. Só aparece se o lugar tiver ponto fixo. Mostra apenas a zona, nunca a distância.
- Quem está em modo automático vê uma indicação discreta de "zona automática" na própria tela, para saber que pode ser localizado dentro do lugar.
- A zona não mostra distância nem posição exata, em nenhum dos modos.

### Editor do lugar
- Um editor simples, que gera o arquivo de configuração e o QR code, pode ser uma página estática. Não precisa de servidor.

## 0.1 Entrar no lugar ou ficar de fora
- O lugar aparece como **grupo** no app, com nome, data e número de pessoas dentro.
- Entrar é uma escolha: a pessoa lê o QR da entrada, ou toca em "Entrar" se já estiver no alcance do QR.
- **Dentro do lugar:** aparece na grade, recebe e envia interesses, e participa da malha da noite.
- **Ficar de fora:** não aparece para ninguém, não recebe interesses e não recebe a chave da malha. O app mostra só o nome do lugar.
- **Sair do lugar:** a pessoa pode sair a qualquer momento. Sai da grade, a chave da noite é apagada do aparelho, e os interesses pendentes são cancelados.
- Quem já saiu não volta a aparecer sem ler o QR de novo.

## 1. Entrada e idade
- Somente maiores de 18 anos. Quem não confirma maioridade não entra.
- Idade exibida em faixa (18–25, 26–35, 36–45 etc.), escolhida pela própria pessoa.

## 2. Tipo de perfil
- Escolha entre **Individual** e **Casal**.
- Cada pessoa tem perfil individual próprio: fotos, apelido, faixa de idade, frase e intenção.
- Perfil **persiste** no app e pode ser editado. As **fotos do dia somem todo dia**.

## 3. Fotos (mínimas, para a malha andar bem)
- Selfie tirada na câmera, sem galeria. Sem foto antiga.
- Tamanho máximo de **192 px no lado maior** e **9 KB** por foto, como no TunnelBox.
- Perfil tem de **1 a 3 fotos** pequenas. Cada foto é enviada em tamanho reduzido; a versão maior não sai do celular.
- Foto do dia precisa ser refeita todo dia, junto com a confirmação de interesse.

## 4. Casal
- Quem marca **Casal** indica o par. Cada perfil recebe um **ID único** e o vínculo é feito entre dois IDs.
- O convite pode ir para quem **já usa** o app ou para quem **ainda não usa**. Para quem não usa, o convite é um QR code que leva à criação de perfil.
- O vínculo só se completa quando o outro membro entra e confirma.
- Só um vínculo por pessoa.
- Se um dos dois sair, **os dois perfis voltam a ser Individuais**.
- Casal aparece na grade com a tag **Casal** e só para quem marcou interesse em casais.
- Convite pendente expira em **48 horas**.

## 5. Gênero e interesse
- Gênero autodefinido, com lista de opções e campo livre opcional.
- "Me interesso por": **Homem, Mulher, Casais**.
- O campo é **filtro interno**: nenhum outro usuário vê essa informação.
- Filtro é **mútuo**: só aparece quem tem interesse no seu perfil, e vice-versa.
- O campo **deve estar preenchido** junto com a foto do dia. Sem ele, a pessoa não entra na grade.

## 5.1 Radar do lugar
- O lugar aparece como **item de radar** quando o app detecta sinal dele por perto. O sinal pode vir de duas fontes:
  - um **anúncio Bluetooth fixo** do próprio lugar, como um pequeno beacon ou um celular da casa;
  - **pessoas já dentro**: cada celular dentro do lugar anuncia o ID da noite, então quem chega perto de um grupo já vê o nome do lugar.
- Sem nenhuma dessas fontes, o lugar só aparece por QR code.
- Ao tocar no lugar no radar, a pessoa vê: nome, quantas pessoas dentro (contagem aproximada) e o botão **Entrar** ou **Ficar de fora**.

## 6. Grade

### 6.1 Visual
- Grade interativa em movimento: cada pessoa é uma **bolinha com a foto de perfil**.
- As bolinhas flutuam devagar, em todas as direções, **sem ordem fixa**. A ordem muda a cada poucos segundos, para ninguém ficar em destaque por posição.
- A foto aparece em tamanho pequeno. Para ver bem, a pessoa toca na bolinha.

### 6.2 Ao tocar numa bolinha
- A bolinha **amplia** e se **ramifica** em três partes: outras fotos do perfil, dados do perfil (apelido, faixa de idade, frase, intenção) e o botão **Marcar interesse**.
- Ao tocar em **Marcar interesse**, a pessoa escolhe o tempo de espera (5, 10 ou 15 minutos) e confirma.
- Fechar a bolinha devolve a grade ao movimento normal.

### 6.3 Regras
- Só aparecem bolinhas de quem está dentro do lugar e perto, e que atende ao filtro de gênero, faixa de idade e intenção.
- O filtro de gênero é mútuo e interno, como já definido.
- Quem não está dentro do lugar não aparece na grade.

### 6.4 Dados da grade
- Cards com foto do dia, apelido, faixa de idade, intenção e distância em faixa ("no seu raio"), sem metros.
- Quem se mostra pode desligar a faixa de distância no próprio perfil.

## 7. Interesse
- Quem envia escolhe o tempo de espera: **5, 10 ou 15 minutos**. Pode alterar depois do envio.
- Até **3 interesses ativos** ao mesmo tempo.
- **Prova de proximidade:** o envio só é liberado se o app viu o alvo pelo Bluetooth nos últimos instantes, e se o alvo também viu o remetente. Se não, aparece "Aproxime-se para demonstrar interesse", sem revelar quem está perto.
- Quem recebe **não tem prazo**: pode recusar a qualquer momento dentro da janela e seguir usando o app.
- Depois de 3 recusas ou expirações, pode escolher mais 3, até alguém aceitar.
- Ao enviar a um casal, o pedido chega aos dois membros, que decidem **juntos**.
- Se o pacote não chega a tempo pela malha, o interesse expira.

## 8. Aceite
- O destinatário toca em **Quero conhecer**. O remetente recebe o alerta com o botão **Quero conhecer**.
- Num casal, o app sinaliza que é casal e mostra os **dois perfis**. Os dois precisam aceitar.
- Ao aceitar, o remetente **fica 1 hora sem poder enviar** novos interesses.
- Os outros interesses pendentes para a mesma pessoa somem da tela dela em até 5 minutos.

## 9. Recusa e expiração
- Mesma frase para os dois casos: **"Interesse expirado."**
- Quem se interessou nunca sabe se foi recusado ou expirou.

## 10. Próximo passo
- Após o aceite, o app vai direto para a **tela de marcar encontro**.
- Textos prontos conforme a intenção, com tom de: **educado, romântico, brincalhão, direto**. Sem contato físico em nenhuma opção.
- Campo para combinar o local, com opções fixas: entrada, balcão do bar, área externa.
- Quem escolhe o local também escolhe o tom da aproximação.
- Endereço exato e nome completo **não** são trocados nesta fase.
- A conversa não tem prazo fixo. Pode ser **encerrada 10 minutos depois** de o campo de local abrir.
- Enquanto o encontro estiver aberto, o app fica nessa tela. Ao encerrar, volta ao ciclo de interesses.

## 11. Estados de um interesse
| Estado | Quando |
|---|---|
| Enviado | Remetente tocou em "Me interessei" |
| Aceito | Destinatário (ou os dois membros, se casal) aceitou |
| Recusado | Destinatário tocou em "Não" |
| Expirado | Passou o tempo escolhido sem resposta ou sem entrega |
| Cancelado | Destinatário aceitou outro interesse |
| Encontro | Aceito e com campo de local aberto |
| Encerrado | Encontro foi encerrado; tudo apaga |

Recusado, expirado e cancelado mostram a mesma frase.

## 12. Limites de entrega (malha)
- Entrega depende de gente com o app no caminho. Lugar cheio entrega rápido; lugar vazio pode não entregar.
- Repasse tem limite diário e modo "só repassar carregando".
- Pacote com mais de 6 horas de diferença de relógio é descartado.

## 13. Segurança e privacidade
- Denúncia e bloqueio em todas as telas. Bloqueio impede novos interesses nos dois sentidos.
- Maioridade confirmada em todo perfil, inclusive em cada membro de casal.
- Interesse de gênero é dado sensível: opcional, com consentimento explícito, usado só para filtro.
- Chave do lugar muda a cada noite. Quem sai do evento perde o acesso à malha daquela noite.
- Quem tem o QR lê o tráfego do lugar, então selfies circulam só cifradas para o destinatário.
- Sem coordenadas, sem histórico em disco, sem servidor.

## 14. Fora da v1
- iPhone.
- Repasse de mensagens fora do lugar.
- Casal com mais de dois membros.

---

# 15. Revisão de 08/12 (prevalece sobre as seções anteriores)

## 15.1 Escopo
App para **barzinho, balada e show**, exclusivo para quem está no mesmo ambiente naquela hora.

## 15.2 Conversa guiada por fichas
- Sem papo furado e sem texto livre antes do aceite. Tudo é **ficha** (botão pronto): quebra-gelo, tom, ponto de encontro.
- Fichas de quebra-gelo variam conforme a intenção ("Bora pegar uma bebida?", "Tô com uma turma legal, quer chegar?", "Só passando pra dar um oi, bom show!").

## 15.3 Sem cercadinho
- Nada de "1 conversa por vez" nem pausa após aceite.
- Até **3 interesses ativos**, com **teto de envios por noite** (proposta: **12**, ou seja, 4 rodadas de 3). Valor a confirmar.

## 15.4 Revelação só no aceite
- **Descrição de roupa e ponto de encontro só aparecem depois do aceite entre os dois.**
- A grade e o mapa **não mostram zona** de ninguém. As bolinhas flutuam pela planta inteira, sem posição. Modo de zona manual/automática **removido**.
- Campo opcional **"Como me reconhecer"** no perfil da noite (até 40 caracteres, ex.: "camisa preta"). Só é enviado dentro do Rolê, depois do aceite.
- As zonas da planta servem apenas para escolher o **ponto de encontro** no Rolê.

## 15.5 Esquema de Amigo (cor roxa)
Permite apresentar o amigo solteiro que está no local, de forma leve.
1. **Vínculo de amigos da noite:** quem chega junto lê o QR de um amigo e fica ligado na noite (até 5 amigos). Vale só até a virada.
2. **Fazer esquema:** A toca na bolinha de alguém e escolhe **Fazer esquema pro [amigo B]**.
3. **B autoriza:** B recebe "A quer te apresentar a esta pessoa" com a foto do alvo, e toca **Autorizar**. Sem autorização, nada sai. Ninguém é exposto sem consentir.
4. **Apresentação:** A escolhe uma **ficha de apresentação** ("Gente boa demais", "Pessoa de confiança", "Tá solteiro(a) e paga a rodada"). Sem texto livre.
5. **O alvo recebe um interesse com selo roxo:** "Amigo(a) de [B], apresentado(a) por [A]", com a foto de B, e responde como a qualquer interesse. Recusar é silêncio.
6. **Aceite:** o Rolê abre entre **B e o alvo**. A recebe só "Esquema deu certo".
7. **Limites:** o interesse conta nos limites de **B**, não de A.
8. **Proximidade:** A precisa ter visto o alvo diretamente e B precisa ter visto A.

## 15.6 Visual: dark mode discreto
Uso à noite sem chamar atenção: sem branco puro, sem brilho forte, sem som por padrão e vibração curta.

| Papel | Cor |
|---|---|
| Fundo principal | #0D0E12 |
| Cards e blocos | #181A20 |
| Bordas sutis | #262932 |
| Destaque "ON" e botões principais | #00E676 (texto #0D0E12) |
| Destaque "Esquema de Amigo" | #7C4DFF |
| Texto principal | #F4F4F6 |
| Texto secundário | #9CA3AF |

- Verde #00E676 só no que é ação principal e estado "ON". Roxo #7C4DFF só no que envolve amigo.
- Brilho do app limitado e tela com `FLAG_SECURE` nas telas de perfil.

## 15.7 Logo
- Logo oficial: `assets/logo-esquemaon.jpg` (monograma "EO" com o "O" em verde #00E676 com brilho, e o nome "Esquema" em branco com "On" em pílula verde).
- Ícone do app: o monograma "EO". Tela de abertura: logo completo sobre #0D0E12.
- Pendente: versão em vetor (SVG) ou PNG com fundo transparente para o ícone adaptativo do Android.
- Versão com fundo transparente: `assets/logo-esquemaon-transparente.png` (1024×1024, PNG com alfa). Traz o monograma com detalhe roxo na ligação entre o "E" e o "O" (a ideia de amigo que conecta) e é a base do ícone do app. Nome em branco: só aparece em fundo escuro.
