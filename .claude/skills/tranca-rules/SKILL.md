---
name: tranca-rules
description: Referência para implementar ou testar regras da Tranca do G-Tranca. Use antes de escrever código ou testes do motor, ao revisar regras, ou quando surgir dúvida sobre o comportamento de uma jogada.
---

# Regras da Tranca no código

A especificação é `definition.md`. Esta skill não a substitui: ela indica **como** transformar cada regra em código e testes.

## Fluxo para uma regra nova ou alterada
1. Localize a seção (`§N.N`) em `definition.md`. Se a regra não existir ou for ambígua, **pare e pergunte ao usuário**; não escolha por conta própria.
2. Escreva testes no `:core-engine` citando a seção no comentário. Cubra o caso permitido **e** o proibido.
3. Implemente em `legalActions` (o que pode) e em `apply` (o efeito).
4. Atualize `docs/rules-traceability.md` (tabela: Seção | Regra resumida | Testes).
5. Rode `.\gradlew.bat :core-engine:test`.

## Construção de cenários de teste
Use o builder de estado `RoundStateBuilder` e os helpers `c("7H")`/`cards("7H 8H 9H")` de `core-engine/src/test/.../EngineTestSupport.kt` para montar mãos, lixo, mesa e monte exatos, em vez de embaralhar (monte: 1ª carta = topo; lixo: última = topo). Notação de cartas: `"7H"`, `"QS"`, `"AD"`, `"2C"` (naipes H, D, S, C; `10` como `"TH"`; `'` no fim marca a cópia do 2º baralho, ex.: `"7H'"`).

`legalActions` é completa **a menos de cartas idênticas**: cada classe de jogada aparece uma vez com cartas representativas. Nos testes, compare ações por valor e naipe quando a cópia do baralho não importar.

