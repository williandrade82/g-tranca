# Plano: identidade do jogador online, Perfil e incentivos

Status: **proposta escrita em 30/12/2026 e revista em 31/12/2026. Fase 1 concluída e aprovada em celular em 31/12/2026**; fase 2: histórico no ar e
login com Google **aprovados em celular em 31/12/2026** (falta o client OAuth da versão da loja). Fase 3 **concluída**, em duas
entregas: **1** Perfil novo, nome e foto (PR 68, **aprovada em celular em 01/01/2027**); **2** excluir a conta no app (PR 69, **aprovada em celular em 01/01/2027**). Fase 4 **concluída**, em duas entregas: **1** nível e ranking (PR 70, **aprovada em celular em 01/01/2027**); **2** página do amigo (PR 72, **aprovada em celular em 01/01/2027**). Fase 5 **concluída**, em três entregas: **1** encontrar amigos (PR 73); **2** missões (PR 74); **3** avisos com o app fechado (PR 75), **todas aprovadas em celular em 02/01/2027**. **Antes do `.aab`:** denúncia de jogador e termos de uso (§18.14, branch `feat/denuncia-termos`). Direção aprovada pelo usuário; as decisões em aberto
(seção 3) são respondidas antes da fase que depende de cada uma.

Este plano complementa o [plano-online.md](plano-online.md) (arquitetura) e o [plano-xp.md](plano-xp.md) (desempenho).
Ele não altera regra do jogo, jogo offline nem multijogador local (§16). As regras de conta, amigos e nível entram em
`definition.md` (§18) e as telas em [telas-app.md](telas-app.md), sempre **antes** do código de cada fase.

## 1. Objetivo

1. Entrar no online de forma fácil e segura, sem perder a conta por esquecer a senha.
2. Reunir no Perfil quem o jogador é no aparelho e no online.
3. Dar motivos para voltar todo dia e para jogar com amigos: nível, ranking semanal, comparação e missões.

## 2. Decisões tomadas

| # | Decisão | Origem |
|---|---|---|
| D1 | **A sessão online continua vencendo com 24 h sem uso.** É proposital: incentiva o uso diário, sobretudo durante a avaliação no Google Play. Nenhuma fase deste plano muda esse prazo. | Usuário, 30/12/2026 |
| D2 | Moedas, inventário e XP **locais e online continuam separados** e nunca se somam. | §18.5, §18.6, plano-xp |
| D3 | O **ranking é só entre amigos**, sem placar público. | Usuário, 30/11/2026 |
| D4 | O ranking usa só dados que o **servidor** apurou, nunca números enviados pelo app. | plano-xp, "Fronteira de confiança" |
| D5 | O jogo offline e o por perto continuam funcionando **sem conta**. | §18.1 |
| D6 | **A1:** sessão de conta vencida mostra "Sua sessão terminou. Entre de novo"; nunca vira convidado sozinha. | Usuário, 31/12/2026 |
| D7 | **A2:** o convidado mantém as 24 h e é avisado **durante o uso** para criar uma conta. | Usuário, 31/12/2026 |
| D8 | **A3:** conta com e-mail não confirmado joga normalmente. Recuperar a senha já confirma o e-mail. | Usuário, 31/12/2026 |
| D9 | **20% do limite de e-mails** (20 de 100 em 24 h) fica reservado para os códigos. | Usuário, 31/12/2026 |
| D10 | **O pacote da loja (`.aab`) só sai no final do plano.** Entre as fases, só o APK de teste (Tranca-Bot Dev). | Usuário, 31/12/2026 |
| D11 | **A4:** o nome é **um só**. Trocar no Perfil troca o da conta; ao entrar numa conta, o Perfil recebe o nome dela. | Usuário, 31/12/2026 |
| D12 | **A5:** o amigo vê nome, foto, nível, estrelas, jogos, vitórias e os confrontos **entre os dois**. | Usuário, 01/01/2027 |
| D13 | **A6 (nível):** valores da seção 7, com jogo de alvo menor que 1.000 valendo metade e os limites contra abuso (§18.11). | Usuário, 01/01/2027 |
| D14 | **A6 (missões):** 1 jogo no dia, 100 moedas; 2 jogos com um amigo na semana, **10 boosters**; 3 canastras limpas na semana, 200 moedas (§18.12). | Usuário, 01/01/2027 |
| D15 | **A7:** haverá avisos com o app fechado. O usuário cria o projeto no Firebase. | Usuário, 01/01/2027 |

