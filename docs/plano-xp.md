# Plano: XP de desempenho

## O que é, em uma frase
Uma pontuação de desempenho (XP) por jogador, independente de vencer ou perder, que mede o quanto cada decisão dele (comprar do monte / pegar o lixo, baixar, descartar) se aproxima da melhor jogada legal disponível naquele momento, segundo a heurística do bot Médio — para destacar quem joga bem de quem erra ou joga sem motivo, sem depender da sorte da distribuição.

## Decisões do usuário (28/11/2026)
| # | Decisão |
|---|---|
| 1 | Referência da "jogada certa": a heurística do **Médio** (`MediumBot`) por agora. O **Difícil** (ISMCTS) fica como possibilidade futura, não comprometida nesta entrega — é caro (até 800 ms/decisão) e tem ruído de amostragem, então não serve para reavaliar jogadas em lote. *(Revista em 29/11/2026 — ver [Extensão 4](#extensão-4-avaliação-também-pela-métrica-do-difícil-decidido-29112026-revê-a-decisão-1): o usuário pediu para ter as duas métricas, aceitando o custo maior.)* |
| 2 | Escopo: faseado. **Offline contra robôs primeiro**, avaliar, depois multijogador local, por fim online com ranking. O usuário quer chegar a tudo, mas pediu para eu avaliar a ordem — ver justificativa abaixo. |
| 3 | Ranking entre jogadores reais só quando existir o online (depende de um placar central). Localmente, sem comparar com ninguém: cada jogador acompanha a própria evolução. |
| 4 | Na tela de estatísticas, um **gráfico de linha** mostrando os "principais momentos" da XP — ela varia a cada jogada, não é um número fixo por partida. |

**Por que faseado (offline primeiro) em vez de tudo de uma vez:** a fórmula de qualidade é nova e precisa ser calibrada observando partidas reais (ver "Validação" abaixo); mudar a fórmula depois de already existir um ranking online seria muito mais caro politicamente (jogadores veem o próprio histórico mudar de sentido). O desenho abaixo isola a avaliação da jogada numa função pura reaproveitável: cada fase só muda onde o resultado é persistido/exibido, nunca como ele é calculado — então nada do que entra agora é jogado fora nas fases seguintes.

## Fórmula (V1)

- Vale para as fases `AWAITING_DRAW` e `PLAYING` (comprar/pegar lixo, baixar, descartar). A fase de palpite da distribuição certeira (§3.6) fica **fora** da V1: é um minijogo de pontaria sobre uma quantidade oculta, não uma decisão de habilidade comparável às outras.
- Para a jogada do jogador, pontuar **todas** as ações de `legal` com a heurística do Médio (reaproveitando `meldScore`/`discardCost`/`takeScore`, já usadas por `MediumBot`/`HardBot`), numa escala comparável mesmo quando `legal` mistura baixas e descartes (como o `MediumBot.chooseAction` já faz ao decidir entre baixar e descartar).
- **Qualidade da decisão** (0 a 100) = `(pontuação da ação escolhida − pior pontuação das legais) / (melhor − pior) × 100`, limitada a [0, 100]. Se todas as ações legais empatam (só havia uma escolha real), a decisão **não entra** na média — não pune nem premia uma jogada forçada.
- Não existe uma categoria especial de "erro": um descarte que alimenta o adversário, ou deixar de baixar quando havia uma baixa claramente melhor, já cai perto de 0 nessa mesma escala — é o extremo baixo, não um caso separado.
- Cada decisão gera uma amostra `(nº do turno, qualidade)`. A sequência de amostras de uma partida é o que alimenta o gráfico de linha. A XP de longo prazo (o "nível" mostrado no perfil) é uma média acumulada das amostras entre partidas — **decisão técnica a confirmar na Fase 2**: média simples vs. média móvel (dando mais peso a partidas recentes, para refletir evolução em vez de travar no histórico antigo). Proponho média móvel; posso ajustar depois de ver os números reais.

## Onde cada parte mora

- **`:ai` (bot-ai-dev):** nova função pública, algo como `MediumBot.evaluate(view, legal, chosen): MoveQuality`, reaproveitando a pontuação interna que já existe para o `HardBot`. Não muda a decisão de nenhum bot — é só uma leitura nova da mesma régua.
- **`:data` (android-ui-dev):** novo repositório separado do `Stats.kt` (para não acoplar runs de vitória/derrota com XP) guardando o nível acumulado e os últimos N pontos de uma partida (série, serializada com kotlinx.serialization num blob da DataStore, como já se faz para outros dados compostos).
- **`:app` (android-ui-dev):** o `GameController` chama o avaliador depois de cada jogada do humano, reaproveitando a mesma `view`/`legal` que já valida a jogada (nenhuma lógica nova de validação). Tela de estatísticas ganha o gráfico de linha — atualizar `docs/telas-app.md` com o novo componente antes do código, como de costume.
- **Fase 4, multijogador local (`:net`):** cada aparelho só avalia e guarda a XP do **seu próprio** jogador — ele já tem a `PlayerView` certa para isso. Não precisa sincronizar nada entre aparelhos; "de graça" com este desenho.
- **Fase 5, online + ranking (fora desta entrega, `online-backend-dev`):** fica anotado aqui como lembrete, não como trabalho desta entrega: recalcular a XP no servidor (não confiar no valor que o cliente reporta) e um serviço/tabela de ranking central.

## Fases de entrega

### Fase 1 — `:ai`: avaliador de jogada (TDD, `bot-ai-dev`)
1. `MoveQuality` (0–100) e a função de avaliação, cobrindo: baixa clara vence descarte claro, descarte que alimenta o adversário pontua baixo, única ação legal não entra na média.
2. Testes citando o comportamento esperado por heurística (não uma seção numerada do `definition.md`, já que isto não é regra do jogo — é um critério de desempenho sobre regras existentes).

### Fase 2 — `:data`: persistência de XP (`android-ui-dev`)
1. Repositório de XP: nível acumulado (média móvel) + série da partida atual/última (capada, como `RECORDED_IDS`).
2. Peso da média móvel: **média móvel exponencial, α = 0.2 por partida** (`novoNível = nívelAnterior + 0.2 ×
   (médiaDaPartida − nívelAnterior)`), decidido e implementado em `XpRepository.kt` (`LEVEL_SMOOTHING`). Pondera as
   últimas ~5 partidas (1/α) sem deixar uma partida isolada muito boa ou muito ruim sacudir o nível de uma vez, nem
   travar no histórico antigo como a média simples faria.

### Fase 3 — `:app`: aplicar a avaliação e tela de evolução (`android-ui-dev`)
1. `GameController` grava uma amostra a cada jogada do humano (offline, bots).
2. Tela de estatísticas: gráfico de linha dos "principais momentos" da última partida + o nível acumulado. Atualizar `docs/telas-app.md` antes do código.

### Fase 4 — Multijogador local
Reaproveita a Fase 1 sem mudanças (a régua de avaliação); só precisa cada aparelho chamar o avaliador para o seu
próprio humano. ✅ feito 30/11/2026 — ver [Extensão 12](#extensão-12-fase-4--xp-na-mesa-multijogador-local-30112026)
(o ponto de captura não é o mesmo deste desenho original: a arquitetura real do multijogador só deu um
`GameController` ao anfitrião, não um por aparelho, então a avaliação roda em `GameViewModel.submit`, não dentro do
`GameController`).

### Fase 5 (depois, fora deste plano) — Online + ranking
Depende do `online-backend-dev` e de um serviço/tabela de ranking ainda não desenhados. Não iniciar sem um plano próprio.

**Decisões do usuário (30/11/2026, antes de desenhar o plano próprio):**
1. **Ranking só entre amigos** (não um placar global público) — reaproveita a lista de amigos da Fase 4 do online (`docs/plano-online.md`, "amigos e presença"), sem a moderação/exposição que um ranking global exigiria.
2. **XP unificada**: o nível em estrelas do jogador passa a combinar jogos offline, multijogador local **e** online — ao contrário da carteira de moedas (que ficou "local/online coexistem sem migrar"), aqui as três origens entram na mesma régua. Implica o servidor devolver ao aparelho o resultado de cada jogo online para entrar na mesma média móvel local (`XpRepository`), e decidir o que fazer com o jogador que troca de aparelho (carteira não migra; XP talvez devesse, pela decisão de unificar — a confirmar no plano próprio).
3. **Esperar a Fase 4 do online (amigos/presença, `docs/plano-online.md`) terminar antes de iniciar esta Fase 5** — o ranking escolhido (só entre amigos) depende dela existir. **Não propor trabalho nesta Fase 5 até o usuário pedir de novo.**

**Plano próprio (30/11/2026, escrito ao eliminar as duas dependências acima — ainda não implementado, pendente de confirmação da fronteira de confiança abaixo antes de começar):**

### Arquitetura proposta
- `online/game-service` já é o único lugar que roda a partida de verdade (já depende de `:ai`, que traz `:core-engine`) — ao terminar um Jogo online (`GameEvent.GameFinished`), roda a MESMA avaliação que o app já faz localmente (`MediumBot.evaluate`/`HardBot.evaluate`, reaproveitadas sem mudar nada delas) sobre as decisões de cada assento **humano** (nunca as dos robôs da mesa), em segundo plano — nunca atrasando a resposta a quem está jogando, mesmo padrão do `GameController` local (Extensão 4/7). O resultado vai ao `lobby-service` (dono das contas `E_`) por uma rota **interna** nova, autenticada do mesmo jeito que as rotas internas já existentes (segredo compartilhado; o app nunca chama isso direto).
- `lobby-service` ganha: a mesma média móvel exponencial (α = 0,2, igual à fórmula de `XpRepository.kt` no app — documentada uma única vez, aqui, para as duas implementações não divergirem sem ninguém notar) por conta, calculada só a partir de Jogos **online**; uma rota de leitura do próprio nível; uma rota de ranking entre amigos (reaproveita o grafo de amizade que a Fase 4 construiu).

### Fronteira de confiança — decidido (01/12/2026, confirmado pelo usuário)
O servidor só consegue **verificar** Jogos **online** (é o único lugar que roda o motor de verdade); Jogos offline e da mesa multijogador local nunca passam por ele. "XP unificada" (decisão 2 acima) tinha duas leituras possíveis, com uma implicação de segurança que muda qual é a certa:
- **(a) Somar os dois níveis num valor só, calculado no aparelho:** o aparelho junta o nível do servidor (confiável) com o nível local (não verificável) numa única nota. Problema: o **ranking entre amigos** passaria a comparar esse valor somado — e um jogador poderia inflar a parte local (jogando sozinho contra bots fracos de propósito, ou adulterando o app) para subir no ranking sem o servidor nunca ter visto nada daquilo. Justamente o tipo de brecha que o "recalcular no servidor, nunca confiar no cliente" (texto original da Fase 5) existe para evitar.
- **(b) Mostrar os dois níveis juntos na mesma tela, sem somar — ESCOLHIDA.** A tela de Estatísticas passa a mostrar o nível do servidor (só Jogos online) ao lado do nível local (offline + multijogador local) — "unificados" no sentido de aparecerem na mesma tela/painel, nunca combinados num número só. O **ranking entre amigos** compara só o nível do servidor, sem brecha nenhuma. Cumpre a decisão 2 na prática (os dois níveis visíveis juntos, não mais escondidos em telas separadas como a carteira) sem abrir a forma óbvia de trapaça que (a) abriria exatamente no recurso que o usuário pediu para ser "só entre amigos".

### Fases de entrega propostas — ✅ CONCLUÍDAS (01/12/2026)
1. `online-backend-dev`: rota interna `game-service → lobby-service` (reporta o resultado avaliado de um Jogo online terminado), armazenamento por conta, rota de leitura do próprio nível (Médio/Difícil, servidor), rota de ranking entre amigos. ✅ feito 01/12/2026 — `game-service` (`MatchSession.kt`) avalia cada decisão do assento humano **com conta por e-mail** (robô e convidado anônimo nunca entram; conta Google também fica fora por ora, mesma restrição de `FriendRegistry.requireEmailAccount`) pela régua do Médio (síncrono, no ator) e do Difícil (em segundo plano, fila de paralelismo 1, mesmo padrão do `GameController`/`HardEvalMonitor` local); ao `endGame()`, reporta ao lobby via `XpClient`/`HttpXpClient` (`online/game-service/.../Xp.kt`, mesmo desenho de `EconomyClient`/`Betting.kt`), com retentativas, idempotente por (conta, `xpMatchId` — id único por Jogo, nunca o `tableId`, como `boosterMatchId`). `lobby-service` ganhou `XpRegistry.kt` (mesma média móvel exponencial α=0,2 e mesma regra de estrelas de `XpRepository.kt`/`XpState.stars`, documentadas uma única vez lá), persistência (`V6__xp_online.sql`), rota interna `POST /internal/xp/accounts/{id}/report` e as rotas públicas `GET /api/lobby/xp/me` e `GET /api/lobby/xp/ranking` (reaproveita `FriendRegistry`, ordenado por estrelas → Difícil → Médio, nunca o nível local).
2. `:online-client` + `android-ui-dev`: ranking entre amigos e a tela de Estatísticas mostrando o nível do servidor ao lado do local. A parte do `:online-client` ficou feita em 01/12/2026: `LobbyApi.xpLevel`/`xpRanking` e a implementação em `OnlineClient.kt`. **A tela ficou feita em 01/12/2026, commit `6c0514c`** (`android-ui-dev`): `StatsScreen`/`StatsViewModel` ganharam uma linha separada com o nível do servidor (`onlineXp`, lido só se já existir conta por e-mail guardada no Perfil — nunca cria uma conta nova pra isso; `null` silencioso em convidado comum ou falha de rede), nunca somada ao nível local (linha de cima, fiel à "Fronteira de confiança"); a tela de Amigos (3.21a) ganhou o botão **Ranking**, que abre `OnlineRankingScreen`/`OnlineRankingViewModel` (3.21b, novo), mesmo padrão de polling de `OnlineFriendsViewModel`, mostrando você e os amigos ordenados pelo nível do servidor. `docs/telas-app.md` (3.7, 3.21a, 3.21b) atualizado no mesmo commit. Testes: `StatsViewModelTest`/`OnlineRankingViewModelTest` (verdes).
3. `k8s-ops`: confirmado sem infraestrutura nova — `c62e412` registra que as rotas novas (`/api/lobby/xp/me`, `/api/lobby/xp/ranking`, `/internal/xp/accounts/{id}/report`) e a tabela pequena da migração `V6` cabem no Ingress/NetworkPolicy/Postgres já existentes, sem ajuste em `helm/`/`infra/`.

**Verificado em 06/12/2026** (sessão atual, antes de fechar a Fase 5 como concluída): `:app:testDebugUnitTest` (`StatsViewModelTest`, 9 casos, `OnlineRankingViewModelTest`, 3 casos) e, no build próprio de `online/`, `:lobby-service:test` (`XpRegistryTest`, 11 casos, `LobbyXpTest`, 6 casos) e `:game-service:test` (`MatchXpTest`, 3 casos) — todos verdes, sem regressão.

### Riscos
- Custo de CPU do `MediumBot`/`HardBot` por Jogo online terminado — aceitável (o usuário já confirmou que o custo do Difícil é irrelevante), mas sempre em segundo plano, nunca atrasando o fim do Jogo para quem está jogando.
- Duas implementações da mesma fórmula (app em Kotlin/JVM puro, servidor em Ktor) podem divergir sem ninguém notar, por não haver um módulo compartilhado entre os dois — mitigar com a fórmula documentada uma única vez (acima) e, se viável, um teste de paridade entre as duas.

## Validação
Antes de confiar na fórmula, rodar `:sim` com os três bots contra si mesmos e entre si: o **Médio** deveria tirar qualidade média perto de 100 contra a própria régua (teste de sanidade óbvio); o **Fácil** deveria sair visivelmente mais baixo (seus erros propositais, `mistakeRate`, devem aparecer na média); o **Difícil** deveria igualar ou superar o Médio nas decisões em que diverge dele. Se isso não acontecer, a fórmula (não os bots) está errada.

---

## Extensão: histórico jogada a jogada dos últimos Jogos (decidido 28/11/2026)

### O que é, em uma frase
A Fase 3 só guarda a **qualidade** de cada decisão (um `Double`) do último Jogo, sem contexto. Esta extensão guarda os **últimos 5 Jogos** inteiros — jogada a jogada, com a mão e a ação de cada uma — para o jogador poder tocar no gráfico de XP e investigar exatamente o que aconteceu em cada "queda", em vez de só ver que ela existiu.

### Pedido do usuário (28/11/2026), reformulado
1. Guardar os **últimos 5 Jogos** (não só o último) com, para cada decisão avaliável: a mão do jogador naquele momento e a ação tomada — o mesmo conteúdo que já aparece na pílula do jogador durante a partida.
2. Tocar no **gráfico de XP** (continua como está, um Jogo por vez) abre um **modal com a lista das jogadas** daquele Jogo: símbolo da ação à esquerda (igual à pílula hoje), qualidade (0–100) à direita, na ordem em que aconteceram.
3. Tocar numa **linha dessa lista** abre o **mesmo modal de detalhe** que hoje se abre tocando na pílula durante o jogo (`SeatDetailDialog`, `ActionSymbols.kt:214`) — só que com os dados daquela jogada histórica, não da jogada ao vivo.
4. O gráfico ganha **divisórias verticais** nos pontos onde uma Partida termina e a próxima começa.
5. Um bloco de **informações do Jogo**: participantes (robô: nome e dificuldade/estrelas; humano: nível de XP dele no início do Jogo — depende da Fase 4/5, ver "Fora de escopo" abaixo), pontuação final, número de Partidas e **data/hora** do Jogo.
6. Navegação por **carrossel** entre os 5 Jogos guardados, na tela de Estatísticas (arrastar para a esquerda = Jogo mais antigo, para a direita = mais recente).

### Por que isso é mais barato do que parece
A maior parte do que a interface precisa mostrar **já existe como componente**, construído a partir de dados que já são serializáveis (`kotlinx.serialization`, como o resto do projeto):
- O **modal de detalhe de uma jogada** (`SeatDetailDialog`) já é montado a partir de uma lista de `PublicEvent` (`core-engine`) mais os 3 vermelhos da vez — não da `GameState` inteira. Guardando esses eventos por decisão, o mesmo composable serve para o histórico.
- Os **símbolos da esquerda** (`SymbolWithDetail`/`ActionIcon`, `ActionSymbols.kt`) são os mesmos da pílula hoje.
- O bloco de **informações do Jogo** já existe ao vivo como `MatchInfoDialog` (`MatchInfo.kt:61`, tags `match-info*`): regras, modo, nível dos robôs, pontuação-alvo, quem joga em cada lado, tabela partida a partida. A versão histórica **não reaproveita o tipo `GameSnapshot`** (é um snapshot vivo, não serializável — `GameController.kt:74`), mas reaproveita o **mesmo desenho visual**, alimentado por um resumo gravado na hora em que o Jogo termina, acrescido de data/hora.
- O ponto de captura já existe: em `GameController.kt:438`, a avaliação da jogada (`xpScorer.evaluate`) acontece a **duas linhas** de onde o `PublicEvent` da mesma jogada já é montado (`GameController.kt:446`, `PublicEvent.of`). Capturar os dois juntos é estender esse ponto único, não criar um mecanismo novo.

O que é trabalho novo de verdade: o **formato de dados** (hoje é um `Double` solto; passa a ser um registro por Jogo, com lista de decisões + resumo), e as **telas novas** (lista de jogadas, divisórias no gráfico, carrossel).

### Modelo de dados (`:data`)
`XpState.lastMatch: List<Double>` deixa de existir; no lugar, `XpState.matches: List<MatchRecord>`, capado em 5 (mesmo padrão de `RECORDED_IDS.takeLast(N)` já usado em `Stats.kt`/`XpRepository.kt`). Por `MatchRecord`:
- **Resumo:** data/hora, modo, dificuldade/perfil de cada robô (ou nível de XP do humano, quando existir — Fase 4/5), pontuação final de cada lado, número de Partidas, quem bateu em cada uma.
- **Decisões:** lista ordenada de `(nº da Partida, nº do turno, mão antes, `Action` escolhida, eventos públicos daquela jogada, qualidade)`.
- `level` (o acumulado por média móvel) continua como está, sem mudança.

Isso é bem mais pesado que um `Double` por amostra, mas ainda pequeno: uma mão tem no máximo ~15 cartas, e um Jogo inteiro dificilmente passa de algumas dezenas de decisões — 5 Jogos guardados devem ficar na casa de dezenas de KB, compatível com o que já é guardado hoje em blobs serializados na DataStore.

### Onde cada parte mora
- **`:ai` (bot-ai-dev):** sem mudança na fórmula; só precisa expor, se ainda não expuser, os dados internos (melhor/pior pontuação) que já alimentam `MoveQuality`, caso a Fase 1 não os tenha deixado públicos.
- **`:data` (android-ui-dev):** novo formato de `XpState`/`XpRepository` (acima). Como a Fase 1–3 ainda está em branch de teste, não há necessidade de migração de formato antigo — zera a XP guardada ao trocar o esquema (decisão a confirmar com o usuário se já houver testadores com dado real).
- **`:app` (android-ui-dev):**
  - `GameController`: no ponto já existente (`GameController.kt:438-446`), gravar a mão e o `PublicEvent` junto da qualidade, por decisão.
  - Ao fim do Jogo (`GameViewModel.kt:699`), montar o resumo (`MatchRecord`) com data/hora e o que hoje já alimenta `MatchInfoDialog`.
  - `StatsScreen`: `StatsLineChart` ganha divisórias verticais (índices de início de cada Partida) e fica tocável; novo modal de **lista de jogadas** (símbolo + qualidade, reaproveitando `SymbolWithDetail`); tocar numa linha abre `SeatDetailDialog` adaptado para dado histórico; novo bloco de informações do Jogo (visual de `MatchInfoDialog` + data/hora); carrossel entre os `matches` guardados.
  - Atualizar `docs/telas-app.md` (seção 3.7) com os componentes novos **antes** do código, como de costume.

### Fases de entrega
1. **Dados (`:app`+`:data`):** novo `MatchRecord`, captura da mão/eventos por decisão em `GameController`, resumo ao fim do Jogo. Sem UI nova ainda — só testes de que o dado gravado está correto (TDD, como as fases anteriores).
2. **Gráfico + modais (`:app`):** divisórias verticais, gráfico tocável, modal de lista de jogadas, reaproveitar `SeatDetailDialog` para jogada histórica, bloco de informações do Jogo. Atualizar `docs/telas-app.md` antes.
3. **Carrossel (`:app`):** navegação entre os 5 Jogos guardados na tela de Estatísticas.

### Fora de escopo / pontos em aberto
- **Nível do adversário humano no início do Jogo:** só faz sentido quando o XP existir fora do jogo offline contra robôs (Fase 4, multijogador local, ou Fase 5, online) — nenhuma das duas está feita ainda. Até lá, o campo fica vazio/nulo para assentos humanos.
- **Migração do dado já gravado em testes:** decidido (28/11/2026) — **descartar** o que houver no formato antigo (um `Double` por amostra) ao trocar para `MatchRecord`; sem migração.
- **Tamanho exato do histórico por decisão:** se 5 Jogos completos (mão + eventos por decisão) se mostrarem pesados demais na prática, cair para menos Jogos guardados antes de reduzir o que cada decisão guarda — o conteúdo por decisão é o que torna a lista de jogadas útil.

## Extensão 2: tela de Estatísticas reestruturada e jogadas reais agrupadas (decidido 29/11/2026)

### O que é, em uma frase
A Extensão 1 (acima) guarda o Jogo inteiro mas ainda trata cada **decisão pontuada isolada** como uma linha da lista e mostra as informações do Jogo só num modal separado. Esta extensão (a) agrupa as decisões em **jogadas reais** (a vez inteira do jogador, do jeito que ele vive na mesa), e (b) tira as informações do Jogo do modal e as põe **direto na tela de Estatísticas**, junto com o nível do jogador e navegação explícita entre Jogos.

### Pedido do usuário (29/11/2026), reformulado
**Tela de Estatísticas** — no painel de XP:
1. Onde hoje está o botão "Informações do Jogo" (`stats-xp-info`), mostrar o **nível do jogador** (o que já aparece abaixo, `stats_xp_level`).
2. Abaixo, nesta ordem (números só para referência, não aparecem na tela):
   1. "Analise seus XX último(s) jogo(s)" (XX = quantos Jogos há guardados, até 5).
   2. "Quando: DD/MM/AAAA HH:MM" do Jogo mostrado no carrossel.
   3. "Tipo: Individual|Duplas — Contra robôs locais" (hoje só existe esse "contra quem"; os outros — próximos/online — dependem da Fase 4/5, que ainda não existe).
   4. Tabela **Equipe | Adversário**: linha 1 é sempre o próprio jogador (miniatura + nome + nível de XP no início do Jogo, ex. "Willian (81xp)") na coluna Equipe, e o adversário à sua direita na tela do jogo (miniatura + nome + estrelas, ex. "Bolt ★★★") na coluna Adversário; a linha 2 só existe em Duplas e traz o parceiro (Equipe) e o adversário à esquerda (Adversário), no mesmo formato.
   5. "Desempenho do jogador no jogo".
   6. O gráfico de XP, como já é hoje (tocável, com divisórias, dentro do carrossel).
   7. Tabela de **resultados das partidas** do Jogo: nº da Partida, pontos do jogador (ou da dupla dele), pontos do adversário (ou da dupla adversária) e quem bateu em cada uma — *(pedido à parte, 29/11/2026, encaixado aqui)*.
   8. Botões explícitos "« Jogo anterior" / "Próximo jogo »" (além do arrastar que já existe) para o mesmo carrossel.

**Modal "Jogadas do jogo"** — **correção (29/11/2026, depois de testar no celular): é uma tela só, rolável — não uma lista resumida com um detalhe separado por toque.** Ela mostra, uma embaixo da outra, **todas as jogadas reais** do Jogo (a vez inteira — começa na distribuição ou quando o jogador anterior descarta, termina quando o jogador bate, descarta ou, sem carta no monte, não aceita o descarte), cada jogada neste formato (a mesma numeração do pedido original, agora como a ordem real de exibição dentro de cada bloco):
1. a mão do jogador no início da jogada;
2. baixar e trocar três vermelhos (se houve);
3. o descarte recebido (desenhado como carta, igual ao resto do bloco) ou "Início do Jogo";
4. a decisão pontuada de pegar o descarte ou comprar do monte, mostrando a carta ganha;
5. cada jogada seguinte (trocar 3 vermelho comprado, baixar cartas até o descarte ou bater), cada uma com a sua própria pontuação.

Os botões "« Jogada anterior" / "Próxima jogada »" são um **atalho de rolagem** dentro dessa mesma tela — saltam para o bloco da jogada anterior/seguinte, **não abrem outro modal**. Não existe mais um modal de detalhe separado: o que a Fase 5 tinha construído (lista resumida símbolo+nota, e só ao tocar numa linha abria o detalhe) estava errado; esta correção o substitui por inteiro.

### Por que isso também é mais barato do que parece
- **Agrupar por jogada real não precisa de um dado novo armazenado**: `XpDecision.roundNumber`/`turnNumber` (Extensão 1) já marcam exatamente isso. Agrupar é uma função pura sobre `MatchRecord.decisions` (`groupBy { it.roundNumber to it.turnNumber }`, ordem preservada — `LinkedHashMap` do Kotlin), não um novo formato gravado.
- **A troca de 3 vermelho dentro da jogada já tem um mecanismo ao vivo pronto**: `turnTimeline(events, redThrees, redThreeAfter)` (`TurnRecord.kt:53`) já intercala `TurnItem.RedThrees` entre as ações na posição certa — é a mesma função que o detalhe ao vivo (`SeatDetailDialog`) usa. Só falta gravar `redThrees`/`redThreeAfter` por decisão (`GameController` já os calcula a cada jogada, em `turnReds.current`/`turnReds.currentAfter`, só não grava).
- **"O descarte recebido"** é `PlayerView.discardTop` (`PlayerView.kt:73`), já disponível no mesmo ponto de captura (`view` já existe em `GameController.kt:443`); só falta gravar.
- **"Adversário à direita/esquerda"** já é um conceito pronto: `SeatRole.of(mode, seat, viewer)` (`SeatRole.kt:32`) devolve `PARTNER`/`RIGHT_OPPONENT`/`LEFT_OPPONENT`/`OPPONENT` exatamente como a mesa os posiciona — não precisa reinventar "direita"/"esquerda".
- **A tabela de resultados das partidas** (linha 7) já existe pronta: é `MatchInfo.rows(match.rounds)` (`MatchInfo.kt:61`, tag `match-info-rounds`), a mesma que o modal *Informações do jogo* ao vivo e o `MatchXpInfoDialog` (Extensão 1, Fase 2) já montam — só muda de lugar na tela (sai do modal, entra inline, logo depois do gráfico).
- **O avatar do robô** (miniatura + estrelas) é `PersonaAvatar` sobre um `BotCharacter(BotProfile, BotLevel)` (`Persona.kt:32`) — o mesmo componente da pílula ao vivo. Falta só guardar **qual** `BotProfile` foi sorteado para aquele robô naquele Jogo (`difficultyId` já existe desde a Extensão 1, mas dá só o nível/estrelas, não o personagem) — `GameViewModel` já tem essa informação em `personas` (`GameViewModel.kt:610-621`), só não a repassa para o `XpParticipant`.
- **O nível do jogador no início do Jogo** não existe hoje em `XpParticipant.humanLevel` (fica sempre `null`, Extensão 1). Passa a existir: ler `XpState.level` **uma vez**, no começo do Jogo (antes de qualquer decisão dele alterar a média), e guardar nesse campo — não precisa esperar a Fase 4/5 (isso só era necessário para o nível do *adversário humano*, que continua fora de escopo).

### Modelo de dados — o que muda em `:data` (`XpRepository.kt`)
- `XpParticipant` ganha `val profileCode: String? = null` — o `BotProfile.code` sorteado para aquele robô (mesmo texto que `SavedGame.robots` já grava hoje, `Persistence.kt:38`); continua `null` para o humano. `:data` continua sem depender de `:ai`/`:app` (é só uma `String`, como já é `difficultyId`).
- `XpDecision` ganha:
  - `val discardTop: Card? = null` — `PlayerView.discardTop` no momento da decisão (o que estava visível no lixo).
  - `val redThreesLaid: List<Card> = emptyList()` e `val redThreeAfter: List<Int> = emptyList()` — o mesmo par que `GameSnapshot.turnRedThrees`/`turnRedThreeAfter` já publicam ao vivo, mas por decisão (a última decisão de uma jogada tem a lista completa da vez; é dela que a tela lê ao montar o detalhe).
- `XpParticipant.humanLevel` passa a ser preenchido (para o assento do humano **deste** jogo) com o nível de XP dele ao começar o Jogo — não depende de mais nada.

### Onde cada parte mora
- **`:data` (android-ui-dev):** os três campos novos acima (com default, para não quebrar os testes existentes da Extensão 1).
- **`:app` (android-ui-dev):**
  - `GameController.kt:438-453`: ao montar cada `XpDecision`, gravar também `discardTop = view.discardTop`, `redThreesLaid = turnReds.current[seat.index]`, `redThreeAfter = turnReds.currentAfter[seat.index]`.
  - `GamePersistence` (`Persistence.kt`) ganha `suspend fun currentXpLevel(): Double? = null`; `DataGamePersistence` implementa lendo `xp?.state`'s primeiro valor (`.first()`/equivalente). `GameViewModel` lê isso **uma vez**, ao construir (igual ao padrão já usado para `debitStake`), guarda em um campo e repassa para `buildMatchRecord`.
  - `XpMatchRecord.kt` (`buildMatchRecord`): recebe o nível capturado e preenche `humanLevel` do assento humano; preenche `profileCode = personas[seat.index].character?.profile?.code` para os robôs.
  - Novo helper puro (ex. `XpTurns.kt`, sem Android, testável na JVM): `data class XpTurn(val roundNumber: Int, val turnNumber: Int, val decisions: List<XpDecision>)` e `fun MatchRecord.turns(): List<XpTurn>` — agrupa `decisions` preservando a ordem.
  - `StatsXpDetail.kt`:
    - **Correção (29/11/2026):** `MatchMovesDialog` deixa de ter uma linha resumida por jogada (`MoveRow`, símbolo + nota média) com toque abrindo `MatchMoveDetailDialog` à parte. Os dois se fundem: a tela rola e mostra, para cada `XpTurn` de `match.turns()`, o **bloco inteiro** empilhado — o que antes só existia em `MatchMoveDetailDialog`, repetido uma vez por jogada, sem precisar tocar em nada. `MatchMoveDetailDialog` como modal separado deixa de existir.
    - Ordem dentro de cada bloco, exatamente como pedido (a Fase 5 tinha isso fora de ordem — o descarte recebido aparecia antes do 3 vermelho): mão (primeira decisão do grupo) → 3 vermelho se houve (`turnTimeline` com `redThreesLaid`/`redThreeAfter` da **última** decisão do grupo) → descarte recebido (`discardTop` da **primeira** decisão do grupo) → decisão de abertura com a carta ganha → demais ações, cada uma com a sua nota quando pontuada (mesmo pareamento de índice `events`↔`decisions` da Fase 5).
    - **Descarte recebido como carta:** passa a ser um `PlayingCard`, não mais só texto (`stats_xp_move_discard_received`) — consistente com o resto do bloco, que já desenha cartas em todo canto.
    - **Carta comprada do monte** (a ação é `Action.DrawFromStock`): mostrada quando a jogada tem uma decisão pontuada seguinte na mesma jogada — a diferença (multiset, cuidado com cartas repetidas do baralho duplo) entre a mão dessa próxima decisão e a mão da decisão da compra é a carta ganha; é **derivada na tela**, não um campo novo. Sem decisão seguinte na mesma jogada (ex.: comprou e bateu sem outra escolha pontuada), a informação não existe gravada em lugar nenhum — mostra só a ação, sem a carta (ver "Fora de escopo").
    - Botões "« Jogada anterior" / "Próxima jogada »": **atalho de rolagem** até o bloco certo (ex. `LazyColumn` + `animateScrollToItem`, ou equivalente), não abrem nada; desabilitados na primeira/última jogada.
    - `MatchXpInfoDialog` continua extinta (Fase 6), sem mudança aqui.
  - `StatsScreen.kt`: remove o botão/estado `showInfo` e o modal; no lugar do botão, mostra o nível; insere as linhas 1–8; a tabela Equipe/Adversário usa `SeatRole.of` para montar as linhas (1 em Individual, 2 em Duplas) e miniaturas via `PersonaAvatar` — para o robô, reconstrói um `Persona`/`BotCharacter` a partir de `profileCode`+`difficultyId`; para o humano (linha 1, Equipe), usa o `persona` já recebido pela tela; estrelas do robô: `BotLevel.stars` repetido em "★" (não asterisco); nível do humano: `"$nome ($nivelxp)"` (ou "sem XP ainda" se `humanLevel` vier nulo — Jogo gravado antes desta extensão). Logo depois do gráfico (linha 7), a tabela de resultados das partidas (`MatchInfo.rows`, igual ao que o `MatchXpInfoDialog` já desenhava). Por fim (linha 8), os botões "« Jogo anterior" / "Próximo jogo »" ao lado do indicador do carrossel, movendo `pagerState` com `animateScrollToPage`, desabilitados na ponta (mais antigo/mais recente).
  - `docs/telas-app.md` (seção 3.7): reescrever **antes** do código das Fases 5 e 6 abaixo, com a nova sequência de linhas, a tabela e os botões de navegação (de Jogo e de jogada).

### Fases de entrega
4. **Dados (`:app`+`:data`):** os três campos novos (`profileCode`, `discardTop`, `redThreesLaid`/`redThreeAfter`), `currentXpLevel()`/`humanLevel` preenchido, helper `MatchRecord.turns()`. Sem UI nova — só testes (TDD, como as fases anteriores).
5. **Modal de jogadas, corrigido (`:app`, 29/11/2026):** uma tela só, rolável, com o bloco completo (mão, 3 vermelho, descarte como carta, decisão com a carta ganha, demais ações com nota) para cada jogada real, nesta ordem, uma embaixo da outra; botões "jogada anterior/próxima" como atalho de rolagem, sem modal de detalhe separado. Atualizar `docs/telas-app.md` antes.
6. **Tela de Estatísticas reestruturada (`:app`):** nível no lugar do botão, linhas 1–8 (inclui a tabela Equipe/Adversário com miniaturas/estrelas/xp e a tabela de resultados das partidas), botões explícitos "Jogo anterior/próximo". Atualizar `docs/telas-app.md` antes (pode ser no mesmo commit de doc da Fase 5, já que as duas mexem na mesma seção).

### Fora de escopo / pontos em aberto
- **"Contra Humanos Próximos/Online" e variações:** continuam dependendo da Fase 4 (multijogador local) e Fase 5 (online) do XP em si, que ainda não existem (ver Extensão 1). Até lá, "Tipo" só mostra "Contra robôs locais".
- **Nível do adversário/parceiro humano:** mesma situação — só o **próprio jogador** tem `humanLevel` preenchido por esta extensão; parceiro/adversário humano (quando existir) continua sem XP cruzado entre aparelhos.
- **Jogos já gravados pela Extensão 1 (Fases 1–3), antes desta extensão:** ficam sem `profileCode`/`discardTop`/`redThreesLaid`/`humanLevel` (tudo com o default `null`/vazio dos campos novos — sem migração, mesma decisão de 28/11/2026). A tela deve lidar com isso de forma degradada (sem quebrar): avatar genérico se faltar `profileCode`, "sem XP ainda" se faltar `humanLevel`, jogada sem 3 vermelho/descarte se faltar o resto.
- **Carta comprada do monte, sem decisão seguinte na mesma jogada:** o motor nunca registra em lugar nenhum qual carta foi comprada do monte (ao contrário do lixo, que é público — `PublicEvent.takenTop`/`takenFromDiscard`). O jeito de mostrá-la (diferença de mão com a próxima decisão da mesma jogada) só funciona quando essa próxima decisão existe; sem ela, a tela mostra só a ação "Comprou do monte", sem a carta. **Restrição relaxada na Extensão 5** (29/11/2026): antes só contava uma próxima decisão **pontuada**; agora conta qualquer próxima decisão (pontuada ou forçada), já que toda decisão do humano é gravada — na prática, só falta a carta quando a compra foi mesmo a última ação da jogada (bateu sem mais nenhuma escolha depois).

## Extensão 3: marcas dos boosters b1/b2 nas jogadas gravadas (decidido 29/11/2026)

### O que é, em uma frase
Com o booster **b1 Green-LED** (§17.6) e/ou **b2 Yellow-LED** (§17.7) ativos na mesa, o jogador via ao vivo pontos verdes (cartas que participam de alguma jogada) e círculos amarelos (cartas que se encaixam no jogo do adversário) sobre a própria mão — mas essa informação nunca ficou gravada. Ao rever uma jogada antiga no modal "Jogadas do jogo", não dá para saber o que o booster estava indicando naquele instante. Esta extensão grava essas marcas por decisão (quando o booster correspondente estava confirmado para o humano naquela Partida) e as desenha nas cartas da mão do bloco gravado, exatamente como aparecem ao vivo.

### Pedido do usuário (29/11/2026), reformulado
Quando o jogador estiver com o booster de melhoramento ativado, as informações que ele dá devem ficar no registro da jogada: as cartas que poderiam ser baixadas com o LED verde e as que se encaixam no jogo do adversário com o LED amarelo.

### Por que isso é mais barato do que parece
As duas marcas já são funções puras existentes sobre a mesma `PlayerView`/`legal` que o ponto de captura já tem em mãos (`GameController.kt:443-444`, onde `xpScorer.evaluate(view, legal, action)` já roda):
- **b1 (verde):** `HumanTurnResolver.highlightedCards(view.hand, legal, selection = emptyList())` já dá o conjunto-base (sem seleção, que é só interação de tela e não existe mais depois da jogada) — é a mesma função que `TableScreen` usa ao vivo.
- **b2 (amarelo):** `RedLed.marks(view)` (`core-engine`, apesar do nome `RedLed`/`RED_LED` no código — o booster é o Yellow-LED) já devolve `Map<Card, OpponentFit>` pronto, com `OpponentFit.CLOSES_CANASTA` para o pulso de fechar canastra (§17.7).
- Não cria heurística nova nenhuma: só grava o resultado das duas.

**Ajuste descoberto na implementação:** `GameController` não sabe quais boosters o humano tem — isso só existe em `GameViewModel`/`TableScreen` (camada de interface, `TableBoosters`/`boosters: List<String>`). Em vez de furar essa separação, `greenLed`/`yellowLed` são calculados **sempre** (são baratos e dependem só de `view`/`legal`, já em mãos); quem decide se a marca **aparece** na tela histórica é o booster gravado uma única vez por Jogo em `XpParticipant.boosters` (abaixo), não um cálculo condicional por decisão.

**Limite consciente:** o segundo ponto verde do b1 (§17.6, segundo parágrafo — um conjunto já baixado na mesa que aceitaria o topo do lixo agora) decora um conjunto da **mesa**, não uma carta da **mão**; o bloco de jogada gravada mostra mão e eventos, não o estado completo da mesa a cada passo, então fica fora desta extensão. Se isso for importante de revisitar, é uma decisão à parte.

### Modelo de dados — o que muda em `:data`/`:core-engine`
- `OpponentFit` (`core-engine/RedLed.kt`) passa a `@Serializable` (enum simples, sem campos — mudança mecânica).
- `XpParticipant` ganha `val boosters: List<String> = emptyList()` — os boosters do humano confirmados pro Jogo todo (vazio para robô, sem booster, ou Jogo gravado antes desta extensão); é o que a tela consulta para decidir se desenha as marcas.
- `XpDecision` ganha:
  - `val greenLed: Set<Card> = emptySet()` — cartas da mão com ponto verde no momento da decisão.
  - `val yellowLed: List<Card> = emptyList()` e `val yellowLedFit: List<OpponentFit> = emptyList()` — cartas da mão com círculo amarelo e como cada uma se encaixa, **pares por índice** (mesma convenção de `redThreesLaid`/`redThreeAfter`), não um `Map<Card, OpponentFit>`: o `Json` padrão usado neste arquivo não serializa chaves que não são primitivas/enum (`allowStructuredMapKeys = false`), e `Card` não é nem uma coisa nem outra.

### Onde cada parte mora
- **`:core-engine`:** `OpponentFit` serializável.
- **`:data` (android-ui-dev):** os campos novos em `XpParticipant`/`XpDecision`, com default (não quebra os Jogos já gravados).
- **`:app` (android-ui-dev):**
  - `GameController.kt:444`: ao montar o `XpDecision`, gravar `greenLed`/`yellowLed`/`yellowLedFit` incondicionalmente (acima).
  - `XpMatchRecord.kt`/`buildMatchRecord`: novo parâmetro `humanBoosters: List<String>`, preenchendo `XpParticipant.boosters` do assento humano.
  - `GameViewModel.kt`: no ponto onde já chama `buildMatchRecord` (fim do Jogo), repassa a propriedade `boosters` que já existe ali (os boosters deste aparelho, já filtrados pela permissão da mesa, §17.9).
  - `StatsXpDetail.kt`: **achado na implementação** — a decoração (ponto verde / círculo amarelo / pulso) não está em `HandCardItem`; já é parâmetro do próprio `PlayingCard` (`emphasis: CardEmphasis`, `opponentFit: OpponentFit`, `ui/cards/PlayingCard.kt`), reaproveitado tanto pela mesa ao vivo quanto por `StatsXpDetail` — nada para extrair. Na "mão no início da jogada" (`MoveBlock`), cada carta passa a chamar `PlayingCard(..., emphasis = ..., opponentFit = ...)`, derivados de `XpDecision.greenLed`/`yellowLed`/`yellowLedFit`, só quando `match.participants.first { it.isHuman }.boosters` contém o booster correspondente.
  - `docs/telas-app.md` (seção 3.7): atualizar com a nova decoração da carta no histórico, **antes** do código.

### Fases de entrega
7. **Dados (`:core-engine`+`:data`+`:app`):** `OpponentFit` serializável, campos novos em `XpParticipant`/`XpDecision`, captura incondicional em `GameController`, `humanBoosters` passado por `buildMatchRecord`/`GameViewModel`. Sem UI nova — só testes (TDD). ✅ feito 29/11/2026.
8. **Tela (`:app`):** `MoveBlock` passa `emphasis`/`opponentFit` ao `PlayingCard` da mão inicial, condicionado a `XpParticipant.boosters` (sem composable novo — `PlayingCard` já serve). Atualizar `docs/telas-app.md` antes. ✅ feito 29/11/2026.

### Fora de escopo / pontos em aberto
- Segundo ponto verde do b1 nos conjuntos da mesa (acima, "Limite consciente").
- Boosters b3 (reações) e b4 (placar) não geram marca na mão; não entram aqui.

## Extensão 4: avaliação também pela métrica do Difícil (decidido 29/11/2026, revê a Decisão 1)

### O que é, em uma frase
A Decisão 1 (28/11/2026) deixou a métrica do **Difícil** como possibilidade futura, não comprometida, por ser cara (até 800 ms/decisão) e ruidosa (amostragem do ISMCTS). O usuário pediu agora para ter **as duas**, aceitando o custo maior: o gráfico de XP ganha uma segunda linha (qualidade pela métrica do Difícil) e o modal "Jogadas do jogo" ganha uma segunda coluna de nota (Médio | Difícil) em cada jogada pontuada.

### Pedido do usuário (29/11/2026), reformulado
Mesmo pagando um custo maior, avaliar cada jogada também pela métrica do Difícil: no gráfico, uma linha para a nota do Médio (como hoje) e outra para a nota do Difícil; no detalhe das jogadas, uma coluna com a nota do Médio e uma nova coluna à direita com a nota do Difícil da mesma jogada.

### Por que isso é trabalho novo de verdade (ao contrário da Extensão 3)
Hoje só o Médio tem um `evaluate(view, legal, chosen): MoveQuality` (nota 0–100 normalizada entre a pior e a melhor ação legal). O Difícil (`HardBot`/`Ismcts`) não tem nada parecido — ele só **escolhe** uma ação (`chooseAction`), comparando a preferida do Médio contra um punhado de "desafiantes" tiradas de `MediumBot.rankedCandidates` (um recorte, não todas as `legal`), por **vantagem pareada** relativa à preferida do Médio — não uma pontuação absoluta. Faltam duas peças para virar uma nota comparável à do Médio:
1. **Garantir que a ação escolhida pelo humano entre na busca**, mesmo quando não é uma das candidatas que o recorte do Médio traria sozinho (ex.: um descarte claramente ruim) — hoje a busca simplesmente não a considera.
2. **Um "melhor" e um "pior" comparáveis**: o ISMCTS mede vantagem relativa à preferida do Médio, não um mínimo/máximo entre todas as `legal` — é preciso decidir o que "pior" significa aqui (ex.: a pior entre os desafiantes efetivamente avaliados, não entre todas as `legal`, que seria caro demais de rodar inteiras).

**Custo:** o orçamento de ~800 ms já é para escolher UMA ação (poucas desafiantes, iterações compartilhadas). Avaliar a nota do Difícil para uma jogada específica provavelmente consome o mesmo orçamento de novo — e não dá para rodar isso de forma síncrona durante a jogada do humano sem travar a interface. Precisa rodar em segundo plano (fora da thread principal), depois que a jogada já foi aplicada, preenchendo a nota do Difícil quando terminar.

**Ruído:** o ISMCTS é estocástico (mundos sorteados a cada iteração); reavaliar a mesma jogada pode dar uma nota um pouco diferente. Aceitável para uma nota histórica gravada **uma vez** (como já se faz com a do Médio) — mas é uma amostra, não uma verdade fixa recalculável, e isso deve ficar visível ao usuário (ex. nota de rodapé no modal).

### Implementação (Fase 9, `:ai`, feita 29/11/2026)
Nota do Difícil = `(vantagem da ação escolhida − pior vantagem entre as candidatas avaliadas) / (melhor − pior) × 100`, rodando a busca com a ação escolhida **forçada** a entrar nas candidatas da raiz (além das que o Médio já traria), com o mesmo `HardBotConfig` (os ~800 ms já calibrados). Confirma a proposta original, sem divergência de desenho:

- `Ismcts.evaluate(view, legal, scorer, known, events, forced): Map<Action, Double>` (`ai/src/main/kotlin/com/gtranca/ai/hard/Ismcts.kt`) reaproveita o corpo de `search()` até calcular `rootCandidates`, mas garante que `forced` sempre entre (comparada por `Action.key()`, que canonicaliza as duas cópias do baralho), mesmo fora do recorte de `MediumBot.rankedCandidates` e mesmo quando a preferida do Médio esvazia a mão e `forced` não esvazia — o filtro de "esvaziar a mão" de `search()` é uma poda tática para a ESCOLHA do bot, não para notar uma ação qualquer. Roda o mesmo laço de iterações de `search()` (reaproveitando `iterate()` sem mudança) e devolve, por `Action.key()`, a vantagem média de cada candidata da raiz: a preferida do Médio sempre com `0.0` (é a própria referência, nunca ganha nó na árvore), as demais com `node.mean` (`0.0` se nunca visitada). Não aplica a escolha final conservadora (`finalChoice`/`passesOverride`) — não existe "escolher", só "notar". `search()` não foi alterada.
- `HardBot.evaluate(view, legal, chosen): MoveQuality?` (`ai/src/main/kotlin/com/gtranca/ai/hard/HardBot.kt`) chama `Ismcts.evaluate` com `forced = chosen`, monta o `MoveQuality` do mesmo jeito que `MediumBot.evaluate` (melhor/pior entre os valores do mapa, nota de `chosen` pela chave `Action.key()`, normalizada 0–100, `coerceIn`); `null` quando o mapa tem menos de 2 valores distintos (melhor == pior) ou quando `chosen.key()` não está no mapa (não deveria acontecer, dado que é forçada). Mesmo contrato de nulidade de `MediumBot.evaluate` (fases fora da V1, `legal.size <= 1`). Qualquer exceção da busca (ex. falha de `determinize`) devolve `null` — não existe "cair para o Médio" numa avaliação, só "sem avaliação"; não conta em `searchFailures` (métrica de `chooseAction`). Não toca `lastIterations`/`lastOverrodeMedium`/`timeLimitHits`/`events`/histórico (confirmado por teste).
- **Custo confirmado por teste:** o laço de iterações de `evaluate` não depende do número de candidatas da raiz (só do `HardBotConfig.iterations`/`timeLimitMillis` de sempre) — uma chamada custa o mesmo orçamento de uma única `search()`, nunca multiplicado por `legal.size` nem pelo número de candidatas.
- Testes: `ai/src/test/kotlin/com/gtranca/ai/hard/HardBotEvaluateTest.kt`. Cobre fases fora da V1 e decisão única (`null`), `require(chosen in legal)`, o próprio Difícil avaliando a própria escolha (nota alta, não necessariamente 100 — a escolha final é conservadora via `passesOverride`, pode sobrar uma desafiante não confirmada com `mean` maior), uma ação claramente ruim e fora do recorte do Médio (não lança, nota plausível — prova que o "forçar na raiz" funciona), a própria baseline (preferida do Médio) sem lançar (tratada como `0.0` sem node), um cenário em que a baseline esvazia a mão e a escolhida não (o filtro tático não exclui `forced`), ausência de rastro em `events`/histórico/`view`, e o orçamento (nº de "tiques" de um relógio injetado não muda ao forçar uma candidata extra na raiz).

### Modelo de dados
- `XpDecision` ganha `val hardQuality: Double? = null` — `null` sem avaliação do Difícil (Jogos antes desta extensão, decisão forçada/única ação legal, ou avaliação ainda não concluída quando o Jogo termina — ver "Fora de escopo").
- Gráfico de XP: segunda série de pontos sobre a mesma escala (0–100), com legenda indicando qual linha é qual.

### Onde cada parte mora
- **`:ai` (bot-ai-dev):** a peça nova de verdade — projetar e implementar a avaliação do Difícil (forçar a ação escolhida nas candidatas da raiz, definir pior/melhor, expor um `MoveQuality`-like). Testes novos, não citam seção do `definition.md` (como a Fase 1 do Médio) e incluem o equivalente à "Validação" da V1: o próprio Difícil deveria tirar nota alta pela própria régua.
- **`:data` (android-ui-dev):** campo novo em `XpDecision`.
- **`:app` (android-ui-dev):** `GameController` dispara a avaliação do Difícil **depois** de aplicar a jogada, fora do caminho síncrono da jogada do humano (coroutine própria); decidir como isso interage com o Jogo já ter terminado e sido persistido antes do resultado voltar (ex.: segurar o fim do Jogo até as avaliações pendentes voltarem, com um teto de tempo — a decidir na Fase 11). Tela de Estatísticas: segunda linha no gráfico. Modal "Jogadas do jogo": segunda coluna de nota ao lado da do Médio (ou "—" enquanto não chegou / Jogo antigo sem o dado). `docs/telas-app.md` atualizado antes.

### Implementação (Fase 11, `:app`, feita 29/11/2026)
*(O mecanismo de espera/teto descrito aqui — `awaitPendingHardEvaluations` — foi substituído pela [Extensão 7](#extensão-7-avaliação-do-difícil-sobrevive-à-tela-e-corrige-o-jogo-depois-29112026) depois de o usuário achar, testando, que o teto nunca é suficiente para um final de jogo rápido. O texto abaixo fica como registro histórico do desenho original.)*
- **`GameController`** ganha `enableHardXp: Boolean = false` e `hardXpConfig: HardBotConfig = HardBotConfig.DEFAULT`. `enableHardXp` **desligado por padrão** — decidido durante a implementação: `HardBot.evaluate` com o orçamento calibrado (~800 ms) rodando em todo teste que monta um jogo com humano deixaria a suíte inteira lenta à toa. Quando ligado, cada decisão do humano agenda `scheduleHardEvaluation` numa fila de **paralelismo 1** (`computeDispatcher.limitedParallelism(1)`, já que uma instância de `HardBot` não é segura para uso concorrente), rodando no escopo do próprio `coroutineScope` de `run()` (cancela junto com o jogo, de graça). `xpHardScorer` (uma instância de `HardBot` só para pontuar, nunca joga) recebe os mesmos `observe`/`onNewRound` que os bots de verdade, para a determinização das cartas ocultas usar o mesmo histórico público que um Difícil jogando aquele assento teria. O resultado fica num `ConcurrentHashMap<(seat, índice), Double>` à parte (não no `MutableList<XpDecision>` em si, que só o laço principal toca) — `xpDecisions(seat)` mescla na leitura. Novo `suspend fun awaitPendingHardEvaluations(timeoutMillis = 15_000)`: espera as pendentes, com teto (ajustado para 15 s em 29/11/2026, a pedido do usuário, para sentir o efeito prático; era 5 s).
- **`GameViewModel`** ganha seu próprio `enableHardXp: Boolean = false` (**também desligado por padrão** — mesmo motivo, agora achado em produção: toda tela que monta um `GameViewModel` real em teste herdaria `true` se o padrão fosse ligado, e `GameViewModelTest` começou a falhar com `UncompletedCoroutinesError` até essa correção) repassado ao `GameController` como `enableHardXp && !multiplayer`. Só os dois pontos reais da tela *offline contra robôs* (`AppNavHost.kt`, jogo novo e retomado) passam `enableHardXp = true`; a mesa multijogador local (`externalDriver` não nulo) nem chega a construir o `GameController` interno, e a tela online (`OnlineGame.kt`) não foi tocada (fora de escopo desta extensão). Antes de `buildMatchRecord`, chama `gameController.awaitPendingHardEvaluations()`.
- **`StatsScreen.kt`** (gráfico): segunda linha dourada (`GColors.Gold`) só quando alguma decisão do Jogo mostrado já tem `hardQuality`; liga só os pontos com nota (buracos onde falta, sem interpolar); legenda ("● Médio" / "● Difícil") acima do gráfico, só quando a segunda linha existe.
- **`StatsXpDetail.kt`** (modal "Jogadas do jogo"): a nota do Médio continua como estava (cor pela faixa); a do Difícil, quando existe, aparece logo à direita, sempre dourada (cor fixa — é só a etiqueta visual "isto é do Difícil", igual à linha do gráfico).
- Testes novos em `GameControllerTest.kt`: sem `enableHardXp`, `hardQuality` nunca é calculado (nenhum teste da suíte paga o custo à toa); com `enableHardXp` e um `HardBotConfig` barato (iterações baixas, sem teto de tempo), `hardQuality` aparece depois de `awaitPendingHardEvaluations`.

### Fases de entrega
9. **`:ai` — avaliação do Difícil (`bot-ai-dev`, TDD):** nova função pura cobrindo a ação escolhida fora do recorte de candidatas do Médio e o teste de sanidade (o próprio Difícil tira nota alta pela própria régua). ✅ feito 29/11/2026.
10. **`:data` — campo novo (`android-ui-dev`):** `hardQuality` em `XpDecision`, default `null`, sem migração (mesma convenção das extensões anteriores). ✅ feito 29/11/2026.
11. **`:app` — disparo assíncrono e telas (`android-ui-dev`):** avaliação em segundo plano no `GameController`, decisão sobre persistência tardia, segunda linha no gráfico, segunda coluna no modal. Atualizar `docs/telas-app.md` antes. ✅ feito 29/11/2026 (ver "Implementação" acima).

### Fora de escopo / pontos em aberto
- **Reavaliar jogadas antigas já gravadas** (sem `hardQuality`) com o Difícil: fora de escopo — seriam dezenas de jogadas × ~800 ms cada, rodando em segundo plano sem o usuário pedir. Se for desejado depois, é uma ação explícita do usuário (ex. um botão "avaliar com o Difícil" à parte), não automática.
- **O que exatamente é "pior"** quando a ação escolhida não é uma desafiante natural das `rankedCandidates`: resolvido na Fase 9 (acima) — "pior" é o mínimo entre as vantagens médias das candidatas realmente avaliadas na raiz (a preferida do Médio mais as que o recorte trouxe mais a escolhida, forçada), nunca entre todas as `legal` (caro demais). Uma consequência aceita: duas chamadas de `evaluate` com `chosen` diferentes não estão necessariamente na mesma escala 0–100 entre si (cada uma normaliza pelo próprio conjunto de candidatas avaliadas) — sem problema para o uso real (uma chamada por decisão, a escolha de fato do jogador).
- **Multijogador local / online** (Fases 4/5 do plano original): a avaliação do Difícil em segundo plano tem o mesmo "de graça" das outras fases (cada aparelho avalia só o seu humano), mas nunca foi testada com ~800 ms rodando num celular mais fraco durante uma partida ao vivo com outros jogadores esperando — atenção quando chegar lá.

## Extensão 6: linha de fim de Partida no modal de jogadas (29/11/2026)

### O que é, em uma frase
No modal "Jogadas do Jogo", depois da última jogada de cada Partida (inclusive a última do Jogo todo), mostrar um bloco "Partida N encerrada" com o placar daquela Partida — a mesma informação que já existe em `MatchInfo.rows`/`MatchRoundsTable` (item 7 do painel), só que no ponto da história em que a Partida de fato terminou, não só reunida numa tabela à parte.

### Por que é barato
`MatchRecord.rounds` (já carregado) e `MatchInfo.rows(match.rounds)` (já existe, usado por `MatchRoundsTable`) já dão tudo: número da Partida, total de cada lado e quem bateu. Só falta decidir ONDE, dentro do `LazyColumn` de `MatchMovesDialog`, encaixar essa informação: depois do `MoveBlock` de um `XpTurn` cujo `roundNumber` é o último de sua Partida (o próximo turno tem `roundNumber` diferente, ou é o último turno da lista).

### Onde mora
- `:app` (`StatsXpDetail.kt`): `MatchMovesDialog` calcula `MatchInfo.rows(match.rounds)` uma vez; para cada `XpTurn` que é o último da sua Partida na lista (`i == turns.lastIndex || turns[i+1].roundNumber != turn.roundNumber`), renderiza a linha correspondente (`rows.firstOrNull { it.number == turn.roundNumber }`) num bloco novo (reaproveita `sideLabelOf`/`signed` já usados por `MatchRoundsTable`, sem precisar extrair nada do `:core-engine`/`:data`).
- Uma Partida sem nenhuma jogada do humano nela (os robôs resolveram antes da vez dele) não tem `XpTurn` nenhum, então também não ganha a linha — ela só fecha um grupo que já apareceu na tela.
- `docs/telas-app.md` (§3.7) atualizado antes do código.

### Teste
Compose UI (androidTest) não existe hoje para este modal (como as extensões anteriores); verificação visual no celular.

## Extensão 5: decisões forçadas também aparecem no histórico (correção, 29/11/2026)

### O que é, em uma frase
Achado do usuário ao testar o APK: numa jogada em que o 3 preto no topo travava o lixo (§5.3), a única ação legal era comprar do monte — e essa compra **sumia inteira** do modal "Jogadas do jogo" (nem a ação, nem a carta), indo direto da mão inicial pro descarte, como se a compra nunca tivesse acontecido.

### Causa
`GameController` só grava uma `XpDecision` quando `MediumBot.evaluate`/`HardBot.evaluate` conseguem dar uma nota (`legal.size > 1` e as candidatas não empatam, §1 da V1: "se todas as ações legais empatam, a decisão não entra na média"). Isso estava certo para a MÉDIA/gráfico (não pune nem premia uma jogada forçada), mas a Extensão 2 reaproveitou `XpDecision.events` para montar a linha do tempo inteira da jogada (`turnTimeline`) — então uma decisão sem nota também não tinha evento, e o passo inteiro desaparecia da história, não só a nota dele.

### Correção
- `XpDecision.quality` passa de `Double` para `Double? = null` — `null` quando a decisão não tem como ser avaliada (mesmos casos de antes: fase fora da V1, única ação legal, ou candidatas empatadas), mas a decisão **sempre** é gravada (mão, ação, evento, marcas de booster, 3 vermelho) independente de ter nota.
- `GameController`: `xpScorer.evaluate(...)` deixa de decidir SE grava; só decide o valor de `quality`. A avaliação do Difícil (Extensão 4) continua só rodando quando `quality != null` (nada para comparar numa decisão forçada).
- `DataStoreXpRepository.recordMatch`: a média do nível usa só as decisões com `quality` não nulo (`mapNotNull`); sem nenhuma decisão avaliável no Jogo (caso raro), o nível acumulado não muda, mas o Jogo ainda é guardado (histórico continua completo).
- `StatsLineChart` (gráfico "momentos"): continua mostrando só as decisões **avaliáveis** (filtra `quality != null` antes de montar os pontos e as divisórias) — o efeito visual do gráfico não muda, só o que alimenta o modal de jogadas.
- `StatsXpDetail`/`MoveBlock` (modal "Jogadas do jogo"): nenhuma mudança de código — já tratava `quality`/`hardQuality` como "pode faltar nota" (`if (quality != null ...)`); o que estava faltando era o PASSO em si, que agora chega. Como efeito colateral bom: a carta comprada do monte, que só aparecia quando havia uma decisão pontuada seguinte na mesma jogada (ver "Fora de escopo" da Extensão 2), agora aparece sempre que houver qualquer ação seguinte (pontuada ou não) — a lacuna documentada ali praticamente deixa de existir.
- Sem migração: Jogos já gravados não tinham decisões forçadas guardadas mesmo (elas simplesmente não existiam), então não há nada para converter.

### Onde cada parte mora
- `:data` (`XpRepository.kt`): `quality: Double?`, `recordMatch`/`lastMatch` com `mapNotNull`.
- `:app` (`GameController.kt`): captura incondicional; `StatsScreen.kt` (`StatsLineChart`): filtra por `quality != null` antes de montar os pontos.

### Testes
`GameControllerTest`: decisão forçada (única ação legal) aparece em `xpDecisions` com `quality == null` (antes da correção, não aparecia). `XpRepositoryTest`: `recordMatch` com decisões de `quality` nulo misturadas não quebra a média (ignora as nulas) e o Jogo todo sobrevive ao round-trip JSON.

## Extensão 7: avaliação do Difícil sobrevive à tela e corrige o Jogo depois (29/11/2026)

### O que é, em uma frase
O usuário testou a Fase 11 (acima) com o teto subido pra 15 s e ainda viu faltar nota do Difícil — sempre nas **últimas decisões do Jogo**, nunca nas do meio. Causa: perto do fim de uma Partida o jogador costuma emendar jogadas rápido, a fila de avaliação (uma de cada vez, ~800 ms cada) atrasa, e não existe teto que resolva de vez — só muda o tamanho da cauda que fica de fora. A correção de verdade: parar de esperar no fim do Jogo e deixar a fila continuar em segundo plano **mesmo depois de a tela fechar**, corrigindo o Jogo já gravado conforme cada nota terminar.

### Desenho
- O escopo das avaliações do Difícil deixa de ser o `coroutineScope` de `GameController.run()` (que morre com o jogo) e vira um `CoroutineScope(SupervisorJob() + hardEvalDispatcher)` próprio, que só morre com o processo — a fila atrasada de uma vez rápida termina de avaliar mesmo com o jogador já na tela de Estatísticas.
- `GameController` ganha `onHardQualityReady: ((Seat, Int, Double) -> Unit)? = null`: chamado toda vez que uma nota termina, com o mesmo `ConcurrentHashMap` local de antes também sendo atualizado (então uma leitura de `xpDecisions()` enquanto o jogo ainda está rodando continua funcionando igual).
- `GameViewModel` não espera mais nada no fim do Jogo: grava o `MatchRecord` **na hora**, com o que já estiver pronto. Repassa `onHardQualityReady` para `GameController`, que enfileira na `WriteQueue` (a mesma fila durável usada por `enqueueSave`/`recordXp` — "sobrevive ao fim desta tela") uma chamada a `persistence.patchHardQuality(gameId, decisionIndex, hardQuality)`.
- `XpRepository.patchHardQuality(matchId, decisionIndex, hardQuality)`: encontra o Jogo entre os últimos guardados e substitui só aquela decisão. Sem efeito (silencioso) se o Jogo não existir mais (saiu da janela dos últimos 5) ou o índice não existir.
- **Decisão deliberada:** `patchHardQuality` não recalcula `XpState.hardLevel` — a média móvel daquele Jogo já foi fixada com o que existia na hora de `recordMatch`. Desfazer e refazer a média de todos os Jogos seguintes custaria mais do que vale para um ajuste tardio e tipicamente pequeno (poucas decisões da cauda). O efeito prático: o **histórico jogada a jogada** (gráfico e modal) sempre se completa; o **nível acumulado** não, mas isso é aceitável — ele já suaviza ao longo de várias partidas (`LEVEL_SMOOTHING`).
- `awaitPendingHardEvaluations`/`DEFAULT_HARD_EVAL_AWAIT_MILLIS` removidos: não fazem mais sentido com a fila sobrevivendo.

### Limite consciente
Isso sobrevive a sair da tela, mas não ao processo do app ser morto pelo sistema (Android pode matar o app em segundo plano a qualquer momento) — nesse caso, a cauda que ainda estava na fila se perde, como acontecia antes. É uma melhoria grande (cobre o caso comum: o jogador sai da tela mas o processo continua vivo por um tempo), não uma garantia absoluta.

### Onde cada parte mora
- `:data` (`XpRepository.kt`): `patchHardQuality` na interface e em `DataStoreXpRepository`.
- `:app` (`Persistence.kt`): `GamePersistence.patchHardQuality` (padrão `Unit`) e `DataGamePersistence` delegando ao `:data`.
- `:app` (`GameController.kt`): escopo durável, `onHardQualityReady`, remoção do mecanismo de espera.
- `:app` (`GameViewModel.kt`): grava sem esperar; `onHardQualityReady` enfileira o patch na `WriteQueue`.

### Testes
`XpRepositoryTest`: `patchHardQuality` corrige a decisão certa, não mexe no resto, não recalcula `hardLevel`, e não faz nada com `matchId`/índice inexistentes. `GameControllerTest`: com `enableHardXp`, `onHardQualityReady` é chamado para cada decisão avaliada, com o mesmo valor que acaba em `xpDecisions()`.

## Extensão 8: dois níveis (Médio e Difícil) e nível em estrelas (29/11/2026)

### O que é, em uma frase
Pedido do usuário: em vez de um nível só (o do Médio), acumular **dois níveis independentes** — um para cada métrica, cada um pela mesma fórmula de sempre (média móvel exponencial, α = 0.2) com a sua própria base de decisões (`quality` para um, `hardQuality` para o outro). O "Nível" mostrado no painel de XP passa a ser uma combinação dos dois, em **estrelas** (1 a 3), no mesmo estilo visual já usado para os robôs (`BotLevel.stars`, "★").

### Regra das estrelas (decisão do usuário, 29/11/2026)
Avaliada nesta ordem (a primeira que bater decide):
1. **3 estrelas:** nível do Difícil acima de 95.
2. **2 estrelas:** senão, nível do Médio acima de 75 **e** acima do nível do Difícil (sem nível do Difícil ainda, conta como "acima" — não é justo travar em 1 estrela só por o Difícil não ter nota nenhuma ainda).
3. **1 estrela:** nenhuma das duas acima.
4. Sem XP nenhum (os dois níveis nulos): "—", como já era.

### O que muda em `:data` (`XpRepository.kt`)
- `XpState.level` vira `XpState.mediumLevel` (mesmo cálculo de sempre, só o nome muda — sem migração, mesma convenção das extensões anteriores) e ganha `XpState.hardLevel` (cálculo idêntico, a partir de `hardQuality`).
- `recordMatch` calcula os dois de forma independente: cada um só olha as decisões em que a sua métrica não é nula; um Jogo sem nenhum `hardQuality` (`enableHardXp` desligado, ou multijogador) não mexe em `hardLevel`.
- `XpState.stars: Int?` — propriedade computada com a regra acima.

### Onde cada parte mora
- `:data`: `XpState`/`DataStoreXpRepository` acima.
- `:app` (`Persistence.kt`): `currentXpLevel()` continua devolvendo o nível do **Médio** (`mediumLevel`), gravado em `XpParticipant.humanLevel` só por compatibilidade com Jogos antigos; essa tabela não muda nesta extensão, só o "Nível" do topo do painel (**Extensão 9** adiciona `currentXpStars()`/`humanStars` e troca também a tabela Equipe/Adversário para estrelas).
- `:app` (`StatsScreen.kt`): o "Nível: N" do cabeçalho do painel de XP vira "Nível: ★★" (`xp.stars`), `"★".repeat(n)` como já se faz para os robôs; "Nível: —" sem XP nenhum, como antes.

### Fora de escopo / pontos em aberto
- **"Willian (81xp)" na tabela Equipe/Adversário** continua um número (nível do Médio), não estrelas — o pedido foi especificamente sobre o "Nível" do painel. Se o usuário quiser estrelas ali também, é uma decisão à parte. **Superado pela Extensão 9** (30/11/2026): o usuário pediu, e agora é estrelas ali também.
- **Estrelas "meio caminho"** (ex. 2 e meia): não existe — a régua é sempre um número inteiro de 1 a 3.

### Testes
`XpRepositoryTest`: `hardLevel` segue `hardQuality` independente de `mediumLevel`; um Jogo sem `hardQuality` nenhum não muda `hardLevel`; `XpState.stars` cobre as três faixas e os casos de borda (sem nível nenhum, sem `hardLevel` ainda).

## Extensão 9: estrelas na tabela Equipe/Adversário e indicador "robô pensando" (30/11/2026)

### O que é, em uma frase
Dois pedidos do usuário depois da Extensão 8: (A) trocar também o "Willian (81xp)" da tabela Equipe/Adversário por estrelas — supera o "fora de escopo" anotado na Extensão 8; (B) um indicador visível em **qualquer tela** enquanto houver avaliação do Difícil pendente em segundo plano (a fila da Extensão 7 sobrevive ao fechar a tela do jogo, e sem aviso nenhum o jogador não tinha como saber que ela ainda rodava).

### (A) Estrelas na tabela Equipe/Adversário
- `XpParticipant` ganha `humanStars: Int?` (ao lado de `humanLevel`, que fica só por compatibilidade com Jogos antigos já gravados — nada migra, mesma convenção das extensões anteriores): o mesmo instantâneo de `XpState.stars` no início do Jogo, capturado uma vez (como já se fazia com `humanLevel`/`mediumLevel`).
- `GamePersistence.currentXpStars()` (novo, ao lado de `currentXpLevel()`) lê `XpState.stars`; `GameViewModel` captura num `Deferred` próprio (`humanStarsAtStart`, mesmo padrão de `humanLevelAtStart`) e passa para `buildMatchRecord`.
- `StatsXpDetail.kt` (`TeamCell`): a célula do humano usa `participant.humanStars` com `"★".repeat(it)`, no mesmo formato que a célula do robô já usava (`stats_xp_team_human` virou `"%1$s %2$s"`, igual a `stats_xp_team_bot`).

### (B) Indicador "robô pensando" em qualquer tela
- `HardEvalMonitor` (objeto novo em `:app`, `game/HardEvalMonitor.kt`): fila **global do processo** (não por `GameController`, porque mais de um Jogo pode ter avaliação pendente ao mesmo tempo) de tarefas `Task(id, roundNumber, turnNumber, queuedAtMillis, startedAtMillis, completedIterations, totalIterations)`. `enqueue`/`start`/`complete` chamados de `GameController.scheduleHardEvaluation` (antes/depois de `xpHardScorer.evaluate`, com `try/finally` para nunca vazar uma tarefa "presa" se a avaliação lançar).
- **Percentual real, não estimado** (correção 30/11/2026, a pedido do usuário): a primeira versão estimava o % pelo tempo decorrido contra a duração média de avaliações já concluídas — funcionava, mas era só um palpite. Agora `Ismcts.evaluate` ganhou um parâmetro `onProgress: ((completed, total) -> Unit)?`, chamado depois de cada iteração de verdade do laço de busca (nunca em `search`, a escolha de jogada ao vivo, que não tem indicador nenhum ouvindo); `HardBot.evaluate` só repassa. `GameController.scheduleHardEvaluation` passa um `onProgress` que chama `HardEvalMonitor.updateProgress(id, completed, total)` a cada iteração. `progressOf(task)` agora é só `completedIterations * 100 / totalIterations` (0..99, nunca 100 — a tarefa só sai da lista quando `complete` for chamado, depois da própria busca terminar); `null` **só** até a primeira iteração reportar (a busca ainda nem começou a iterar de fato) — não tem mais nada estimado, zero custo fora da XP (`onProgress` é `null` em qualquer outro uso do `HardBot`).
- `HardEvalIndicator` (`ui/theme/HardEvalIndicator.kt`): ícone flutuante no canto inferior direito, visível em cima de qualquer tela (montado em `AppNavHost`, ao lado de `NearbyPresence`, fora do `NavHost`) — some sozinho quando a fila esvazia. Um anel giratório (`CircularProgressIndicator` indeterminado) com a imagem "pensador" de um personagem fixo (`BotCharacter(SOBRIO, SENIOR)`, só o ícone do indicador, não liga a nenhum robô da mesa) no meio. Toque abre um `GDialog` com a lista das tarefas (fila ou calculando, com a partida/jogada e o % real de quem já começou).
- **Decisão de alcance**: o indicador é por processo, não por Jogo — se dois Jogos tiverem fila pendente ao mesmo tempo (um fechando enquanto outro já começou), o indicador soma as duas sem distinguir qual é qual (a jogada mostrada já diz "Partida N, jogada M", o suficiente para o jogador entender do que se trata).

### Onde cada parte mora
- `:data` (`XpRepository.kt`): `XpParticipant.humanStars`.
- `:app` (`game/XpMatchRecord.kt`, `game/Persistence.kt`, `ui/game/GameViewModel.kt`): `humanStarsAtStart`/`currentXpStars()`.
- `:app` (`ui/stats/StatsXpDetail.kt`): `TeamCell`.
- `:ai` (`hard/Ismcts.kt`, `hard/HardBot.kt`): `onProgress` da busca.
- `:app` (`game/HardEvalMonitor.kt`, `game/GameController.kt`, `ui/theme/HardEvalIndicator.kt`, `ui/AppNavHost.kt`): indicador.

### Testes
`XpMatchRecordTest`: `humanStarsAtStart` entra só como `humanStars` do assento humano (nunca do robô), igual a `humanLevel`. `HardEvalMonitorTest`: `enqueue`/`start`/`complete` mantêm a fila coerente (identificadas pelo `id`, sem depender da lista inteira — a suíte toda compartilha o mesmo objeto); `updateProgress`/`progressOf` cobrem sem relatório ainda (null), com relatório parcial e completo (nunca 100). `HardBotEvaluateTest`: `onProgress` chamado uma vez por iteração real, em ordem, 1..`iterations`, sempre com o total certo. `GameControllerTest`: a fila global fica vazia depois que toda avaliação termina (sem vazar tarefa).

## Extensão 10: nota do Jogo e os dois níveis por extenso no painel (30/11/2026)

### O que é, em uma frase
Pedido do usuário: no quadro XP de desempenho, mostrar, para o Jogo mostrado no carrossel, a nota do jogador naquele Jogo pelas duas métricas (Médio e Difícil); e, logo abaixo do nível em estrelas (Extensão 8), os dois níveis acumulados por extenso (não só o resumo em estrelas).

### O que muda
- **Nota do Jogo**: nova linha "Nota do jogador neste Jogo — Médio: N · Difícil: M", entre "Tipo: ..." e a tabela Equipe/Adversário. É a **média das decisões daquele Jogo** pontuadas por cada métrica (`selectedMatch.decisions.mapNotNull { it.quality }.average()` e o mesmo para `hardQuality`) — diferente do nível acumulado (que soma Jogos inteiros com a média móvel, Extensão 8): aqui é só o desempenho **daquele** Jogo. "—" numa métrica sem nenhuma decisão pontuada por ela (Jogo antigo sem `hardQuality` nenhuma, por exemplo).
- **Níveis por extenso**: nova linha "Médio: N · Difícil: M" logo abaixo da linha de estrelas do cabeçalho do painel — sempre visível (mesmo sem nenhum Jogo guardado, já que o nível acumulado é independente do carrossel). "—" na métrica sem nota ainda.
- Dois helpers novos em `StatsXpDetail.kt` (visíveis a `StatsScreen.kt`, mesmo pacote): `formatXpLevel(level: Double?)` (arredonda, "—" se `null`) e `formatMatchNote(decisions, score)` (média dos `score(decision)` não nulos, "—" se nenhum).

### Onde cada parte mora
- `:app` (`ui/stats/StatsXpDetail.kt`): `formatXpLevel`, `formatMatchNote`.
- `:app` (`ui/stats/StatsScreen.kt`): as duas linhas novas no painel.
- `:app` (`res/values/strings.xml`): `stats_xp_level_detail`, `stats_xp_game_note`.

### Testes
`StatsXpFormattingTest` (novo): `formatXpLevel` arredonda e mostra "—" sem nível; `formatMatchNote` tira a média só das decisões pontuadas por aquela métrica (uma lista com `quality`/`hardQuality` misturados, inclusive `null`) e mostra "—" sem nenhuma pontuada (lista vazia ou todas `null`).

## Extensão 11: contador de jogada no modal "Jogadas do Jogo" (30/11/2026)

### O que é, em uma frase
Pedido do usuário: no modal *Jogadas do Jogo*, cada bloco já tinha um índice interno (`MoveBlock`'s `index`, só usado nas tags de teste) mas nada **visível** dizia a qual jogada do jogador aquele bloco se refere — agora aparece "Jogada N de M" no topo de cada bloco (`index + 1`, 1-based, sobre o total de jogadas do Jogo).

### O que muda
- `MatchMovesDialog` passa `turns.size` para `MoveBlock` (novo parâmetro `total`).
- `MoveBlock` ganha uma `Text` com `stringResource(R.string.stats_xp_move_number, index + 1, total)` antes de "Mão no início da jogada" (tag `stats-xp-move-<i>-number`).

### Onde cada parte mora
- `:app` (`ui/stats/StatsXpDetail.kt`): `MatchMovesDialog`, `MoveBlock`.
- `:app` (`res/values/strings.xml`): `stats_xp_move_number`.

### Testes
Sem teste automatizado novo (texto simples derivado de `index`/`total`, já cobertos indiretamente pelos testes existentes de `MatchRecord.turns()`); conferido lendo o código — `index`/`total` já vinham corretos para as tags de teste existentes.

### Pergunta do usuário no mesmo pedido: por que um descarte de 3 preto não teve nota do Difícil?
Investigado (sem alterar código): o bloco mostrava a nota do Médio (100) mas nenhuma nota do Difícil para o descarte final da jogada, enquanto as ações anteriores da mesma jogada tinham as duas. Descartado como causa: `Ismcts`/`Determinization` só lança por causa de um 3 preto travando o lixo quando o assento da vez **precisa** pegar o lixo para comprar (monte e morto vazios, `Determinization.kt:78`) — não é o caso de uma decisão de **descarte** (fase `PLAYING`, não `AWAITING_DRAW`), então essa exceção não se aplica aqui. A hipótese de atraso (avaliação ainda na fila) foi testada e descartada pelo usuário: no momento do print o ícone "robô pensando" (Extensão 9) **não** estava visível, ou seja, não havia nada pendente — a avaliação já tinha terminado. Causa confirmada: `HardBot.evaluate` (`ai/src/main/kotlin/com/gtranca/ai/hard/HardBot.kt:167`) devolve `null` de propósito quando `best == worst`, isto é, quando a busca não encontrou nenhuma jogada candidata melhor que as outras (todas empatadas na avaliação). Não é bug — é a nota "não há o que discriminar aqui", e por isso nunca aparece para esse descarte específico.

## Extensão 12: Fase 4 — XP na mesa multijogador local (30/11/2026)

### O que é, em uma frase
Pedido do usuário: "Implemente a fase 4" (a do plano original, acima: "cada aparelho só avalia e guarda a XP do seu próprio jogador" na mesa multijogador local), aceitando pagar o custo do Difícil sem se preocupar ("nas validações que fiz, o custo da análise do nível difícil ficou irrelevante"). Antes desta extensão, a mesa multijogador local não gravava **nada** (nem XP, nem Estatísticas gerais de vitória/derrota — só o jogo salvo/"Continuar" era proibido por regra, §16.12; o resto simplesmente nunca tinha sido ligado).

### Por que o desenho original não dava pra copiar direto
O plano original (Decisão 2/Fase 4, 2) supunha "cada aparelho já tem a `PlayerView` certa" — verdade, mas a arquitetura real do multijogador (`:net`/`MultiplayerHost`/`MultiplayerDriver`, construída depois deste plano) não tem um `GameController` por aparelho: só o **anfitrião** tem um `GameController` de verdade (com TODOS os assentos, inclusive os convidados, modelados como `HumanPlayer` dentro dele); um **convidado** não tem motor nenhum, só a `GameSnapshot`/`PlayerView` do próprio assento, recebida por rede (`TableDriver`/`MultiplayerDriver`). Por isso a captura da Extensão 4 (dentro do `GameController`, usada pelo jogo offline) não serve aqui: ligar `enableHardXp` no `GameController` do anfitrião avaliaria (e tentaria gravar) a XP de **todos** os assentos, inclusive dos convidados, no aparelho errado.

A avaliação roda em `GameViewModel.submit(action, requestId)` (`:app`), o único ponto por onde QUALQUER jogada deste aparelho passa, seja o jogo offline (`LocalTableDriver`) ou a mesa multijogador (`MultiplayerDriver`, anfitrião ou convidado) — `controller.state.value` nessa função é sempre a vista **deste** aparelho (`GameSnapshot.viewerSeat`/`view`/`humanLegal`), não a de ninguém mais, então "cada aparelho avalia só o seu jogador" continua verdade, só que capturado uma camada acima do que o plano original desenhou. Nunca roda para o jogo offline (ali a Extensão 4 já captura dentro do `GameController`, antes de chegar a `submit`) nem para a mesa online (Fase 5, fora de escopo — `multiplayer` também vale lá, mas `OnlineGame.kt` nunca passa `persistence`, então o guard `persistence != null` já basta para não gastar nada à toa).

### O que muda em `:app` (`ui/game/GameViewModel.kt`)
- `submit(action, requestId)`: captura a `GameSnapshot` **antes** de chamar `controller.submit` (que pode mudar o estado na hora); se aceita e `multiplayer && persistence != null`, chama `recordMultiplayerXpDecision`.
- `recordMultiplayerXpDecision(snap, action)`: mesma lógica de captura que o `GameController` já faz para o jogo offline (Extensões 1 a 5) — `MediumBot(Random(0)).evaluate(view, legal, action)` para a nota do Médio, `RedLed.marks(view)`/`HumanTurnResolver.highlightedCards` para as marcas dos boosters, `snap.turnRedThrees`/`turnRedThreeAfter` (já publicados por `GameSnapshot`, por assento) para os 3 vermelhos da vez, `PublicEvent.of(view.discardPile, seat, action)` para o evento. Acumula num `MutableList<XpDecision>` próprio deste `GameViewModel` (`mpDecisions`, trancado por `mpXpLock` — pode ser lido por `mpXpDecisionsSnapshot()` enquanto a nota do Difícil ainda escreve em segundo plano).
- `scheduleMultiplayerHardEvaluation`: mesmo desenho da Extensão 9 — `HardEvalMonitor.enqueue`/`start`/`updateProgress`/`complete`, reaproveitando o indicador global "robô pensando" (já é por processo, não por `GameController`, então funciona sem mudança nenhuma); ao terminar, chama `onHardQualityReady` (já existia, Extensão 7) para corrigir o Jogo já gravado.
- Ao fim do Jogo (`Stage.GAME_OVER`): ramo novo, ao lado do `if (!multiplayer)` que já lia `GameController.xpDecisions`, montando o `MatchRecord` com `humanSeat = snapshot.viewerSeat` (não mais fixo em `Seat(0)` — o assento deste aparelho pode ser qualquer um na mesa multijogador) e `decisions = mpXpDecisionsSnapshot()`.
- `debitStake`: ganhou o guard `&& !multiplayer` — a aposta em grupo (§16.13) já é debitada pela própria `GroupBetLedger` (`MultiplayerHost`); sem o guard, ligar `persistence` aqui também dobraria a cobrança.
- **Decisão do usuário (30/11/2026):** junto com a XP, a mesa multijogador local passa a contar nas Estatísticas gerais de vitória/derrota (`persistence.finish`), do mesmo jeito que o jogo offline já faz — não ficou restrito só à XP.

### Simplificação assumida (ponto em aberto)
A nota do Difícil desta mesa (`mpHardScorer`, um `HardBot` só deste aparelho) **nunca recebe `observe()`** das jogadas dos outros assentos — ao contrário do jogo offline, onde `GameController` alimenta `xpHardScorer.observe(event)` a cada ação de qualquer assento (Extensão 4), aqui isso precisaria de um histórico público completo trafegando entre aparelhos (o anfitrião já transmite cada `Played` a todos, mas remontar isso em `GameSnapshot`/`turnEvents`, que só traz a vez mais recente por assento, sairia do escopo razoável desta entrega). Efeito: a determinização de cada avaliação parte de uma `PublicHistory` vazia — ainda funciona (mesmo contrato de `null` quando a busca não tem o que discriminar, nunca lança), só um pouco menos afiada que a do jogo offline (perde o reforço de "carta sabida" de uma puxada do lixo anterior). Se isso se mostrar relevante na prática, é um refinamento a decidir depois, não um bug.

### Participante humano real em outro assento (Equipe/Adversário)
O jogo offline sempre tem robô nos assentos sem humano; a mesa multijogador pode ter **outro jogador humano real** ali, e o modelo de `XpParticipant` só tinha "é o humano deste aparelho" ou "é robô, com dificuldade/personagem". `XpParticipant` ganhou `val isRobot: Boolean = true` (`:data`, padrão preserva o jogo offline e Jogos antigos, sem migração): `buildMatchRecord` calcula `isRobot = !isHuman && persona.character != null` (um assento sem personagem de robô sorteado, numa mesa multijogador, só pode ser outro humano real — `MultiplayerTable.buildPersonas` já distingue os dois casos). `difficultyId`/`profileCode` só são preenchidos quando `isRobot`. `TeamCell` (`StatsXpDetail.kt`) ganhou um terceiro ramo (`!isHuman && !isRobot`): mostra só o nome (`stats_xp_team_other_human`), sem estrelas nem avatar de robô — a XP desse outro jogador fica no aparelho dele, nunca compartilhada. "Tipo" (`StatsScreen.kt`) também passa a dizer "Mesa multijogador local" em vez de "Contra robôs locais" quando `hasOtherHumans(match)` é verdadeiro (fecha o "fora de escopo" da Extensão 2 sobre essa frase).

**BUG relatado 02/12/2026 (print do usuário):** este terceiro ramo usava `livePersona ?: Persona(participant.name...)` como fallback — mas `livePersona` é sempre a persona AO VIVO **deste aparelho** (a mesma do 1º ramo, `isHuman`), nunca a de outro assento. Como `livePersona` quase sempre existe, a célula do parceiro mostrava o avatar e o nome do PRÓPRIO jogador duplicados, e nunca os dados reais do parceiro. Corrigido removendo o fallback (`Persona(participant.name.ifEmpty { ... })`, sem `livePersona` nenhum): este ramo nunca tem foto de outro aparelho mesmo (só o nome é conhecido), então o medalhão com a inicial é o resultado certo, não um bug.

### Onde cada parte mora
- `:data` (`XpRepository.kt`): `XpParticipant.isRobot`.
- `:app` (`game/XpMatchRecord.kt`): cálculo de `isRobot`/`difficultyId`/`profileCode`.
- `:app` (`ui/game/GameViewModel.kt`): captura, fila do Difícil, gravação ao fim do Jogo, guard do `debitStake`.
- `:app` (`ui/AppNavHost.kt`, `MultiplayerGameDestination`): passa `persistence = DataGamePersistence(data)`.
- `:app` (`ui/stats/StatsXpDetail.kt`, `StatsScreen.kt`): `TeamCell` (terceiro ramo), `hasOtherHumans`, "Tipo" condicional.
- `:app` (`res/values/strings.xml`): `stats_xp_team_other_human`, `stats_xp_type_multiplayer`.
- `:app` (`game/Persistence.kt`): comentário de `recordXp` atualizado (deixa de dizer "fora do escopo" para multijogador).

### Testes
`MultiplayerXpTest` (novo, `:app`): com um `TableDriver` falso que aceita a jogada e muda para `GAME_OVER`, confirma que a mesa multijogador local grava um `MatchRecord` (uma decisão, assento certo, sem debitar a aposta de novo, sem deixar tarefa presa no `HardEvalMonitor`) e, num segundo teste, que a mesma mesa sem `persistence` (equivalente à mesa online) não grava nada nem enfileira o Difícil. Suíte completa (`:app`, `:data`, `:ai`, `:core-engine`) sem regressão.

### Fora de escopo / pontos em aberto
- **Observação cruzada entre aparelhos para a nota do Difícil** (acima, "Simplificação assumida"): plumbing de um histórico público completo entre aparelhos, se a qualidade da nota se mostrar insatisfatória na prática.
- **Nível/estrelas do adversário ou parceiro humano**: continua fora (Extensão 1/2/9) — cada aparelho só vê a própria XP; não há sincronização nem ranking entre jogadores reais ainda (isso é Fase 5, online).
- **Reconexão/sucessão do anfitrião (§16.10) no meio de decisões pendentes do Difícil**: não testado explicitamente; `mpHardEvalScope` é por `GameViewModel` (por aparelho), então sobrevive à troca de anfitrião do mesmo jeito que sobrevive a sair da tela (Extensão 7) — seria perdido só se o processo do aparelho fosse encerrado.