## Casos difíceis (sempre testar)
- §5.1 pegar o lixo: topo + 2 cartas da mão (incluindo coringa da mão), topo em conjunto existente; **proibido** combinar o topo com outras cartas do lixo.
- §5.3 3 preto no topo trava só o próximo jogador; depois disso ele vai para a mão junto com o lixo.
- §5.4 coringa no topo **pode** ser pego: ele é o único coringa do conjunto (mão entra só com naturais); conjunto novo com ≥2 naturais da mão ou acréscimo a conjunto sem coringa; leva todo o lixo.
- §6.2 A-2-3 e K-A-2 inválidos; maior sequência 4…A; nenhum 3 em conjunto.
- §6.3 máx. 1 coringa; situação do coringa definida pelas naturais: **travado** no buraco (5-2-7), **solto** na ponta sem valor fixo (6-7-2 aceita 8, 5, 5-4 ou só 4, que o trava no 5) ou **sem posição** na sequência 4..A completa; a natural do buraco libera o coringa e é sempre aceita; coringa **pode** entrar em canastra limpa, que passa a ser suja (evitar isso é estratégia do bot, não regra do motor).
- §6.4 grupos do mesmo número podem se repetir (inclusive quando as cartas caberiam no existente); sequências do mesmo naipe também, inclusive encostadas numa existente (a antiga proibição da "continuação" foi retirada em 30/12/2026; acrescentar ou abrir outra é estratégia); sequências nunca se unem e o jogador indica o conjunto de destino ao acrescentar.
- §6.5 reposição em cadeia de 3 vermelho; 3 vermelho na distribuição e no morto; sem monte nem morto → sem reposição. Toda troca é pública (§3.5): entra em `RoundState.redThreeLog` (`RedThreeLaid(seat, card, atDeal)`) na ordem real, com o assento de quem baixou (em duplas, qual parceiro); a reposição não entra (é oculta). As reposições que ficaram na mão **na distribuição** ficam em `RoundState.dealReplacements` (por assento, histórico) e só o próprio assento as vê em `PlayerView.ownDealReplacements` (as ainda na mão); nunca expor as de outro assento (nem do parceiro). Campo só informativo, não muda o jogo.
- §8 ficar sem cartas só se resultar em morto ou batida.
- §9.2 morto direto continua a jogada; §9.3 morto indireto só na próxima vez; duplas: só um morto por dupla.
- §10 morto vira monte (apenas um, se houver dois); compra impossível → fim sem vencedor (salvo pegar o lixo).
- §11 batida exige morto do lado + canastra do lado; baixando tudo ou descartando a última carta.
- §12 3 vermelho na mesa +100 só se o lado tiver canastra (limpa ou suja), senão –100 cada (com ou sem vencedor); –100 por morto não pego; batida +100 só com vencedor. **Cartas na mesa** somam depois dos especiais (`SideScore.tableCards`, `tableCardPoints`): toda carta de todo conjunto do lado (canastra ou não) e cada 3 vermelho baixado, sempre: 3 vermelho +5 (logo +105 com canastra, −95 sem), 4 a 10 +8, J/Q/K/A +10, coringa +10 qualquer que seja a carta que representa. Ex.: canastra limpa 4..9♥ = 248. Valores da mesa (`RuleSet.table*Points`) separados dos da mão (`hand*Points`). `SideScore.tableCards` tem padrão zero para o JSON salvo antigo continuar legível.
- §13 `>=` pontuação-alvo; empate no topo → nova partida.
- §5.1/§5.4 `discardPickupRequiresSingleOrigin`: ligado, acréscimo do topo do lixo só sozinho; `LegalActions.FastCheck` tem ramo próprio para `TakeDiscardPile.AddToMeld` e precisa da mesma checagem que `RoundEngine.takeDiscardPile` (confira com o teste de equivalência atalho × referência).
- §11.3 `revealHandsOnGoOut`: só muda `viewFor` (`PlayerView.revealedHands`), e só com a partida encerrada (`Phase.FINISHED`, com ou sem batida); nada em `legalActions`/`apply`. Campo novo da vista precisa ser copiado à mão em `SeatView` (`:net`) e `OnlineSeatView` + `MatchSession.viewOf` (online).
- §5.7 `discardPileVisible`: regra 100% de apresentação; `:core-engine` só guarda o valor do parâmetro, sem `legalActions`/`apply`.
- §6.7 `openWithMinCardsPastHalfScore`: a mesa do lado é estruturalmente vazia enquanto `openingPending`, porque `Discard` fica ilegal (`MUST_OPEN_OR_BURN_BEFORE_DISCARD`) **só depois que o lado já baixou algo nesta jogada** — por isso "cartas já baixadas nesta tentativa" é só somar `tableOf(side).melds`, sem contador à parte, e o gate de `discard` é simplesmente `melded > 0` (nunca `>= required` enquanto `openingPending`, por invariante: `resolveOpening` já teria zerado `openingPending` nesse caso). **Achado de 19/12/2026**: sem nenhum conjunto baixado nesta jogada (mesa do lado vazia), comprar/pegar o lixo e descartar é sempre livre e sem custo — a trava não é pra abrir o jogo, é só pra quem já tentou e ficou no meio do caminho; a exigência (valor e partida) passa intacta para a próxima vez (parceiro, em duplas, ou o próprio assento). Pela mesma razão, `Action.BurnOpeningAttempt` só é legal havendo algo pra desfazer (`BURN_NOT_ALLOWED` se a mesa do lado estiver vazia) — "queimar" não se aplica a quem não tentou. `Action.BurnOpeningAttempt` desfaz (mão e lixo voltam a como estavam antes da jogada) e soma +2 ao valor, mas **não termina a jogada**; pode queimar mais de uma vez. `openingBurnedThisTurn` ficou **só informativo** (não condiciona mais o gate, que depende só de `melded > 0`) — útil pra UI distinguir "acabou de queimar" de "nunca tentou". A exigência (e o valor elevado por queimada) é **do lado**, não do assento: em duplas, qualquer parceiro completa a abertura em qualquer jogada, e `openingPending`/`openingMinCards` sobrevivem à passagem de vez — inclusive pela vez inteira do **outro** lado — porque só `openingDiscardPickup`/`openingBurnedThisTurn` são resetados em `beginTurn` (são da jogada, não do lado). O gatilho ("metade da pontuação-alvo") é **permanente por jogo** mesmo que o total caia depois: não dá pra derivar só do `totals` atual, tem que varrer os totais parciais de `Match.history` (ver `MatchEngine.withOpeningState`). **Bots (`:ai`)**: sem checar se a mão alcança o valor exigido, um bot determinístico repete pra sempre baixar o mesmo conjunto (que nunca fecha) e queimar a tentativa — achado de 19/12/2026 no Médio, estendido ao Fácil no mesmo dia (achado do `rules-auditor`: a válvula de escape probabilística do `mistakeRate`/`PlayStyle.easyMeldSkip` só mascarava a falha, não a corrigia). A defesa (`OpeningGate.kt`, compartilhada pelos dois) só deixa tentar baixar/pegar o lixo quando existe combinação alcançável que feche o valor; ver `MediumBotTest`/`HardBotTest`/`EasyBotTest` (seção "§6.7"). **Achado do usuário, mesmo dia**: isso deixava o Fácil infalível numa conta que um iniciante erraria (ver a conversa toda); agora, com `mistakeRate`, o Fácil pode de propósito tentar uma baixa isolada que não fecha mesmo sabendo (via `openingLock`) que não fecharia — simulando o erro humano —, mas **nunca mais de uma queimada por tentativa**: a checagem roda só enquanto `PlayerView.openingBurnedThisTurn` for falso (`EasyBot.choosePlaying`/`chooseDraw`), senão reproduziria a mesma distribuição geométrica sem teto do problema original. Médio e Difícil continuam infalíveis nessa conta de propósito (não representam iniciantes).

## Invariantes (property-based tests com Kotest)
Para partidas aleatórias com semente:
- Total de cartas sempre 104 (mãos + monte + lixo + mortos + mesa).
- Nenhum conjunto na mesa viola §6.2/§6.3.
- Nenhum jogador fica sem cartas fora das condições de §8.
- `apply` de qualquer ação de `legalActions` nunca lança exceção.
- §3.5 / §6.5 por lado, as cartas de `redThreeLog` dos assentos do lado == `redThrees[side]`, na mesma ordem; trocas da distribuição (`atDeal`) antes das da jogada (helper `redThreeLogViolation()` em `EngineTestSupport.kt`).