## 3. Decisões em aberto

A coluna "Proposta" é a recomendação, não uma decisão.

| # | Pergunta | Proposta | Antes da fase |
|---|---|---|---|
| — | Nenhuma no momento. | | |

## 4. O que já existe (conferido no código em 30/12/2026)

| Assunto | Situação |
|---|---|
| Login por e-mail e senha | Pronto (`EmailAccounts.kt`, tela 3.22). Sem confirmação de e-mail e sem recuperação pelo jogador. |
| Login com Google | O servidor já valida o ID token (`POST /api/lobby/accounts/google`). Falta a tela no app e configurar `GOOGLE_CLIENT_ID`. |
| Convidado | Pronto. A carteira passa para a conta no primeiro login se ela ainda não tem carteira (§18.5). |
| Sessão | 24 h sem uso (`Support.kt`, `ttlMs`). Ao receber 401, o app cria um convidado novo sem avisar (`OnlineAccount.callWith`). A consulta automática de convites (`OnlineInviteWatcherViewModel`) passa pelo mesmo caminho: a troca pode acontecer sem o jogador tocar em nada. |
| Dados da conta no aparelho | Só id, nome e token (`OnlineGuest`). O e-mail não é guardado. |
| Sair da conta | `telas-app.md` diz que fica na tela 3.21, mas **não há botão no app**: `OnlineAccount.forget()` existe e ninguém a chama. |
| Nome da conta | Fixado no cadastro. Não há rota para trocar. |
| Excluir conta | Link para o site; a exclusão é manual, em até 30 dias. |
| Amigos | Código, pedidos, presença, convite de mesa e aviso dentro do app (§18.9). Só conta por e-mail (`requireEmailAccount`). |
| Desempenho online | Médias do Médio e do Difícil e estrelas, por conta (`xp_online`). Só conta por e-mail. |
| Ranking | Tela 3.21b, ordenada por estrelas, Difícil e Médio. |
| Histórico online | **Não existe.** O servidor não guarda vitória, parceiro, adversário nem placar. |
| Envio de e-mail | Pronto no `admin-api` (SMTP, modelos, limite de 24 h, gatilhos), voltado a campanhas e avisos. |

## 5. Fases

| Fase | Entrega | Critério de aceite |
|---|---|---|
| **1. Conta segura** | confirmar e-mail, recuperar e trocar a senha, sair, fim de sessão claro | quem esqueceu a senha volta sozinho, com a mesma carteira |
| **2. Google e histórico** | "Continuar com Google" e registro dos jogos online | entrar com Google em celular real; cada jogo terminado aparece uma única vez no histórico |
| **3. Perfil novo** | cartão do jogador, conta online e preferências | nome trocado no Perfil aparece para os amigos e na próxima mesa |
| **4. Nível e comparação** | nível que só sobe, ranking semanal, página do amigo | dois celulares veem os mesmos números; a semana vira na data certa |
| **5. Trazer de volta** | link e QR de amigo, jogou há pouco, missões e avisos | convite recebido com o app fechado abre a mesa certa |

O histórico entra cedo de propósito: o passado não se recupera, e as fases 4 e 5 dependem dele.

### Fase 1: conta segura

**Entregas, nesta ordem** (branch `feat/conta-segura`):
1. **Limite por IP (no ar desde 31/12/2026):** entrada própria do túnel no proxy (`8087`), com o endereço real de cada pessoa.
   Limite de **600 pedidos por minuto por casa** (vários celulares no mesmo Wi-Fi) e 120 por jogador.
