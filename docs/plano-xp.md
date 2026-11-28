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
