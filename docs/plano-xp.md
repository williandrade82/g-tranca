# Plano: XP de desempenho

## O que é, em uma frase
Uma pontuação de desempenho (XP) por jogador, independente de vencer ou perder, que mede o quanto cada decisão dele (comprar do monte / pegar o lixo, baixar, descartar) se aproxima da melhor jogada legal disponível naquele momento, segundo a heurística do bot Médio — para destacar quem joga bem de quem erra ou joga sem motivo, sem depender da sorte da distribuição.

## Decisões do usuário (28/11/2026)
| # | Decisão |
|---|---|
| 1 | Referência da "jogada certa": a heurística do **Médio** (`MediumBot`) por agora. O **Difícil** (ISMCTS) fica como possibilidade futura, não comprometida nesta entrega — é caro (até 800 ms/decisão) e tem ruído de amostragem, então não serve para reavaliar jogadas em lote. |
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

### Fase 4 (depois) — Multijogador local
Reaproveita a Fase 1 sem mudanças; só precisa cada aparelho chamar o avaliador para o seu próprio humano.

### Fase 5 (depois, fora deste plano) — Online + ranking
Depende do `online-backend-dev` e de um serviço/tabela de ranking ainda não desenhados. Não iniciar sem um plano próprio.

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