2. **Fim de sessão e Sair da conta (servidor no ar desde 31/12/2026; app na próxima versão):** só app, exceto a rota de sair (`DELETE /api/lobby/session`). Inclui o aviso ao convidado.
3. **Códigos no servidor (no ar desde 31/12/2026):** rotas `accounts/email/me`, `recover`, `reset`, `confirm/request`, `confirm` e `password` em `/api/lobby`;
   o lobby pede o envio ao `admin-api` (`ADMIN_API_URL`). No cluster falta o `k8s-ops` definir essa variável e liberar
   lobby → admin-api na NetworkPolicy; no ambiente publicado (Compose) já está.
4. **Telas (app, na próxima versão):** recuperar, confirmar e trocar a senha (`docs/telas-app.md` 3.21 e 3.22).

**Servidor (`online-backend-dev`)**
- Migração nova no lobby: `email_confirmado_ms` em `conta_email` e uma tabela de códigos (conta, finalidade, **hash** do
  código, validade, tentativas). Contas antigas começam como não confirmadas.
- Código de 6 números, válido por 15 minutos, uso único, no máximo 5 tentativas. Um código novo invalida o anterior.
- Rotas: pedir confirmação, confirmar, pedir recuperação, redefinir com código, trocar a senha estando logado e sair
  (invalida só o token deste aparelho).
- "Esqueci a senha" responde **sempre a mesma coisa**, exista ou não a conta, para não revelar quem está cadastrado.
- O **cadastro continua respondendo "Esse e-mail já tem uma conta"**, como pede a §18.1. Ou seja, ainda dá para descobrir
  por ali se um e-mail tem conta: é um risco já aceito (`seguranca-pendencias.md`, 02/11/2026). A resposta igual evita
  abrir um segundo caminho; não promete sigilo completo.
- Redefinir a senha encerra todas as sessões e confirma o e-mail.
- Limites por conta, por IP e por hora para pedir códigos.

**Envio do código**
- É mensagem de serviço: sai mesmo para quem se descadastrou das novidades e não leva link de descadastro.
- Precisa da **reserva no limite de 24 h do SMTP** (D9), para uma campanha não impedir a recuperação de senha.
- O código não pode ficar em texto puro na fila `evento_email` nem aparecer em log, histórico de envios ou console. O
  lobby chama uma **rota interna do `admin-api`**, que envia na hora, como o e-mail de teste, e só conta a vaga do limite.
- **Não pode depender do botão que liga e desliga os envios no console:** hoje, desligar para a fila inteira
  (`claimNext`). Os códigos continuam saindo com as campanhas desligadas. Sem SMTP configurado ou com o provedor fora do
  ar, o app diz que não foi possível enviar agora, sem revelar se a conta existe.

**App (`android-ui-dev`)**
- Tela 3.22: **Esqueci a senha**, código, nova senha e botão para mostrar a senha.
- Botão **Sair da conta**, com confirmação.
- Fim de sessão conforme D6 e D7. O 401 de uma conta (`E_` ou `G_`) deixa de criar convidado.
  - Vale para **toda** chamada, inclusive as automáticas (convites, amigos, saldo): nenhuma delas pode trocar a conta
    por um convidado. O aviso aparece uma vez só, mesmo com várias chamadas falhando juntas.
  - Sessão encerrada pelo operador no console (§18.7) mostra o **mesmo aviso**: o app sabe pelo id que era uma conta, sem
    código novo no servidor. Resolve a pendência de 03/11/2026 (`OnlineAccount.kt`, `callWith`).
- Guardar no aparelho o **e-mail da última conta**, só para preencher a tela Entrar. Nunca a senha. **Sair da conta** o
  apaga. Conferir se a política de privacidade precisa citar esse dado.
- Convite para criar conta depois da primeira partida online do convidado.

**Testes:** código vencido, errado, repetido e usado duas vezes; resposta igual para e-mail inexistente; sessões
encerradas após a troca; sessão vencendo com 24 h exatamente como hoje; consulta automática com sessão vencida não troca
a conta; sessão encerrada pelo operador mostra o aviso; código enviado com as campanhas desligadas.

### Fase 2: Google e histórico

**Login com Google**
- Tela de entrada com três opções: **Continuar com Google**, **Entrar com e-mail** e **Jogar como convidado**.
- App com Credential Manager. Com a sessão de 24 h (D1), voltar vira um toque, sem digitar senha.
- Separar **conta** de **método de login**: uma conta pode ter Google e senha.
- **União de contas:** só quando o e-mail da conta existente está **confirmado** e o Google também o declara verificado.
  Sem isso, alguém poderia cadastrar antes o e-mail de outra pessoa e ficar com acesso à conta dela.
  **Como ficou (31/12/2026, §18.1):** une sozinho só com o e-mail confirmado e **garantido** pelo Google (Gmail ou
  organização); nos outros casos pede a senha da conta ou cria outra. Vínculo em `lobby.conta_google` (V11).
- Se as duas contas já existem, com carteiras próprias, **não unir sozinho** nem somar saldos: o jogador escolhe qual usar.
- Trocar as checagens "só `E_`" por "é conta" em amigos, XP e app (`FriendRegistry`, `MatchSession.reportXp`, Perfil e
  Estatísticas).

**Histórico de jogos online**
- Ao terminar, o `game-service` envia ao lobby um resumo: id do jogo, início e fim, modo, regras, alvo, placar, motivo do
  fim e, por assento, conta ou robô, lado, resultado e abandono.
- Idempotente pelo id do jogo, como `xp_online_jogo`. Falha no envio nunca atrasa o fim da partida.
- **O resumo não pode se perder.** O relato de XP tenta 4 vezes em cerca de 20 segundos e desiste, o que não serve aqui:
  nível, ranking e missões saem do histórico. O resumo fica **gravado até o lobby confirmar** e é reenviado depois de
  queda ou reinício. **Onde grava (31/12/2026):** numa fila própria no mesmo Postgres dos outros serviços (schema `game`,
  tabela `resultado_pendente`), apagada quando o lobby confirma. O jogo não depende do banco: com ele fora do ar, a mesa
  funciona e o resumo espera na memória até conseguir gravar ou entregar.
- **Pendente com o `k8s-ops`:** no Kubernetes, dar ao `game-service` `DB_URL`, `DB_USER` e `DB_PASSWORD` e liberar a rede dele
  até o Postgres. Sem `DB_URL` o serviço funciona, mas perde na queda os resumos ainda não entregues.
- **Teste:** lobby fora do ar no fim do jogo e `game-service` reiniciado antes do envio; o jogo aparece uma única vez.
- Quem abandonou fica com derrota; o robô que assumiu não conta como jogador. Mesa encerrada pelo operador não conta
  para ninguém.
- Não guarda cartas nem jogadas. Prazo: 12 meses de detalhe e totais permanentes (§18.10).
- **Tela:** a lista **Meus jogos online** (3.21e) foi adiantada da fase 4, para dar como conferir o registro no celular.

**Privacidade:** atualizar a política ([docs/loja](loja/politica-de-privacidade.md) e site) e o formulário de segurança
dos dados do Play **antes** de publicar a versão com Google e histórico.

### Fase 3: Perfil novo

A tela 3.6 passa a ter três partes:

1. **Cartão do jogador:** foto, nome, cor, nível, estrelas e código de amigo com **Copiar** e **Compartilhar**.
2. **Conta online:** como entrou, e-mail confirmado ou não, saldo online, trocar a senha, sair e excluir.
   - Sem conta: só **Entrar / Criar conta** e uma frase com as vantagens.
   - Sem internet: últimos dados lidos com "Sem conexão"; o resto do Perfil funciona normalmente.
3. **Preferências:** sons, velocidade, tour, ações impedidas, fotos, Wi-Fi, cor do baralho e Minhas regras.

- **Nome e foto:** rota nova para trocar o nome, com limite de frequência e a mesma limpeza de texto do cadastro. Trocar
  no meio de uma partida só vale na próxima mesa. Remover a foto no Perfil também a remove no servidor.
- **Excluir conta no app** (entrega 2, regras em §18.1; a conta de convidado e a bloqueada seguem pelo site): pede a senha ou o Google de novo, explica o que se perde e não pode ser desfeito. Apaga dados
  no lobby **e** na economia, encerra sessões e desfaz amizades; no histórico dos outros aparece "Jogador removido" (em
  `lobby.jogo_online_assento`, limpar `conta_id` e trocar `nome`; apagar a linha em `lobby.jogo_online_total`; apagar o vínculo em `lobby.conta_google`, por `conta_id`). O
  caminho pelo site continua, por exigência do Google Play.
- Moedas e XP locais e online aparecem com rótulos claros, nunca somados (D2).

### Fase 4: nível e comparação

- **Nível por experiência** (seção 7), ao lado das estrelas. As estrelas medem qualidade e podem cair; o nível só sobe.
- **Ranking** (3.21b) com três abas: **Semana** (experiência da semana), **Desempenho** (o atual) e **Vitórias**.
- **Semana:** de segunda 00:00 a domingo, horário de Brasília, pelo relógio do servidor. Guardar o resultado da semana
  anterior para mostrar o pódio.
- **Página do amigo:** nível, estrelas, confrontos diretos, jogos e vitórias como dupla e **Convidar para a mesa**.
- Vitórias aparecem com o número de jogos; percentual só a partir de 10 jogos.
- **Moedas não entram no ranking**, porque o ganho diário distorce a comparação.

### Fase 5: trazer de volta

> Em três entregas: **1** encontrar amigos (PR 73); **2** missões (PR 74); **3** avisos com o app fechado (§18.13,
> Firebase Cloud Messaging, PR 75). **Aprovadas em celular em 02/01/2027** (APK `5a183810`).

- **Link e QR de amigo:** abre o app no pedido de amizade; sem o app, leva à loja. O pedido ainda precisa ser aceito.
- **Jogou com você há pouco:** lista das últimas mesas, com **Adicionar**. Inclui opção de não aparecer nela.
- **Presença:** "em partida" além de "online".
- **Bloquear jogador:** impede pedidos e convites. Necessário antes de facilitar o contato entre desconhecidos.
- **Missões e conquistas** (seção 8).
- **Avisos com o app fechado:** convite de mesa, pedido de amizade e, no máximo, um lembrete diário. Cada tipo pode ser
  desligado. O registro do aparelho pertence à **conta**, não à sessão: com 24 h de prazo, um aviso preso à sessão nunca
  chegaria a quem parou de jogar. Sair da conta apaga esse registro.

## 6. O que as 24 h exigem do resto do plano

- Histórico, nível, ranking, missões e amigos ficam sempre ligados à **conta**, nunca ao token.
- Voltar precisa ser rápido (Google ou e-mail já preenchido); senão o prazo afasta em vez de trazer.
- O ganho diário, as missões e o ranking semanal são o motivo para voltar; o fim da sessão sozinho não é uma recompensa.
- Uma partida em andamento não pode ser interrompida pelo vencimento: confirmar com teste na fase 1.
- Rever D1 depois da avaliação do Google Play, com os números de retorno em mãos.

## 7. Nível por experiência (valores fechados em 01/01/2027, D13; a regra completa está em `definition.md` §18.11)

| Situação, por jogo online terminado | Pontos |
|---|---|
| Terminar o jogo | 50 |
| Vencer | +30 |
| Cada outro humano na mesa | +10 |
| Primeiro jogo do dia | +20 |
| Abandonar | 0 |

- Tabela no servidor e recompensa visual por faixa de nível (moldura, título). **Nenhum nível dá vantagem na mesa.**
- **Contra abuso:** jogo só com robôs vale metade; número máximo de jogos pontuados por dia; duração mínima; repetição do
  mesmo par no 1×1 passa a valer menos no mesmo dia.

## 8. Missões (valores fechados em 01/01/2027, D14; a regra completa está em `definition.md` §18.12)

| Missão | Prazo | Recompensa online |
|---|---|---|
| Termine 1 jogo online | Dia | 100 moedas |
| Termine 2 jogos com um amigo | Semana | 10 boosters |
| Faça 3 canastras limpas | Semana | 200 moedas |

As recompensas passam pelo livro-razão da economia, com id único por missão e período, para nunca pagar duas vezes. A
missão de canastras exige contagem no `game-service`; as outras duas saem do histórico.

## 9. Segurança e privacidade

- Pendências de [seguranca-pendencias.md](seguranca-pendencias.md) que pesam mais com este plano:
  - ~~`APP_SIGNING_KEY` vazia no ambiente publicado~~ **Resolvida em 01/01/2027.**
  - "Encerrar sessões" sem efeito visível no app (`OnlineAccount.callWith`): resolvida na fase 1.
  - ~~Limite próprio para tentativas de código de amigo~~ **Resolvida** na fase 5, entrega 1.
  - Cadastro sem confirmação de e-mail: a fase 1 reduz o risco.
- `docs/google-secrets/` não pode ir para o repositório nem para o app. O app usa só o client ID, que é público.
- O nome aparece para outras pessoas: avaliado em 01/01/2027: o bloqueio entrou na fase 5; a denúncia e os termos de uso, em §18.14 (decidido pelo usuário em 02/01/2027: uma pessoa da equipe decide tudo, com aviso por e-mail no máximo uma vez por dia).
- Todo achado não corrigido na hora vai para o registro de pendências.

## 10. O que depende do usuário

| Item | Para a fase |
|---|---|
| ~~Apontar o endereço da API no túnel da Cloudflare para `http://localhost:8087`~~ **Feito em 31/12/2026** | 1, antes dos códigos |
| ~~Conferir a cota de e-mails da Cloudflare~~ **Conferido em 31/12/2026:** 200 por dia; o console continua em 100 por dia | 1 |
| Criar o client OAuth **Android** no Google Cloud, com o SHA-1 da chave de assinatura do Play (pacote `br.com.funnyandplay.trancabot`) e **outro** para o APK de teste (pacote `br.com.funnyandplay.trancabot.dev`, SHA-1 de debug). O login da versão da loja só se testa com um build assinado pelo Play (teste interno) | 2 |
| Informar `GOOGLE_CLIENT_ID` no ambiente publicado | 2 |
| Atualizar o formulário de segurança dos dados no Play Console | 2 e 5 |
| Preencher `APP_SIGNING_KEY` no ambiente publicado, com a mesma chave usada no app, e conferir antes que as versões em uso já assinam os pedidos | antes da 4 |
| Criar o projeto Firebase e gerar o `google-services.json` | 5 |
| Passar o **SHA-256** da assinatura do app no Play Console, para o link de amigo abrir direto na versão da loja (`online/site/public/.well-known/assetlinks.json`; hoje só o APK de teste está lá). Sem ele, o link abre a página do site, que tem o botão **Abrir no Tranca-Bot** | antes do `.aab` |

## 11. Como cada fase é executada

1. Responder às decisões em aberto da fase.
2. Atualizar `definition.md` (§18) e `telas-app.md`; corrigir nesta passagem o que tiver divergido.
3. Servidor com testes (`online-backend-dev`); console, se precisar (`admin-console-dev`); implantação só por `k8s-ops`.
4. **Servidor publicado antes do app**, aceitando a versão anterior (§18.8). Campos novos sempre opcionais.
5. App com testes (`android-ui-dev`), depois teste em **dois celulares reais**.
6. Uma branch e um PR por fase, ou por metade de fase quando ficar grande (a fase 2 tem duas metades independentes).

Os documentos que divergiam do código (`telas-app.md` 3.21 e 3.22, `definition.md` §18.1) foram corrigidos em 31/12/2026.

## 12. Fora deste plano

- Ranking público, temporadas com prêmio, clubes e bate-papo livre.
- Compra de moedas com dinheiro real (§14.6 proíbe).
- Unir carteiras ou XP locais e online.
- Mudar o prazo de 24 h da sessão (D1).
