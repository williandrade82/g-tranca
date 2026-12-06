# Plano: 100 pontos para a distribuição certeira

Status (14/11/2026): **Fases 1–3 (motor, bots, UI local) e Fase 4 no multijogador local implementadas**; o online (Fase 4 em `online/contracts`/`:online-client`/`game-service`) continua pendente. Fluxo de sempre: `definition.md` primeiro, depois `docs/telas-app.md`, depois testes, código, `rules-auditor`, um commit por etapa, APK com hash.

## O que é a regra, em uma frase
Antes da distribuição, quem vai distribuir (jogador 2) e quem vai distribuir o morto (jogador 3) **tentam adivinhar**, numa barra deslizante, o tanto certo de cartas (44 ou 22 para a mão, conforme o modo; 22 para o morto). **Acertar não muda nada na distribuição real** — ela continua exatamente como é hoje (11 por mão, 11 por morto, nos estilos de animação já implementados). Acertar só rende **+100 pontos** de bônus para o lado. É um minijogo de sorte/pontaria encaixado antes da distribuição, não uma regra de distribuição nova.

## Decisões do usuário (13/11/2026)
| # | Decisão |
|---|---|
| 1 | Confirmado: a seleção na barra é só um palpite. A distribuição real de cartas (11/11) não muda em nada. |
| 2 | No modo 1×1 (2 assentos), "o anterior ao anterior" cai de volta em quem abriu o jogo — **mantém assim**: quem abre a partida também é quem distribui o morto (acumula os dois papéis). |
| 3 | Fatiamento: **tudo junto** — motor, bots, UI, multijogador local e online no mesmo desenvolvimento (não faseado em offline-primeiro / online-depois). As fases abaixo são só a ordem de implementação dentro desse desenvolvimento único, não etapas de entrega separadas para o usuário validar. |
| 4 | A regra é um **parâmetro configurável** em `RuleSet`/perfis de regras (§14.2/§14.3), podendo ser desligada numa mesa. |

## Papéis e ordem (confirma a leitura do pedido)
- Jogador 1 = quem abre a partida (já sorteado hoje, §4.1).
- Jogador 2 = o anterior a ele no sentido de jogo (§4.2, anti-horário) → **distribui a mão**.
- Jogador 3 = o anterior ao jogador 2 → **distribui o morto**.
- Em duplas (4 assentos): 1, 2 e 3 são três pessoas/duplas diferentes.
- Em individual (2 assentos): jogador 3 == jogador 1 (decisão #2 acima).

## Onde a regra entra no `definition.md`
- Nova subseção **§3.6 "Distribuição certeira"**, dentro de "3. Distribuição das Cartas", citando que não altera as contagens de §3.1/§3.2 — só decide um bônus.
- Nova linha em **§12.1 Pontos na mesa**: "Distribuição certeira: +100 para o lado de quem acertou a largura certa no palpite (mão ou morto), só se o parâmetro `dealGuessBonusEnabled` estiver ligado".
- Novo parâmetro em **§14.2**: `dealGuessBonusEnabled` (bool, padrão a decidir — provavelmente `true`, já que é a regra nova sendo adicionada) e taxas de acerto dos robôs em **§14.5** (Fácil 5%, Médio 15%, Difícil 25%).
- `docs/telas-app.md`: novo modal "Cartas para a distribuição" / "Cartas para o Morto" (glossário + comportamento), a reação de vitória/"não foi dessa vez" em tela cheia, e a reação reduzida (confete/tremor) na pílula dos adversários.

## Fase 1 — Motor (`:core-engine`), TDD com `rules-engine-dev`
1. Helper de assento: falta um `previousSeat`/`seatBefore` simétrico ao `nextSeat` existente (`Seats.kt:54`) para derivar jogador 2 e jogador 3 a partir de `firstSeat`.
2. Novo parâmetro `dealGuessBonusEnabled: Boolean` em `RuleSet`.
3. Novo sub-estado de round, algo como `DealGuessState` (fases: aguardando palpite do jogador 2 → aguardando palpite do jogador 3 → resolvido), guardando: assento de cada papel, o alvo (largura certa), o que cada um escolheu (`start`, `end`) e se acertou. Vive dentro de `RoundState`, antes de a primeira vez poder começar (hoje a distribuição já "acontece" de uma vez em `Deal.kt`; esse sub-estado é só o minijogo, não re-executa `deal`).
4. Novas `Action`s (ex.: `Action.GuessDealRange(seat, start, end)`) validadas por `legalActions` como qualquer outra jogada — só o assento certo, na fase certa, pode agir; `start`/`end` dentro dos limites mínimo/máximo calculados a partir do baralho restante (não hardcoded: `baralho total − já reservado pelo jogador 2`, respeitando os limites citados no pedido).
5. Pontuação: ao resolver cada palpite (acerto ou erro), registrar o evento (para a UI encenar a reação) e, se acerto, somar +100 ao `SideScore` do lado correspondente — entra em §12.1 como mais uma linha, igual às outras.
6. Reprodutibilidade: a correção do palpite humano é determinística (compara `end - start` com o alvo); os palpites dos **robôs** usam o RNG com semente injetada do jogo (mesmo princípio já usado nesta sessão para `DealStyle`), nunca `Random` global.
7. Testes citando `§3.6`/`§12.1`: acerto em duplas (44) e individual (22), acerto do morto (22), erro, parâmetro desligado (nenhum bônus, nenhuma fase de palpite), caso 1×1 (jogador 1 == jogador 3), limites min/max do morto.

## Fase 2 — Bots (`:ai`)
1. Quando é a vez de um bot "distribuir" (mão ou morto), ele escolhe `start`/`end` via o RNG do jogo: com probabilidade da sua `Difficulty` (5/15/25%) escolhe a largura certa (qualquer posição válida dentro do range, já que só a largura importa); caso contrário, uma largura errada.
2. Delay de decisão do bot nesse momento deve usar o mesmo padrão de "pensando" já usado nas jogadas normais, para a UI ter tempo de mostrar a barra "rodando" antes do bot "tocar" duas vezes.
3. Teste de taxa de acerto por amostragem de sementes (como os testes de bot já fazem), e um teste `:sim` headless opcional para checar que a tabela de pontuação com o bônus não quebra simulações longas.

## Fase 3 — UI (`:app`), com `android-ui-dev`
1. **Modal de seleção** ("Cartas para a distribuição" / "Cartas para o Morto"): imagem `docs/img/selecao_de_cartas.png` de fundo; a imagem `docs/img/indicador_e_barras.png` precisa ser **recortada** em 3 recursos: o indicador (seta+bolinha), a barra azul (fundo) e o segmento verde (faixa selecionada) — trabalho de preparação de asset antes de codificar a tela.
   - Primeiro toque: marca Início com o estágio atual do indicador (indicador continua correndo).
   - Segundo toque: para o indicador; resolve Início/Fim conforme a regra de "se o valor atual for menor/maior que o Início" do pedido; preenche os 3 campos (Início/Fim/Total).
   - Número de estágios da barra = cartas disponíveis para aquele papel (jogador 2: baralho inteiro; jogador 3: o que sobrou, já clampado aos limites min/max vindos do motor).
   - Modal só aparece na tela de quem tem a vez de escolher; nos outros aparelhos (multijogador/online) não aparece nada até o resultado.
2. **Monte escondido** durante essa fase (antes da distribuição em si) — ajuste pontual na mesa.
3. **Reação de vitória**: imagem `docs/img/100pontos.png` deslizando de baixo para cima, confete (reaproveita o padrão de `EndAnimation.kt`), texto condicional (jogador/parceiro, mão/morto), som `SoundEffect.CANASTA`, fecha só com toque.
4. **Reação "não foi dessa vez"**: imagem `docs/img/nao_foi_dessa_vez.png` deslizando de baixo para cima, piscar âmbar na borda da tela (efeito novo, checar se já existe algum "flash de borda" reaproveitável antes de criar um), texto condicional, fecha só com toque. Sem som de erro pedido explicitamente — confirmar se quer algum.
5. **Pílula dos outros jogadores** (multijogador/online): acerto → confete reduzido na pílula (reaproveita o padrão de `CharacterPortrait.kt`) + borda piscando dourado; erro → tremor curto. Isso é visível em qualquer mesa com mais de um humano (local ou online); contra só robôs, a reação cheia só aparece pro humano quando é ele quem palpita ou o parceiro dele.
6. Depois do resultado (vitória ou não), a animação de distribuição (já existente, estilos `GROUPS_OF_THREE`/`WAVES`) começa normalmente; o morto só é distribuído depois do palpite do jogador 3 ser resolvido, como já é hoje (mortos vêm depois das mãos).

## Fase 4 — Multijogador local e online (`:net`, `:online-client`, `net-comm-dev`/`online-backend-dev`)

**Multijogador local: CONCLUÍDA (14/11/2026, `net-comm-dev`).** O online (`online/contracts`, `:online-client`,
`game-service`) **continua pendente** — fora deste pedido, fica para quando o `online-backend-dev` cuidar dele.

O plano original (itens 1–3 abaixo, histórico) previa uma mensagem de protocolo nova para o palpite. Na prática não
foi preciso: `Action.GuessDealRange` já viajava como uma `Action` normal (`ProposeAction`/`legalActions`), e o estado
do palpite (`DealGuess`) já existia em `RoundState`/`PlayerView` desde a Fase 1. O bug real era bem mais simples e
mais grave do que "falta uma reação cosmética": **`SeatView` (o formato de rede, `:net`) não tinha o campo
`dealGuess`** — `SeatView.of`/`toPlayerView` nunca o tocavam, então todo convidado recebia `view.dealGuess = null`
sempre. Isso não só impedia a reação pequena na pílula dos outros assentos (item 1 original): travava **de vez em
quando, pra sempre**, o modal "Cartas para o Morto" no convidado que caísse no papel de `mortoDealerSeat` numa
partida depois da 1ª (`GameViewModel.dealGuessPrompt` retornava `null` na fase `DEAL_GUESS_MORTO` por depender de
`view.dealGuess?.hand`), travando o jogo sem saída (nenhuma ação em `legalActions` chegava à tela).

**O que foi feito:**
1. `:net`: `SeatView.dealGuess: DealGuess? = null` (campo aditivo); `SeatView.of`/`toPlayerView` passam a repassá-lo.
   `PROTOCOL_VERSION` subiu para **20** (convenção já usada para `skillBoosters`/protocolo 19: mesmo sendo compatível
   via `ignoreUnknownKeys`+default, builds diferentes não "quase" se falam — sem o bump o convidado desatualizado
   ficaria preso no mesmo bug, só que silenciosamente). Testes: `net/src/test/kotlin/com/gtranca/net/SeatViewTest.kt`
   (ida e volta pelo `ProtocolCodec` de verdade).
2. `:app`: `GameViewModel` já tinha toda a lógica certa (`dealGuessPrompt`, `handleDealGuessTransition`,
   `reactToGuess`); só faltava o campo do item 1 chegar. Testes: `app/src/test/kotlin/com/gtranca/multiplayer/
   DealGuessGuestTest.kt` (prova de ponta a ponta: o convidado como `mortoDealerSeat` numa partida depois da 1ª vê
   o modal e consegue agir — a vista passa pelo `SeatView`/`ProtocolCodec`/`toSnapshot` de verdade, não um
   `PlayerView` fabricado direto para a tela; um 2º teste, com o mesmo cenário mas sem `dealGuess`, prova que o
   `dealGuessPrompt` dependia mesmo dele).
   - **Tentativa revertida (mesmo dia):** uma versão intermediária desta correção tentou um portão no
     `SnapshotPacer` (`guessRevealWaitMillis`/`guessRevealDone`), espelhando o que já existe para as trocas de 3
     vermelho (`presentationDone`), para a vista seguinte a um palpite resolvido só aparecer depois de a tela
     reconhecer a reação. **Foi desfeita**: o `GameViewModel` observa `TableDriver.state`, um `StateFlow`
     **conflado** — na virada de partida, com o anfitrião em `PacingPolicy.FREE` (nunca espera ninguém), a tela pode
     nunca ver a vista exata em que um palpite "acabou de resolver" (só a seguinte, já adiantada); o reconhecimento
     correspondente nunca seria enviado e o portão travaria a mesa pelos 300 s do limite de segurança **a cada
     virada de partida** — pior que o problema que resolveria.
   - **Mas o risco de conflação em si era real** (achado numa 2ª rodada de revisão): sem nenhum tratamento, a
     mesma virada de partida podia fazer a tela nunca ver a vista "ainda sem o palpite" — e sem ela para comparar,
     `handleDealGuessTransition` nunca detecta a transição, então a **pílula de um palpite de outro assento**
     (robô ou outro humano) podia nunca aparecer (não trava nada, mas perde a reação — o sintoma cosmético do
     plano original). Causa raiz: `GameController.recordEvent` exclui de propósito `Action.GuessDealRange` de
     `turnEvents` (pílula/detalhe da vez não devem registrá-lo), então `SnapshotPacer.othersPlayed` nunca
     reconhecia um palpite de outro assento como "alguém jogou" — e só essa checagem já impõe a pausa
     (`paceMillis`) que dá tempo à tela de ver a vista intermediária, igual a qualquer jogada de robô
     (telas-app.md 3.8.2: "mesma pausa de pensando"). **Corrigido** sem nenhum sinal de volta da tela (diferente
     do portão revertido, que dependia de `guessRevealDone`): `othersPlayed` agora também reconhece um palpite
     resolvido **de outro assento** (não `viewerSeat`) como "alguém jogou", impondo a mesma pausa fixa e limitada
     de sempre — sem risco de travar, só de demorar `paceMillis` (tipicamente centenas de ms). Testes:
     `SnapshotPacerTest` (unidade, no `othersPlayed`) e `DealGuessGuestTest` (ponta a ponta, com um `SnapshotPacer`
     de verdade alimentando um `GameViewModel` real — falha sem a correção, passa com ela).
   - A reação em tela cheia do próprio jogador (`DealGuessRevealOverlay`) continua sem portão (e não precisa):
     ela cobre a tela inteira e consome qualquer toque, então nada do que avança por trás dela fica visível ou
     clicável até o próprio toque a fechar (§16.6, princípio de fluidez). Ver KDoc de `TableDriver.guessRevealDone`
     e de `SnapshotPacer.othersPlayed` (`:app`).
3. `docs/telas-app.md` 3.8.2 **não precisou mudar**: já descrevia o comportamento correto (modal só para quem
   palpita; pílula para os demais, em qualquer mesa) — só não funcionava ainda no multijogador local; agora funciona
   como o texto sempre disse.
4. `definition.md` **não precisou mudar**: §16.4 já cobre o caso em termos gerais ("mesma informação que um robô
   recebe", §14.5) — não é uma lista fechada de campos que precisasse citar `dealGuess` à parte.
5. **Checado e confirmado correto** (não era um gap, hipótese descartada após investigação): a pausa do anfitrião
   para assento VAGO/desconectado (§16.8, `MultiplayerHost.evaluatePause`) é agnóstica de fase — reconhece uma
   partida pendente em `Phase.DEAL_GUESS_HAND`/`DEAL_GUESS_MORTO` do mesmo jeito que em `PLAYING`. O teste
   `MultiplayerHostTest.§16_9 desistencia deixa o assento VAGO...` passa com a regra ligada (removido o
   `NO_DEAL_GUESS` que tinha antes); precisou de um ajuste no próprio teste (`runCurrent()` entre duas chamadas de
   `driveGuests`/`driveHost` sem ponto de suspensão no meio — nuance de agendamento do `StandardTestDispatcher` ao
   dirigir só um subconjunto dos convidados, não um bug do motor nem da mesa).

## Assets já recebidos (`docs/img/`)
`selecao_de_cartas.png`, `indicador_e_barras.png` (precisa recorte, ver Fase 3.1), `100pontos.png`, `nao_foi_dessa_vez.png` — conferidos, prontos para uso; nenhuma pendência de criação de arte, só de recorte/exportação dos 3 pedaços do indicador.

## Pontos em aberto para decidir durante a implementação (não bloqueiam o plano)
- Valor padrão de `dealGuessBonusEnabled` nos perfis de regras existentes (Clássica etc.) — provavelmente `true`, a confirmar quando chegar em §14.3.
- Efeito de borda âmbar piscando: criar do zero ou já existe algo reaproveitável na mesa (alertas, avisos)? Verificar antes de codificar.
- Som (se algum) para a reação "não foi dessa vez".
- Exergias de wording exatas das strings em pt-BR (ficam no `strings.xml` na hora da Fase 3).

## Ordem de commits sugerida
1. `definition.md` (§3.6, §12.1, §14.2/§14.5) + `docs/telas-app.md`.
2. `:core-engine`: parâmetro, assento, sub-estado, ações, pontuação — com testes.
3. `:ai`: palpite dos robôs por dificuldade — com testes.
4. `:app`: modal de seleção + monte escondido.
5. `:app`: reações de vitória/erro (tela cheia) + som.
6. `:app`: reação reduzida na pílula dos adversários.
7. `:net`/`:online-client`: sincronização entre aparelhos.
8. `rules-auditor` antes do PR final.

## Investigação 02/12/2026: "a tela fecha e abre" ao errar o palpite do MORTO, mesa online só com robôs

Achado do usuário, relatado de novo mesmo depois de duas correções anteriores (05c998c, 01/12/2026, e e0ce27c,
02/12/2026 — ver KDoc de `GameViewModel.dealGuessAwaitingServer` e `GameUiState.dealGuessAwaitingServer` em
`app/src/main/kotlin/com/gtranca/ui/game/GameViewModel.kt`): numa mesa ONLINE com o jogador sozinho contra robôs
(sem outro humano na mesa), ao ERRAR o palpite do morto o modal "fecha e abre de novo", mostrando o indicador
animado em vez do selo ✓/✗.

**Testes de integração de verdade, não simplificados** (`app/src/test/kotlin/com/gtranca/ui/online/
OnlineDealGuessMortoIntegrationTest.kt`): ao contrário dos testes anteriores (que usam um `TableDriver` escrito à
mão para o teste), estes ligam o `OnlineTableDriver`/`SnapshotPacer` DE VERDADE a um servidor WebSocket real (Ktor
`testApplication`, tempo e threads de verdade — a mesma técnica do `FakeMatchServer` de `:online-client`, que não é
reaproveitável direto porque o construtor de `MatchSession` é `internal` àquele módulo). Três cenários tentados:

1. **Individual, erro simples no morto**: em individual (2 assentos), `DealGuess.mortoDealerSeat` é sempre o
   `firstSeat` (`core-engine` `DealGuess.kt`) — quem acaba de errar o morto é, na MESMA mensagem do servidor
   (`RoundEngine.guessDealRange` do morto já faz `distributeAfterDealGuess` + `beginTurn` numa chamada só), quem
   abre a partida. **Não reproduz**: `dealGuessModalResult` (e portanto `dealGuessPrompt`) nasce no mesmo instante
   em que `dealGuess.morto` resolve, sem nenhuma janela em que o prompt fique `null`.
2. **Individual, erro no morto + 3 vermelho do início da vez na mesma ação** (cenário mais complexo, mistura a
   reação do palpite com `ownSwapPending`/o aviso "Baixar 3 vermelho"): também não reproduz — mas uma PRIMEIRA
   tentativa deste teste reproduziu o sintoma de forma **100 % repetível** (5/5 execuções). Investigado a fundo: era
   um ARTEFATO DO TESTE, não um bug de produção — o teste chamava `GameViewModel.onGuessDealNumber`/lia `uiState`
   de uma coroutine em `Dispatchers.Default`, enquanto o `OnlineTableDriver`/`GameViewModel` de verdade vivem em
   `Dispatchers.Main.immediate`; em produção a Compose UI SEMPRE chama esses métodos já na Main thread (a mesma do
   `viewModelScope`), então essa corrida entre duas threads diferentes não existe de verdade. Corrigido envolvendo a
   chamada em `withContext(Dispatchers.Main.immediate) { ... }` — depois disso, 5/5 execuções passam. **Lição**: um
   teste de integração "de verdade" só vale a prova se também respeitar o confinamento de thread real do código que
   exercita; não basta usar dispatchers e tempo reais, tem que chamar os métodos do `ViewModel` do mesmo jeito que a
   UI chamaria.
3. **Duplas, robô jogando na rajada logo depois do morto errado**: em duplas (4 assentos), `dealerSeat`/
   `mortoDealerSeat`/`firstSeat` são sempre três assentos diferentes — quem erra o morto NÃO é quem abre a partida;
   é sempre um robô nesta mesa. No servidor de verdade (`online/game-service` `MatchSession.scheduleAuto`/
   `botMove`), o robô joga sozinho depois de `GameConfig.botDelayMs` (1,2 s por padrão, mas configurável por
   variável de ambiente — ex. um ambiente de desenvolvimento com o valor reduzido) — exatamente a "rajada" (duas
   mensagens do servidor sem atraso real entre elas) que a investigação original cogitava como possível gatilho.
   Reproduzida a rajada de verdade (duas `SeatUpdate` mandadas uma atrás da outra, sem suspensão nenhuma entre os
   `send`, dirigindo o motor direto com `Match.play`/`RoundEngine.legalActions`/um bot de `:ai` — sem
   `GameController`/coroutines no meio, pela mesma razão do item 2: nada deveria "pular" um passo). **Não reproduz**.

**Conclusão desta rodada**: a camada `OnlineTableDriver`/`SnapshotPacer`/`GameViewModel` (com um servidor real por
trás) é robusta nos três cenários tentados — incluindo o mais complexo (duplas, rajada de verdade sem atraso). O
achado do usuário pode depender de algo fora do que foi reproduzido aqui:
- Um ambiente com `BOT_DELAY_MS` reduzido de verdade (não testado: o valor exato usado pelo usuário ao reproduzir
  não é conhecido; os testes acima usam `botDelayMillis = 0` no motor local, que já é o caso mais agressivo, mas o
  SERVIDOR de verdade tem o próprio agendamento assíncrono — `MatchSession.run()`/`select{}` — que não foi
  exercitado aqui; só o protocolo/mensagens que ele produziria).
- Algo específico do app ANDROID de verdade (Looper real, GC, disputa de CPU) que um `Dispatchers.Main.immediate`
  de teste (ainda que de thread única) não reproduz — ex. uma pausa real entre o clique e o próximo quadro grande
  o bastante para a VM observar uma combinação de estados que os testes aqui nunca viram.
- Uma versão de app DIFERENTE da testada (o usuário confirmou o bug com o commit e0ce27c já instalado, mas não há
  como saber se o APK de teste tinha outra pendência fora do diff git, ex. cache/instalação antiga).
- Uma reconexão real (queda de rede momentânea) bem na janela do palpite — `MatchSession`/`OnlineTableDriver` já
  tratam reconexão (`Welcome` reenviado, `answered.value = 0`), mas isso não foi testado em combinação com o
  palpite do morto especificamente.

Nenhuma correção especulativa foi aplicada ao código de produção nesta rodada — só o teste de integração nova
(`OnlineDealGuessMortoIntegrationTest.kt`) e a correção do artefato do próprio teste (item 2 acima).

## Investigação 02/12/2026 (2ª rodada, mesmo dia): mesmo sintoma, agora num jogo OFFLINE contra robôs (Duplas)

Depois da rodada acima (que só olhou a mesa ONLINE e não reproduziu nada), o usuário gravou um vídeo (~6,8 s,
quadro a quadro, ~32,5 fps) de um jogo **offline** contra robôs (barra superior "Partida 1 · alvo 1500", nomes de
assento do pool de bots como "Domino"/"Turbo", sem nenhum ícone de rede/chat — ou seja, `GameController`/
`LocalTableDriver` de verdade, nunca `OnlineTableDriver`/`SnapshotPacer`) em que, ao errar o palpite do MORTO
(§3.6, modo Duplas), o indicador animado volta a subir/descer por quase 2 s DEPOIS de o toque já ter congelado um
número (18) — e o banner final confirma que o palpite JULGADO foi mesmo 18 (o do 1º congelamento), não o último
número mostrado (24, quando o modal finalmente sai da tela). Caminho de código nunca tocado pela rodada anterior.

**Hipótese** (ver KDoc de `DealGuessModal`/`GameUiState.dealGuessAwaitingServer`, `GameViewModel.kt`): uma corrida
entre o toque (`GameViewModel.onGuessDealNumber`, que primeiro `submit()` a ação no `GameController` — que acorda
o laço do jogo, rodando em `Dispatchers.Default`, uma thread de verdade diferente da `Main` — e SÓ DEPOIS marca a
chave em `dealGuessSent`) e a propagação do snapshot resolvido pelo `controller.state.collect` do `init`: se essas
duas coisas chegassem a `uiState` em passos separados, ou se `dealGuessAwaitingServer` lesse `false` com
`dealGuessModalResult == null` antes da resolução de verdade aparecer, `DealGuessModal` destravaria `frozen` cedo
demais (`LaunchedEffect(awaitingServer, result)`), reiniciando o indicador do zero — exatamente o "jump" do vídeo.

**Teste de integração de verdade** (`app/src/test/kotlin/com/gtranca/ui/game/LocalDealGuessMortoRaceTest.kt`,
threads e tempo reais, sem `TestDispatcher`/tempo virtual, ao contrário de `DealGuessViewModelTest`): um
`GameViewModel` de verdade, com `GameController`/bots reais (`:ai`), `computeDispatcher = Dispatchers.Default`
(thread pool de verdade) e `Dispatchers.Main` trocado por um `newSingleThreadContext` de VERDADE (outra thread
física, não a do teste nem a do `computeDispatcher`) — o toque é disparado com `runBlocking(mainThread)`,
exatamente como a Compose UI chamaria (sempre na mesma thread do `viewModelScope`), para não reintroduzir a
corrida artificial já documentada na rodada anterior (item 2, acima: um teste só vale a prova se respeitar o
confinamento de thread real do código). Um monitor numa 3ª thread (nem a `Main` nem o `computeDispatcher`) coleta
cada emissão de `uiState` com o instante em que a observou, e a prova procura, entre o toque e a 1ª resolução
vista, qualquer amostra com `dealGuessAwaitingServer == false` e `dealGuessModalResult == null` — a combinação
exata que destravaria `frozen` antes da hora.

**Achado e corrigido no próprio teste, não reproduzido no código**: a 1ª versão do teste comparava essa combinação
em TODAS as amostras antes da resolução, inclusive as de ANTES do toque — e essa combinação é o estado NORMAL de
"ninguém tocou nada ainda" (`dealGuessSent` começa vazio, claro que `dealGuessAwaitingServer` é `false` então).
Isso dava um falso positivo garantido, reproduzindo o sintoma 100% das vezes — mas era um bug do teste, não do
app: cada amostra precisa do instante em que foi observada (`System.nanoTime()`), para só considerar as de DEPOIS
do toque. Corrigido, o teste passa.

Três cenários tentados, com várias sementes cada (18 no total, buscadas de verdade no `:core-engine` por
`dealGuess.mortoDealerSeat == Seat(0)`), todos rodados 2× (3× para o 1º, por ser o mais parecido com o vídeo):

1. **Duplas, sem pausa entre jogadas de robô** (`botDelayMillis = 0`, o cenário mais agressivo): o assento 0 só
   palpita o MORTO (a mão já foi resolvida por outro assento, um robô) e, logo depois, a vez passa a OUTRO
   assento (bot) — `firstSeat != mortoDealerSeat` em Duplas — então o laço do `GameController` pode emendar a
   jogada de um robô na mesma passagem, sem pausa real nenhuma (a "rajada" que a rodada online também cogitou,
   agora 100% local). 8 sementes. **Não reproduz.**
2. **Duplas, com a pausa REAL de produção** (`GameController.DEFAULT_BOT_DELAY_MILLIS`, 700 ms) — caso a corrida
   dependesse de um tempo específico de agendamento, não só de "o mais rápido possível". 4 sementes. **Não
   reproduz.**
3. **Individual** (`mortoDealerSeat` é sempre `firstSeat`: é o PRÓPRIO humano quem começa a jogar imediatamente
   depois de errar o morto, sem nenhum robô no meio — forma de corrida diferente da de Duplas). 6 sementes. **Não
   reproduz.**

**Conclusão desta rodada**: assim como a mesa online, o caminho local (`GameController`/`GameViewModel` sem
`externalDriver`) também não reproduziu a corrida hipotetizada em nenhum dos 18 cenários × até 3 repetições. A
arquitetura (toque sempre na mesma thread `Main`/`viewModelScope`, publicação do snapshot resolvido sempre
atômica dentro de um único `local.update`, ver KDoc de `dealGuessReactionsFor`) parece realmente livre dessa
corrida específica, tanto local quanto online. O que falta para reproduzir o vídeo do usuário continua uma
incógnita; hipóteses não eliminadas (algumas repetem as da rodada online, porque o vídeo é de um aparelho real,
não deste ambiente de teste):
- Algo específico do Android de verdade (Looper real, GC, disputa de CPU com outros apps, throttling de CPU em
  segundo plano) que nenhuma das duas threads físicas usadas aqui reproduz.
- Um toque DUPLO (dois dedos, ou um "bounce" do toque físico) processado como dois toques de verdade — o 2º,
  depois do 1º já ter congelado, cairia no `if (frozen != null) return@clickable` do `DealGuessModal` e não devia
  fazer nada, mas não foi isolado num teste específico ainda (precisaria simular dois toques físicos bem próximos,
  não só duas chamadas de `onGuessDealNumber` sequenciais na mesma thread, que o Compose nunca deixaria acontecer
  assim).
- Uma versão de app diferente da testada (o commit exibido no vídeo não foi confirmado).

Nenhuma correção especulativa foi aplicada ao código de produção nesta rodada — só o teste de investigação novo
(`LocalDealGuessMortoRaceTest.kt`), que fica no repositório como regressão (ainda que não tenha reproduzido nada,
prova que o caminho local se comporta como documentado nesses 18 cenários).

## Investigação 02/12/2026 (3ª rodada, mesmo dia): log de diagnóstico ligado, mesmo sintoma reproduzido pelo usuário

Depois da 2ª rodada (sem reproduzir nada), um log de diagnóstico TEMPORÁRIO foi adicionado direto na tela
(`DealGuessDebugLog`/`DealGuessDebugOverlay`, `DealGuessOverlay.kt`, commit `76a699e`): mostra, em tempo real, por
cima da própria mesa, as transições de `frozen`/`awaitingServer`/`result` que `DealGuessModal` usa para travar/
destravar o indicador. O usuário reproduziu o bug DE NOVO (jogo offline, Duplas) com esse log ligado e gravou um
vídeo novo, quadro a quadro. Desta vez há PROVA DIRETA, com os `timestamps` do próprio log (`System.nanoTime()`
desde a criação do singleton):

1. `11231 ms` — `onGuessDealNumber(17) aceito, dealGuessSent += DealGuessKey(roundNumber=1, stage=MORTO)` (log em
   `GameViewModel.onGuessDealNumber`, logo após `submit()` aceitar).
2. `11232 ms` — `toque em stage=17 -> onGuess=true` (log no `clickable` do `DealGuessModal`, a MESMA lambda que, na
   linha seguinte, faz `frozen = stage` já que `onGuess` devolveu `true`).
3. `11347 ms` (115 ms depois) — `awaitingServer=true result=null frozen=null stage=MORTO`: log de dentro do
   `LaunchedEffect(awaitingServer, result)` do MESMO `DealGuessModal` — e ele lê `frozen` como **null**, não 17.
4. `11360 ms` — `resolvido stage=MORTO correct=false width=17, dealGuessSent -= DealGuessKey(...)` (log em
   `applyDealGuessReaction`, dentro do `local.update` atômico junto do `absorb`, como documentado na correção de
   01/12 — commit `05c998c`).
5. `11546 ms` — `awaitingServer=true result=false frozen=null stage=MORTO` (de novo `frozen=null`).

**Confirmação visual, quadro a quadro, batendo com os timestamps**: o número mostrado na tela é 17 no instante do
toque, fica em branco por 2 quadros, e no quadro seguinte (exatamente quando `11347 ms frozen=null` aparece no log)
já não é mais 17: pulou para 12 (`dealGuessMortoRange().first`, `core-engine/.../DealGuess.kt:110`) e volta a subir
normalmente, como o indicador reiniciando do início da faixa. A resolução de verdade (linha 4) julgou 17 (o valor
do toque, correto), não o que a tela mostrava depois — igual ao vídeo da 2ª rodada (lá era 18→12→24).

**O que isto já descarta, com prova, não só hipótese**: NENHUM log `"DESTRAVOU frozen=... -> null"` apareceu no
log circular — ou seja, o reset de `frozen` NÃO passou pelo caminho explícito `if (!awaitingServer && result ==
null) frozen = null` dentro do próprio `LaunchedEffect` (esse caminho já tinha sido corrigido/blindado em
01/12/2026 e continua correto). `frozen` simplesmente já estava `null` quando o efeito leu, 115 ms depois de ter
sido supostamente travado em 17, na MESMA composable instance (mesma lambda do `clickable`) — a única explicação
que sobra é `DealGuessModal` ter sido desmontada e remontada nesse meio-tempo, perdendo o `remember(prompt)` sem
passar pelo código documentado.

### Prova direta da hipótese de remontagem: `DealGuessMountCounter` + testes instrumentados de verdade

Diferente das rodadas anteriores (que só observavam `GameViewModel.uiState`, um `StateFlow` puro, sem nunca montar
o `DealGuessModal` de verdade — por isso não pegariam um bug da CAMADA DE COMPOSIÇÃO), esta rodada:

1. Acrescentou `DealGuessMountCounter` (`DealGuessOverlay.kt`, ao lado do `DealGuessDebugLog` já existente):
   conta, por valor de `DealGuessPrompt` (não por referência), quantas vezes `DealGuessModal` executa a 1ª
   composição (`remember(prompt) { ... }`) — prova DIRETA de remontagem, sem precisar interpretar log nenhum. Fica
   no código como diagnóstico temporário, junto do resto (ainda não removido: a causa raiz não foi encontrada).
2. Dois testes instrumentados novos (`app/src/androidTest/kotlin/com/gtranca/DealGuessModalRemountTest.kt`,
   precisam de emulador/dispositivo, rodados com `:app:connectedDebugAndroidTest` num `Pixel_4_API_33`):
   - `tocarNoPalpiteDoMortoNaoRemontaOModalAntesDaResolucao`: monta SÓ o `DealGuessModal`, com o MESMO padrão de
     `TableScreen.kt` (`state.dealGuessPrompt?.let { prompt -> DealGuessModal(...) }`), alimentado por um
     `GameViewModel`/`GameController` de verdade (`computeDispatcher = Dispatchers.Default`, uma thread de
     verdade, publicando `controller.state` de lá — a mesma concorrência real da 2ª rodada). O toque é um
     `performClick()` de verdade (não uma chamada direta a `onGuessDealNumber`), passando pelo MESMO `onClick` do
     `clickable` que a interface usa. Rodado em 7 cenários (Duplas, várias sementes, `botDelayMillis` 0 e 700 —
     o padrão de produção, `GameController.DEFAULT_BOT_DELAY_MILLIS`).
   - `tocarNoPalpiteDoMortoNaoRemontaOModalDentroDaMesaCompleta`: a mesma prova, mas com a `TableScreen` INTEIRA
     (placar, mãos, jogos, monte/mortos — não só o modal isolado), para testar se a remontagem depende do
     TAMANHO da árvore de composição em volta (hipótese não eliminada por uma UI minúscula).

   **Achado no caminho, não do app**: `rule.waitForIdle()`/`waitUntil`/`performClick()` nunca terminam enquanto o
   indicador animado estiver "vivo" (`dealGuessLiveStage`, `withFrameNanos` em laço `while(true)` de propósito —
   roda mesmo com "remover animações" ligado) nem enquanto outras animações contínuas da `TableScreen` (LEDs,
   barras, tour) estiverem rodando: o `Recomposer` nunca fica ocioso de verdade e o `IdlingResourceRegistry` do
   Espresso estoura (`ComposeNotIdleException: ... possibly infinite re-compositions`) — inclusive dentro do
   PRÓPRIO `setContent`, antes de qualquer toque. Corrigido com `rule.mainClock.autoAdvance = false` ANTES do
   `setContent` e avanço manual de quadros (`pump()`) — o controlador/bots de verdade continuam rodando livremente
   em `Dispatchers.Default`, sem depender do relógio da composição; é o padrão documentado do próprio Compose
   para testar telas com animação contínua.

**Resultado: NÃO REPRODUZIU em nenhum dos 8 cenários** (7 do `DealGuessModal` isolado + 1 da `TableScreen`
inteira) — `DealGuessMountCounter.countFor(mortoPrompt)` ficou em exatamente 1 do início (1ª aparição do prompt)
ao fim (reação do próprio jogador terminada) em todos eles, mesmo com threads e timing reais, `performClick()` de
verdade e, numa das variantes, a árvore de composição completa da mesa.

### Conclusão desta rodada e o que falta

A hipótese de remontagem (a única que sobrava da análise do log, já que o caminho explícito de destravar foi
definitivamente descartado pelos próprios logs do usuário) **não foi reproduzida automaticamente**, nem isolada
nem dentro da `TableScreen` completa, com threads/timing reais e toques de verdade via Espresso. A causa raiz
exata continua sem prova — hipóteses que sobram, nenhuma eliminada:
- Diferença entre um toque SINTÉTICO do Espresso (`performClick()`, um par down/up instantâneo) e um toque de
  dedo de VERDADE num aparelho físico (`MotionEvent`s reais, com posição/pressão/tempo variáveis) — pode disparar
  um caminho de gesto ou de agendamento de frame diferente que não foi exercitado aqui.
- Algo específico do hardware/Android do aparelho do usuário (Looper real, GC, disputa de CPU com outros apps,
  throttling em segundo plano) que nem o emulador nem as threads físicas usadas nos testes reproduzem.
- Uma condição de corrida rara demais para aparecer em 8 tentativas (o vídeo mostra UM caso em muitas partidas
  jogadas) — precisaria de muito mais repetições (centenas?) para ter chance de pegar por amostragem, inviável
  manualmente num emulador.

**Nada foi corrigido especulativamente** (nenhuma mudança no código de produção fora dos dois diagnósticos
temporários, `DealGuessDebugLog` já existente e `DealGuessMountCounter` novo). O log de diagnóstico (ambos)
**continua no código**, ainda não removido: se o usuário reproduzir de novo com esta versão, o próprio
`DealGuessMountCounter` (visível no `DealGuessDebugOverlay` como `"MODAL MOUNTED #N"`) vai provar, de uma vez por
todas, se há ou não uma remontagem de verdade no aparelho dele — se `N` for maior que 1 para o mesmo palpite, é a
remontagem; se `N` ficar em 1 o tempo todo (como nos 8 testes aqui), a causa é outra, ainda não identificada, e a
investigação deve mudar de direção (ex.: capturar um `adb bugreport`/trace de sistema no exato momento do bug, em
vez de mais testes automatizados).

Testes novos desta rodada: `app/src/androidTest/kotlin/com/gtranca/DealGuessModalRemountTest.kt` (precisa de
emulador/dispositivo; roda com `.\gradlew.bat :app:connectedDebugAndroidTest`). `LocalDealGuessMortoRaceTest.kt`
e `OnlineDealGuessMortoIntegrationTest.kt` (rodadas anteriores) não foram alterados.

## Investigação 03/12/2026 (4ª rodada): o próprio usuário reproduziu "MODAL MOUNTED #2" — prova definitiva da
## remontagem, mas a causa exata continua sem reprodução automática

O APK com `DealGuessMountCounter` (commit `8d78e24`, enviado ao usuário) foi usado numa partida de verdade e o
usuário gravou um vídeo novo em que o próprio contador prova a remontagem, sem precisar interpretar nada:

```
1450 ms  MODAL MOUNTED #1 stage=HAND          (montagem inicial, antes do toque)
18358 ms onGuessDealNumber(44) aceito, dealGuessSent += DealGuessKey(roundNumber=1, stage=HAND)
18359 ms toque em stage=44 -> onGuess=true
18402 ms MODAL MOUNTED #2 stage=HAND           <<< REMONTAGEM, 43 ms depois do toque, ANTES da resolução
18470 ms awaitingServer=true result=null frozen=null stage=HAND
18486 ms resolvido stage=HAND correct=true width=44, dealGuessSent -= DealGuessKey(roundNumber=1, stage=HAND)
18544 ms awaitingServer=true result=true frozen=null stage=HAND
```

Diferença importante desta vez: é o palpite da MÃO (não do morto, como nas rodadas 2/3) e o palpite estava
CERTO (não errado) — o bug não é específico de uma etapa nem de um resultado; acontece nos ~40–120 ms logo
depois de QUALQUER toque aceito em `DealGuessModal`, antes da resolução chegar.

### 1. Instrumentação pedida: pilha de chamadas de toda remontagem (`n > 1`)

`DealGuessMountCounter.mount` (`DealGuessOverlay.kt`) agora guarda, a partir da 2ª montagem de cada `prompt`
(nunca na 1ª), a pilha de chamadas do próprio instante (`Throwable().stackTraceToString()`) em
`remountStackTraces()` — e o `DealGuessModal` publica um resumo dela (sem os frames do runtime do
`kotlinx.coroutines`, que nunca apontam a causa) direto em `DealGuessDebugLog`/`DealGuessDebugOverlay`, visível
na gravação de tela do usuário (ele grava a TELA, não `adb logcat`). Continua tudo temporário, junto do resto do
diagnóstico desta investigação.

### 2. A hipótese de reentrância do `StateFlow`/`viewModelScope`: CONFIRMADA como mecanismo, mas sem efeito
### demonstrado no bug

Investigação pedida pelo usuário: `GameViewModel.viewModelScope` é o padrão do AndroidX, `Dispatchers.Main.immediate`
— cuja particularidade é: chamado já na própria thread (a `Main`/UI thread), `isDispatchNeeded()` devolve
`false` e o kotlinx-coroutines roda a continuação **inline, na mesma pilha de chamadas**, em vez de agendar via
`Handler.post()`. Isso é DIFERENTE de um dispatcher comum de uma thread só (como o `newSingleThreadContext` que
as rodadas 2/3 usaram para substituir `Dispatchers.Main` nos testes): esse sempre agenda via
`executor.execute(...)`, mesmo chamado de dentro da própria thread.

Prova direta, num teste JVM puro e rápido, sem `GameViewModel`/Compose/`GameController`
(`app/src/test/kotlin/com/gtranca/ui/game/StateFlowImmediateReentrancyTest.kt`): com um dispatcher "immediate" de
verdade (implementação mínima que reproduz a mesma regra do `HandlerContext` do Android), chamar
`MutableStateFlow.update { }` da própria thread do dispatcher **reentra de verdade** dentro de um downstream
`.stateIn(scope, SharingStarted.Eagerly, ...)` — o valor novo já está visível antes de `update{}` retornar. Com
um `newSingleThreadContext()` comum (o teste de controle, o mesmo tipo de dispatcher usado nas rodadas 2/3), a
mesma chamada NÃO reentra — o valor novo só aparece depois, quando a tarefa agendada é processada. **Isto
confirma, com prova, que as rodadas 2/3 (que usaram `newSingleThreadContext` para "Main") nunca poderiam ter
reproduzido um bug que dependesse especificamente desta reentrância**: o dispatcher delas nunca a tem — gap real
na metodologia anterior, agora identificado e coberto.

Confirmado que a reentrância É real e ACONTECE na produção: `GameViewModel.onGuessDealNumber` (chamado sempre na
mesma thread do `viewModelScope`, como qualquer gesto da Compose UI) chama `local.update { ... }` duas vezes
(UPDATE A, dentro de `submit()`, limpando `selected`/`targetMeld`/etc.; UPDATE B, depois, adicionando a chave em
`dealGuessSent`) — e `uiState = local.map(::build).stateIn(viewModelScope, SharingStarted.Eagerly, ...)` reage a
cada uma, inline, antes de `onGuessDealNumber` retornar.

**Mas uma inspeção linha a linha não achou um efeito desta reentrância que produza `dealGuessPrompt == null`**
(a condição que de fato desmontaria `DealGuessModal` em `TableScreen.kt`,
`state.dealGuessPrompt?.let { prompt -> DealGuessModal(prompt, ...) }`, sem `key()` nenhum ali):
- Em UPDATE A, `local.value.snapshot` ainda é o snapshot de ANTES do toque (a resolução do motor roda no
  `GameController.loop()`, lançado com `launch(computeDispatcher)` — **`Dispatchers.Default`, uma thread
  genuinamente diferente da `Main`/`viewModelScope`**, nunca a mesma: o handoff `controller.state.collect` é
  sempre um `Handler.post()` de verdade, nunca reentrante, porque vem de outra thread). `dealGuessPrompt` nesse
  instante ainda cai no mesmo ramo de antes (`isHumanTurn` ainda `true`, nada mudou) — mesmo valor, sem remontar.
- Em UPDATE B, o ramo `if (key in dealGuessSent) { ... }` reconstrói o MESMO `DealGuessPrompt` (mesmo
  `stage`/`range`/`target`) do ramo anterior — de novo, sem mudança.
- Quando o snapshot resolvido de verdade chega (via `controller.state.collect`, da thread do `computeDispatcher`,
  então sempre um `Handler.post()` assíncrono — nunca reentrante com `onGuessDealNumber`, que já terminou antes
  disso ser processado, porque o loop do Android processa uma mensagem por vez), `absorb` (nova fase, ex.
  `DEAL_GUESS_MORTO`) e `applyDealGuessReaction` (que seta `dealGuessModalResult`) acontecem dentro do MESMO
  `local.update` atômico (correção de 01/12/2026, ainda válida) — e o primeiro ramo de `dealGuessPrompt`
  (`dealGuessModalResult?.let { ... }`) reconstrói, de novo, o MESMO prompt da etapa que acabou de resolver,
  mesmo que `snapshot.view.phase` já tenha avançado (`dealGuessPhase` continua `true` enquanto a fase for
  `DEAL_GUESS_MORTO`, então `isDealGuessing`/`beforeDeal` também não oscilam).

### 3. Tentativa de reprodução, de novo, com a condição CERTA (não a antiga, proxy) e muito mais cenários

As rodadas 2/3 só monitoravam `dealGuessAwaitingServer == false && dealGuessModalResult == null` — a condição
que o `LaunchedEffect` usa para resetar `frozen` PELO PRÓPRIO CÓDIGO (já descartada pela rodada 3: nenhum
`"DESTRAVOU"` no log do usuário). A condição que realmente desmontaria `DealGuessModal` é outra:
`GameUiState.dealGuessPrompt == null`. Nenhum teste anterior checava isso direto.
`app/src/test/kotlin/com/gtranca/ui/game/LocalDealGuessPromptRaceTest.kt` (mesma técnica de fidelidade de thread
das rodadas 2/3 — `Dispatchers.Main` substituído por um `newSingleThreadContext` real, toque disparado com
`runBlocking(mainThread)`) testa exatamente essa condição, nas duas etapas (mão e morto), acerto E erro, Duplas
e Individual, pausa `0` e a de produção (`GameController.DEFAULT_BOT_DELAY_MILLIS`): **54 cenários novos (12+8+
12+6+8+8 sementes), todos passam — nenhuma amostra de `uiState` observada entre o toque e a 1ª resolução teve
`dealGuessPrompt == null`.**

### Conclusão desta rodada

A remontagem é real (prova do próprio usuário, sem ambiguidade). O mecanismo de reentrância do
`viewModelScope`/`StateFlow` que o usuário suspeitou também é real (prova própria, isolada, nesta rodada) — mas,
lendo o código linha a linha E testando automaticamente a condição exata (`dealGuessPrompt == null`) em 54
cenários novos (além dos 18 da rodada 2 e dos 8 instrumentados da rodada 3 — total 80 tentativas automatizadas
através de 4 rodadas), **nenhum dos dois caminhos reproduz o sintoma**. Não foi encontrada, com confiança, uma
explicação causal demonstrável para a remontagem — por isso **nenhuma correção especulativa foi aplicada ao
código de produção** nesta rodada (só a instrumentação de pilha, pedida explicitamente, e os três testes novos,
que ficam como regressão/documentação mesmo sem ter reproduzido nada). Hipóteses que sobram, nenhuma eliminada:

- Algo específico do runtime Compose/Android real (`Recomposer`, `Choreographer`, agendamento de frame) que um
  teste JVM — mesmo com threads e dispatchers reais, incluindo agora um "immediate" de verdade — não reproduz
  sem a árvore de composição de verdade rodando sob um `Looper` real (a rodada 3 já tentou isto com
  `DealGuessModalRemountTest.kt` via Espresso, 8 cenários, sem reproduzir; não repetido aqui por falta de
  evidência de que mudaria o resultado sem uma pista nova de ONDE olhar).
- Um ponto de reentrância AINDA NÃO mapeado, fora do par UPDATE A/UPDATE B de `onGuessDealNumber` — ex. um dos
  vários outros `local.update{}` publicados por `dispatchDealGuessSideEffects`/outros gestos da tela, chamado em
  um instante concorrente específico que os cenários automatizados (sementes, atrasos) não acertaram.
- Uma condição de corrida rara demais para 54+18+8 = 80 tentativas pegarem por amostragem (o vídeo mostra um
  caso em muitas partidas jogadas pelo usuário).

**Próximo passo recomendado, já com a instrumentação pronta**: se o usuário reproduzir de novo com esta versão
(`DealGuessMountCounter` com captura de pilha), a linha `"REMONTAGEM #N pilha:"` no `DealGuessDebugOverlay`
deve, pela primeira vez, apontar literalmente qual função de composição está causando a remontagem — o próximo
degrau necessário que esta rodada não tinha ainda. Até lá, manter os três diagnósticos (`DealGuessDebugLog`,
`DealGuessMountCounter` com pilha, `DealGuessDebugOverlay`) no código.

Testes novos desta rodada: `StateFlowImmediateReentrancyTest.kt` (prova a reentrância em si, isolada, rápida,
sem Android), `LocalDealGuessPromptRaceTest.kt` (54 cenários novos, a condição certa de remontagem). Nenhum
arquivo das rodadas anteriores foi alterado, exceto `DealGuessOverlay.kt` (captura de pilha em
`DealGuessMountCounter`, aditiva — `mount`/`countFor`/`reset` continuam com a mesma assinatura).

## Investigação 03/12/2026 (5ª rodada): a pilha de chamadas confirma o mecanismo de recomposição (nada de novo por
## si só) — mas vasculhar a cadeia completa achou um candidato nunca testado: dois pontos de chamada de
## `GameScreen`/`TableScreen` dentro de `GameDestination`

Continuação da 4ª rodada: o usuário reproduziu de novo (print de tela, não vídeo) com a captura de pilha já
ligada. Log, resumido:

```
1440 ms  MODAL MOUNTED #1 stage=HAND
...
12457 ms onGuessDealNumber(39) aceito, dealGuessSent += DealGuessKey(roundNumber=1, stage=HAND)
12457 ms toque em stage=39 -> onGuess=true
12512 ms MODAL MOUNTED #2 stage=HAND
12513 ms REMONTAGEM #2 pilha:
  at com.gtranca.ui.game.DealGuessMountCounter.mount(DealGuessOverlay.kt:131)
  at com.gtranca.ui.game.DealGuessOverlayKt.DealGuessModal(DealGuessOverlay.kt:303)
  at com.gtranca.ui.game.TableScreenKt.TableScreenContent_hoxmgTI$lambda$67(TableScreen.kt:720)
  at ... ComposableLambdaImpl.invoke ... RecomposeScopeImpl.compose(RecomposeScopeImpl.kt:204)
```

### 1. A pilha, por si só: confirmado que é só o mecanismo padrão do Compose, não uma pista nova

`TableScreenKt.TableScreenContent_hoxmgTI$lambda$67` é o nome sintético gerado pelo compilador para o lambda
trailing de `com.gtranca.ui.tour.TourHost(..., autoStart = tourReady) { startTour -> ... }` (`TableScreen.kt:492`,
dentro de `TableScreenContent`) — é literalmente o `content: @Composable (start: () -> Unit) -> Unit` de
`TourHost` (`Tour.kt:218`), que o compilador do Compose empacota num `ComposableLambdaImpl` com o próprio
`RecomposeScopeImpl`, justamente para poder ser invalidado e recomposto **sozinho**, sem precisar recompor
`TourHost` inteiro, sempre que algo que ele lê mudar (aqui, qualquer leitura de `state`/`rawState`, que muda a
cada `GameUiState` novo). `RecomposeScopeImpl.compose()` reexecutando esse lambda do começo ao fim é o
comportamento NORMAL de qualquer recomposição do Compose — ele não destrói e recria os grupos dos composables
filhos (inclusive o `state.dealGuessPrompt?.let { DealGuessModal(...) }` da linha 720): a posição de cada chamada
dentro do lambda decide a identidade do grupo, não o fato de o lambda ter sido chamado de novo. **Confirmado**: a
pilha prova ONDE (`TableScreen.kt:720`, dentro do lambda do `TourHost`) e QUANDO a recomposição aconteceu, mas,
como o próprio pedido já suspeitava, não prova por si só que o GRUPO de `DealGuessModal` foi destruído e
recriado — isso só uma remontagem de um ANCESTRAL (um `if`/`when` que troca de ramo, ou a função inteira sendo
chamada de um ponto de código diferente) explicaria.

### 2. Vasculhando a cadeia completa: `GameUiState` chega por `collectAsStateWithLifecycle` (sem problema aqui) —
### mas achou-se, pela primeira vez, `GameScreen`/`TableScreen` chamados de DOIS PONTOS DE CÓDIGO DIFERENTES

- `state: GameUiState` chega a `GameScreen` via `viewModel.uiState.collectAsStateWithLifecycle()`
  (`GameScreen.kt:80`) — não um `GameUiState` fabricado a cada recomposição; `TableScreen` recebe `state` como
  parâmetro direto (`GameScreen.kt:173`/`223`), sem outro `collectAsState*` no meio. A peculiaridade de
  `collectAsStateWithLifecycle` (resubscrever ao cruzar `STARTED`) foi considerada, mas ela reemite o ÚLTIMO
  valor do `StateFlow` (nunca `null`/um valor "zerado") — não explicaria `dealGuessPrompt` virando `null` por si
  só, e o `GameUiState` em si não seria recriado desse jeito (é o `StateFlow` da ViewModel, não um state local).
- Dentro de `TableScreen.kt`, nenhum `key(`, `Crossfade`, `AnimatedContent`, `SaveableStateHolder` nem
  `remember(state)`/`remember(snapshot)` (chave ampla) foi achado perto da linha 720 nem entre ela e o topo da
  função — só `if`s normais (`onReviewContinue == null`, `state.opening`, etc.), nenhum alternando de ramo
  durante uma partida normal.
- **Achado novo, nunca examinado nas 4 rodadas anteriores**: `TableScreenContent`'s lambda do `TourHost` (linha
  492) é, ela mesma, aninhada dentro de `GameScreen` (`GameScreen.kt`), que por sua vez é chamada por
  `GameDestination` (`app/src/main/kotlin/com/gtranca/ui/AppNavHost.kt`) de **dois pontos de código diferentes**
  dentro da MESMA função:
  ```kotlin
  @Composable
  private fun GameDestination(route: GameRoute, data: GameData, navController: NavHostController) {
      ...
      val session = viewModel { GameSession() }
      if (session.started) {
          val existing = viewModel<GameViewModel> { error(...) }
          GameScreen(existing, wifi = rememberLocalWifi(existing, data, navController)) { goHome() }  // PONTO A (linha 567)
          return
      }
      ...
      when (val ready = load) {
          ...
          is GameLoad.Ready -> {
              ... else {
                  ...
                  session.started = true
                  ...
                  GameScreen(viewModel, wifi = rememberLocalWifi(viewModel, data, navController)) { goHome() }  // PONTO B (linha 627)
              }
          }
      }
  }
  ```
  `GameSession.started` é um `var` comum (`class GameSession : ViewModel() { var started = false }`), **fora**
  do sistema de snapshot do Compose — mudar seu valor não invalida nada por si só. Isso por si só não é um bug: o
  PONTO B só é alcançado enquanto `started` ainda é `false` (a 1ª composição depois de escolher os boosters); a
  partir da primeira vez que vira `true`, qualquer reexecução de `GameDestination` segue sempre pelo PONTO A.
  **O problema em potencial**: PONTO A e PONTO B são posições de código DIFERENTES — o Compose identifica grupos
  de composição primariamente pela posição da chamada, não pelo valor dos parâmetros. Se `GameDestination`
  reexecutar do zero depois que `started` já é `true` (troca de PONTO B para PONTO A), o Compose não reconhece o
  `GameScreen(...)` do PONTO A como "o mesmo" `GameScreen(...)` do PONTO B — destrói o grupo antigo (com tudo
  dentro: `TableScreen`, `TourHost`, `DealGuessModal`, `remember(prompt)`, `frozen`) e cria um grupo novo do zero,
  exatamente a assinatura do sintoma (`frozen = null`, indicador reiniciando do início da faixa).
  - `GameDestination` tem parâmetros (`data: GameData`, `navController: NavHostController`) de tipos **sem**
    `@Stable`/`@Immutable`, definidos fora do módulo do Compose compiler plugin ou com propriedades de tipos de
    interface não anotados (`GameData`: só `val`s, mas de tipos de repositório como `SavedGameStore`,
    `SettingsRepository`, etc. — o compilador do Compose não consegue provar estabilidade desses tipos sem
    anotação) — o que torna bem provável que `GameDestination` seja **não-"skippable"**: qualquer recomposição do
    grupo pai (o `composable<GameRoute> { entry -> GameDestination(...) }` do `NavHost`, `AppNavHost.kt:316`) por
    QUALQUER razão (mesmo sem a identidade de `data`/`navController` mudar) obrigaria `GameDestination` a
    reexecutar do zero, revisitando o `if (session.started)` já `true` — e aí o PONTO A.
  - **Por que nenhum teste das 4 rodadas anteriores (80 cenários) poderia ter achado isto**: todos monatam
    `DealGuessModal`/`TableScreen` **direto** (`DealGuessModalRemountTest.kt`: `rule.setContent { ... TableScreen(state, vm) }`
    — nunca passam por `GameScreen`/`GameDestination`/`AppNavHost`). Por construção, o dual call-site nunca foi
    exercitado.
- `absorb()` (`GameViewModel.kt`) foi relido de novo por inteiro à procura de qualquer branch que publicasse
  `dealGuessPrompt == null` fora de `dealGuessSent`/`dealGuessDone` — nada novo encontrado além do que a 4ª
  rodada já tinha testado automaticamente em 54 cenários (`LocalDealGuessPromptRaceTest.kt`); mantém-se a
  conclusão de que a CAUSA, se estiver no `GameViewModel`, não foi achada por leitura nem por teste.

### 3. Prova do MECANISMO geral (não ainda da causa exata em produção)

`app/src/androidTest/kotlin/com/gtranca/DualCallSiteRemountTest.kt` (novo, 2 testes, roda com
`.\gradlew.bat :app:connectedDebugAndroidTest`, **ambos passam** no `Pixel_4_API_33`): reproduz, isolado (sem
precisar construir `GameDestination`/`AppNavHost`/`GameViewModel` de verdade), o formato exato do `if
(session.started) { content(); return } ... else { session.started = true; content() }` de `GameDestination` —
e prova que, ao forçar essa função a reexecutar do zero (simulando a leitura de um parâmetro "instável", como
`GameData`/`NavHostController` fariam na produção), o `content()` interno **perde todo o `remember`** por ter
sido chamado de um PONTO DE CÓDIGO diferente da vez anterior — exatamente o mecanismo que explicaria a
remontagem do `DealGuessModal`. Um 2º teste de controle, com um ÚNICO ponto de chamada (como `GameDestination`
deveria ser), prova que o MESMO gatilho, sem call-site duplicado, **não** remonta nada — isolando a causa ao
call-site duplicado em si, não a qualquer recomposição.

**O que isto prova e o que ainda não prova**: prova que o mecanismo (`if/else` com dois pontos de chamada do
mesmo composable, dentro da MESMA função) É capaz, em geral, de causar exatamente este tipo de remontagem.
**Não prova ainda** que é isto que acontece de verdade em produção, porque faltaria demonstrar (a) que
`GameDestination` É de fato não-"skippable" (não medido: precisaria do relatório do compilador do Compose,
`-P plugin:androidx.compose.compiler.plugins.kotlin:reportsDestination=...`, não gerado nesta rodada) e (b) que
ela de fato reexecuta pelo menos uma vez depois que `session.started` já é `true`, durante uma partida real (não
observado diretamente — precisaria instrumentar `GameDestination` em si, o que esta rodada não fez por ainda não
ter certeza de que vale a pena mexer num arquivo tão sensível, `AppNavHost.kt`, sem mais evidência).

### 4. Diagnóstico novo acrescentado, para a PRÓXIMA reprodução provar ou refutar de vez

`TableScreenMountCounter` (novo, `DealGuessOverlay.kt`, ao lado do resto do diagnóstico temporário): conta
quantas vezes `TableScreenContent` (que hospeda `DealGuessModal`, bem mais perto da raiz da tela) executa a 1ª
composição (`remember(Unit)`, que só reinicia se o PRÓPRIO composable for destruído e recriado — nunca numa
recomposição normal). Loga em `DealGuessDebugLog` (já visível na tela, no mesmo vídeo que o usuário grava) como
`"TABLE SCREEN MOUNTED #N"`. **Na próxima reprodução**: se, no mesmo instante em que aparecer "MODAL MOUNTED #2"
(do `DealGuessModal`), o log TAMBÉM mostrar um novo "TABLE SCREEN MOUNTED #2", confirma que a TELA INTEIRA
remontou (abrindo oficialmente a investigação de `GameDestination`/`AppNavHost`, com instrumentação direta nesse
arquivo, próxima rodada); se "TABLE SCREEN MOUNTED" ficar em #1 o tempo todo enquanto "MODAL MOUNTED" sobe sem
parar, a causa é mais local a `DealGuessModal`/`TourHost` (algo ainda não identificado), não o call-site
duplicado.

**Nada foi corrigido especulativamente em `GameDestination`/`AppNavHost.kt` nesta rodada** (o call-site duplicado
é, de todo modo, um padrão frágil que vale limpar independente da causa — unificar num ponto só de chamada de
`GameScreen` seria a correção óbvia — mas o pedido explícito desta rodada foi não aplicar nada especulativo sem
prova de causa; a limpeza fica para quando o diagnóstico do item 4 confirmar ou refutar a hipótese). Testes
novos desta rodada: `DualCallSiteRemountTest.kt` (mecanismo geral, prova positiva). Nenhum arquivo das rodadas
anteriores foi alterado, exceto `DealGuessOverlay.kt` (novo `TableScreenMountCounter`, aditivo) e `TableScreen.kt`
(uma linha de `remember(Unit) { TableScreenMountCounter.mount() }` no topo de `TableScreenContent`).

## Investigação 03-04/12/2026 (6ª rodada): a hipótese do `AppNavHost` é REFUTADA (nesta captura)

O usuário reproduziu de novo com o `TableScreenMountCounter` ligado (commit `ef4ea7a`). O log mostrou:

```
0 ms      TABLE SCREEN MOUNTED #1
22942 ms  TABLE SCREEN MOUNTED #2        (muito antes do palpite, provavelmente troca de partida/rodada normal)
24453 ms  MODAL MOUNTED #1 stage=MORTO   (1ª aparição do modal do morto desta rodada, não é remontagem)
...
35763 ms  onGuessDealNumber(19) aceito, dealGuessSent += DealGuessKey(roundNumber=1, stage=MORTO)
35764 ms  toque em stage=19 -> onGuess=true
35793 ms  MODAL MOUNTED #2 stage=MORTO   <<< remontagem do MODAL, 29 ms depois do toque
35794 ms  REMONTAGEM #2 pilha: [mesma pilha das rodadas 3-5, TableScreen.kt:727]
35843 ms  awaitingServer=true result=null frozen=null stage=MORTO
35859 ms  resolvido stage=MORTO correct=false width=19, dealGuessSent -= DealGuessKey(...)
```

**Achado decisivo**: a remontagem do `DealGuessModal` (35793ms) NÃO veio acompanhada de nenhuma nova entrada
`"TABLE SCREEN MOUNTED #3"` por perto (o log não corta nenhuma linha nesse intervalo — todas as 10+ linhas desde
0ms até 35859ms aparecem juntas na mesma captura). Ou seja: desta vez, o `DealGuessModal` remontou **sozinho**,
SEM a `TableScreenContent` (e tudo que ela hospeda) remontar junto. Isso **refuta** a hipótese do `GameDestination`
de dois pontos de chamada (5ª rodada): se fosse essa a causa, a `TableScreenContent` inteira teria que remontar
JUNTO com o modal (ela está mais embaixo na mesma árvore que seria descartada). A pilha de chamadas continua
idêntica (`TableScreen.kt:727`, mesmo `RecomposeScopeImpl.compose()`), mas agora sabemos que é um recompose scope
**LOCAL** a essa linha, não um descarte de uma árvore inteira vindo de cima.

**Novo diagnóstico adicionado** (`GameViewModel.kt`, função `build()`, achado/implementado por mim diretamente,
não por um agente): pega em flagrante o próprio `GameUiState.dealGuessPrompt` devolvendo `null` enquanto
`dealGuessSent` ainda tem a chave — a única combinação que, pela leitura do getter, explicaria o
`?.let { ... DealGuessModal(...) }` em `TableScreen.kt` deixar de chamar o composable por um instante (e por isso
perder o `remember(prompt)` na próxima vez que `dealGuessPrompt` voltar a não-nulo). Loga
`"dealGuessPrompt=NULL com dealGuessSent=... (flagrante!) phase=... done=... result=..."` direto em
`DealGuessDebugLog` (já visível na tela) toda vez que essa combinação aparecer no `GameUiState` realmente
publicado (não um valor fabricado por teste) — nenhuma rodada anterior tinha instrumentado isto diretamente no
`GameViewModel`; só inferiam a partir da remontagem do composable ou testavam a condição antiga (`dealGuessAwaitingServer`).

Se esta linha aparecer na próxima reprodução, confirma que a causa é do lado do `GameViewModel`/motor (uma
sequência de snapshots que ainda não foi identificada faz o getter cair no `else -> return null` por engano). Se
NÃO aparecer, mesmo com uma nova remontagem do modal capturada, a causa é puramente da camada de composição (algo
acima de `DealGuessModal` mas abaixo de `TableScreenContent` — ainda não identificado; precisaria de mais
contadores de montagem em pontos intermediários, ex. `TourHost`, ou revisar com cuidado o que existe entre a
linha 727 e o topo de `TableScreenContent`).

Nenhuma correção aplicada ainda — só o diagnóstico novo. `TableScreenMountCounter`/a pilha de chamadas continuam
no código (podem ajudar a descartar outras hipóteses numa próxima captura, mesmo não tendo confirmado esta).

## Investigação 04/12/2026 (9ª rodada): o hoisting da 8ª rodada NÃO resolveu — o pulo continua

O usuário reproduziu de novo com o APK da 8ª rodada (commit `38deb71`, `dealGuessTappedNumber` hospedado no
`GameViewModel`). Minha 1ª análise do vídeo (olhando só uma janela de quadros que começava pouco depois do toque)
pareceu mostrar o número subindo liso, sem pulo — EU relatei ao usuário que parecia corrigido. O usuário confirmou
que **o bug ainda repete nitidamente**, e uma reanálise cuidadosa (quadro a quadro, desta vez cobrindo o instante
exato do toque) achou o pulo que eu tinha perdido: o número mostrado (21, o valor tocado) cai pra 12
(`dealGuessMortoRange().first`) bem no instante da remontagem (`MODAL MOUNTED #2`/`REMONTAGEM #2`, mesma pilha de
sempre), exatamente como antes da 8ª rodada — a única diferença é que agora `frozen` vem de `tappedNumber`
(parâmetro), não de `remember` local, então o pulo só pode significar que `tappedNumber` (`GameUiState.
dealGuessTappedNumber`) foi lido como `null` NESSA recomposição específica — mesmo o código mostrando que
`dealGuessSent`/`dealGuessTapped` são sempre escritos JUNTOS, atomicamente, no mesmo `local.update` (não deveria
ser possível ter um sem o outro).

**Novo diagnóstico adicionado** (`DealGuessOverlay.kt`, logo após `val frozen = tappedNumber`): loga
`"compoe tappedNumber=... result=... awaitingServer=... stage=..."` toda vez que o corpo de `DealGuessModal`
recompõe (não só na 1ª montagem) — para flagrar, em qual composição específica, `tappedNumber` chega `null`
quando não deveria.

**Achado, com o diagnóstico ligado**: o usuário reproduziu de novo (`compoe tappedNumber=...` no log) e desta vez
**NÃO houve nenhuma remontagem** (nenhuma linha "MODAL MOUNTED #2"/"REMONTAGEM" no log) — mas o sintoma apareceu
mesmo assim. A sequência exata:

```
8946 ms  onGuessDealNumber(29) aceito, dealGuessSent += DealGuessKey(roundNumber=1, stage=MORTO)
8947 ms  toque em stage=29 -> onGuess=true
8951 ms  compoe tappedNumber=29 result=null awaitingServer=true stage=MORTO      (correto, logo após o toque)
9019 ms  resolvido stage=MORTO correct=false width=29, dealGuessSent -= DealGuessKey(...)
9030 ms  compoe tappedNumber=null result=false awaitingServer=true stage=MORTO   <<< tappedNumber já null aqui!
9234 ms  compoe tappedNumber=null result=false awaitingServer=true stage=MORTO
... (continua null por mais ~1,5 s, o indicador volta a animar sozinho)
```

**Causa raiz, desta vez confirmada e simples**: a 8ª rodada limpava `dealGuessTapped` em `applyDealGuessReaction`,
no MESMO instante da resolução — mas o modal continua na tela por mais `DEAL_GUESS_MODAL_RESULT_MILLIS` (1,5 s)
mostrando o selo ✓/✗ ao lado do número. Com `dealGuessTapped` já vazio, `tappedNumber` volta a `null` ali, o
indicador descongela e recomeça a animar sozinho DURANTE essa janela — reproduzindo o sintoma do usuário por um
mecanismo totalmente diferente do original (nenhuma remontagem envolvida desta vez), um bug NOVO introduzido pelo
próprio hoisting da 8ª rodada, não um resquício do mistério das rodadas 3-8.

**Corrigido** (`GameViewModel.kt`): `dealGuessTapped` deixou de ser limpo em `applyDealGuessReaction` e passou a
ser limpo em `dispatchDealGuessSideEffects`, no MESMO `local.update` que zera `dealGuessModalResult` (depois de
`DEAL_GUESS_MODAL_RESULT_MILLIS`) — nunca antes do selo sumir. Teste novo em `DealGuessViewModelTest.kt`
(`` `§3_6 02_12 dealGuessTappedNumber continua igual ao toque enquanto o selo ainda esta na tela` ``) prova a
janela exata: o número continua igual ao tocado até 1 ms antes do fim de `DEAL_GUESS_MODAL_RESULT_MILLIS`, e só
vira `null` depois dele passar — falhava sem a correção, passa com ela.

Isto NÃO prova nem refuta o mistério da remontagem em si (rodadas 3-8) — só prova que ele não é a ÚNICA causa do
sintoma relatado: havia pelo menos dois mecanismos diferentes produzindo o mesmo efeito visual. Falta confirmar,
numa próxima reprodução, se o sintoma desaparece de vez agora que os dois estão corrigidos (o hoisting cobre a
remontagem, se ela ainda acontecer; esta correção cobre o caminho sem remontagem nenhuma).

## Investigação 04/12/2026 (7ª rodada): a hipótese do `GameUiState.dealGuessPrompt` nulo também é REFUTADA

O usuário reproduziu de novo com o diagnóstico "flagrante" da 6ª rodada ligado (commit `6ef3206`). O log mostrou
de novo a mesma remontagem (`MODAL MOUNTED #2`, pilha idêntica em `TableScreen.kt:727`, nem `TABLE SCREEN MOUNTED
#2` por perto) — mas, desta vez, **a linha `"dealGuessPrompt=NULL com dealGuessSent=... (flagrante!)"` também
NÃO apareceu**. Ou seja: o próprio `GameUiState` publicado nunca teve `dealGuessPrompt == null` enquanto
`dealGuessSent` tinha a chave, na janela toda entre o toque e a resolução — confirmado agora por instrumentação
direta no `GameViewModel`, não só por inferência.

Isso refuta (ou pelo menos não suporta) a hipótese de que o getter cai no `else -> return null` por uma sequência
de snapshots inesperada. Resumindo as 3 últimas rodadas: nem a `TableScreenContent` inteira remonta (5ª/6ª), nem
`dealGuessPrompt` chega a publicar `null` (6ª/7ª) — mas o `DealGuessModal` perde o `remember(prompt)` mesmo assim.

Também descartei por raciocínio (sem reprodução ainda) a hipótese de `onReviewContinue` oscilar entre `null`/
não-`null`: isso levaria `GameScreen.kt` (o `if/else if/else` que decide entre `BoosterSelectorScreen`/
`FinalTableReview`/`EndScreens`/`TableScreen`, linhas ~110-174) a trocar de ramo, o que destruiria a
`TableScreenContent` inteira — já descartado pela 6ª rodada (`TableScreenMountCounter` ficaria em 2, não só o
`DealGuessMountCounter`).

**Novo diagnóstico adicionado** (`DealGuessIfBlockMountCounter`, `DealGuessOverlay.kt` + uma linha em
`TableScreen.kt`, dentro do `if (onReviewContinue == null) { ... }` mas FORA do `?.let { DealGuessModal(...) }`):
biseca o que sobra entre os dois extremos já descartados. Se `"IF BLOCK MOUNTED #2"` aparecer junto de `"MODAL
MOUNTED #2"` na próxima reprodução, confirma que o PRÓPRIO bloco `if` perde o grupo (algo específico dele, não
`onReviewContinue` nem `dealGuessPrompt` publicado) — hipótese ainda não identificada. Se NÃO aparecer (ficar em
#1), a perda é hiper-localizada ao `?.let { DealGuessModal(...) }` sozinho — nesse caso a única explicação que
sobra é algo na leitura de `state.dealGuessPrompt` especificamente DENTRO da expressão `?.let`, possivelmente um
comportamento do Compose que ainda não foi identificado (stability inference de `DealGuessPrompt`/`IntRange`,
alguma peculiaridade do "strong skipping" do compilador do Compose, ou algo do tipo) — nesse caso, a próxima
etapa provavelmente precisa de uma ferramenta de inspeção da árvore de composição em tempo real (Layout
Inspector/Recomposition Highlighter), não mais logs de texto.

## 8ª rodada (04/12/2026): correção definitiva por hoisting de estado, sem causa raiz confirmada do Compose

Depois de 7 rodadas de investigação (resumidas acima) sem achar o mecanismo exato do Compose por trás da perda do
`remember(prompt)` — nem a `TableScreenContent` inteira remonta junto (5ª/6ª rodada), nem o bloco `if` que envolve
a chamada remonta sozinho (7ª rodada), nem `GameUiState.dealGuessPrompt` chega a publicar `null` em momento algum
(6ª/7ª rodada) — a decisão foi **parar de caçar a causa raiz na camada de composição** e aplicar uma correção
arquitetural defensiva que torna o sintoma impossível, qualquer que seja o mecanismo exato por trás dele. A ideia
bate com o princípio já declarado do projeto ("a tela nunca decide sozinha" — aqui, "a tela nunca *guarda*
sozinha"; `legalActions` é a única fonte de jogadas válidas, e agora o número congelado do indicador também tem
uma única fonte, o `GameViewModel`, nunca a memória de composição de um `Composable`).

**O que mudou:** o valor "congelado" do palpite (`frozen`, antes `var frozen by remember(prompt) {
mutableStateOf<Int?>(null) }` dentro de `DealGuessModal`, `app/src/main/kotlin/com/gtranca/ui/game/
DealGuessOverlay.kt`) deixou de ser estado LOCAL do Compose e passou a vir do `GameViewModel`/`GameUiState` — a
MESMA fonte de verdade que já guarda `dealGuessSent`/`dealGuessDone`/`dealGuessModalResult`.

1. `GameUiState` (e o `Local` privado do `GameViewModel`, `app/src/main/kotlin/com/gtranca/ui/game/
   GameViewModel.kt`) ganharam `dealGuessTapped: Map<DealGuessKey, Int>` — o número exato que o jogador tocou,
   guardado pela mesma chave (`DealGuessKey(roundNumber, stage)`) que `dealGuessSent` já usa.
2. `GameViewModel.onGuessDealNumber` grava `dealGuessTapped[key] = number` no MESMO `local.update` que já grava
   `dealGuessSent += key`.
3. A entrada é limpa nos MESMOS lugares em que `dealGuessSent` já perdia a chave: dentro de
   `applyDealGuessReaction` (palpite resolvido de verdade) e no timeout de `DEAL_GUESS_RESEND_MILLIS` (envio
   perdido) — nunca vaza entre partidas/etapas.
4. `GameUiState.dealGuessTappedNumber: Int?` é o getter de conveniência (lê `dealGuessTapped` pela chave do
   `dealGuessPrompt` atual).
5. `DealGuessModal` (`DealGuessOverlay.kt`) ganhou o parâmetro `tappedNumber: Int?`; o corpo trocou `var frozen by
   remember(prompt) { mutableStateOf<Int?>(null) }` (+ o `LaunchedEffect(awaitingServer, result)` que o
   destravava) por `val frozen = tappedNumber` — sem `remember`, sem `LaunchedEffect`: quando o `GameViewModel`
   limpa a entrada do mapa (passo 3), o parâmetro publicado volta a `null` sozinho na próxima composição, e o
   indicador recomeça a animar — tudo vindo do `GameUiState`, nunca de memória local perdível.
6. O call site em `TableScreen.kt` (`state.dealGuessPrompt?.let { prompt -> DealGuessModal(...) }`) passa
   `state.dealGuessTappedNumber` também.

**Por que isto torna o sintoma impossível, não só "deveria funcionar":** o sintoma relatado (`a barra volta a
animar sozinha bem no instante em que o selo ✓/✗ aparece`) só existe porque `frozen` morava num `remember(prompt)`
— um estado que o Compose associa a um GRUPO de composição específico; se esse grupo for destruído e recriado por
QUALQUER motivo (órfão, instabilidade de parâmetro, posição de chamada, ou qualquer outro mecanismo do Compose
ainda não identificado), o `remember` reinicia do valor padrão (`null`), e a barra, sem saber que já tinha sido
tocada, volta a animar. Depois da correção, não existe mais nenhum `remember`/estado de composição guardando esse
valor: `frozen` é uma leitura direta de um parâmetro, e o parâmetro vem do `GameUiState` publicado pelo
`GameViewModel` — uma `StateFlow` que sobrevive a qualquer remontagem do composable que a lê (é assim que
`uiState` já sobrevive, por exemplo, a `TableScreenContent` remontar sozinha sem perder o placar ou a mão do
jogador). Não importa SE o `DealGuessModal` remonta, nem POR QUE remonta: a próxima composição, remontada ou não,
sempre lê o mesmo `tappedNumber` do `GameUiState` atual, porque não há mais nenhum outro lugar onde esse valor
poderia estar guardado.

**Prova automatizada** (`app/src/androidTest/kotlin/com/gtranca/DealGuessModalHoistedTapSurvivesRemountTest.kt`):
em vez de tentar reproduzir a remontagem orgânica (que nenhuma das 7 rodadas anteriores conseguiu provocar sob
comando), o teste monta `DealGuessModal` sozinho (sem `GameViewModel`/bots/mesa) e força uma remontagem TOTAL e
DELIBERADA com `key(remountGeneration)` — o jeito mais direto do próprio Compose de destruir e recriar um grupo de
composição, pelo menos tão severo quanto qualquer remontagem orgânica já vista nos logs do usuário. Mesmo assim, o
número mostrado continua o mesmo depois da remontagem (e ao longo de vários quadros reais seguintes, provando que
a barra não voltou a animar) — porque vem do parâmetro `tappedNumber`, nunca de um `remember` que a remontagem
acabou de apagar. Uma segunda prova (contraprova) confirma que o indicador volta a animar normalmente quando o
`GameUiState` simulado zera `tappedNumber` (o que o `GameViewModel` de verdade faz sozinho ao resolver o palpite
ou perder o envio) — a correção não trava a barra para sempre, só enquanto o palpite ainda estiver "em voo".

## Encerramento (04/12/2026): debug removido, o usuário não conseguiu mais reproduzir

Depois da correção de timing (acima), o usuário tentou reproduzir várias vezes e não conseguiu mais — nem o
pulo do indicador, nem qualquer sinal do sintoma original. A pedido dele, removi todo o diagnóstico temporário
das 10 rodadas (`DealGuessDebugLog`, `DealGuessMountCounter`, `TableScreenMountCounter`,
`DealGuessIfBlockMountCounter`, `DealGuessDebugOverlay`, a pilha de chamadas da remontagem, e todas as chamadas de
log espalhadas por `GameViewModel.kt`/`DealGuessOverlay.kt`/`TableScreen.kt`) — nenhum deles tinha mais função
depois da correção confirmada. `DealGuessModalRemountTest.kt` (rodadas 3/4, dependia do `DealGuessMountCounter`)
foi removido junto; `DealGuessModalHoistedTapSurvivesRemountTest.kt` (prova a garantia real — o número sobrevive
a uma remontagem forçada, sem depender de contador nenhum) continua como regressão definitiva. Os demais testes
de investigação (`LocalDealGuessMortoRaceTest`, `LocalDealGuessPromptRaceTest`, `StateFlowImmediateReentrancyTest`,
`OnlineDealGuessMortoIntegrationTest`, `DualCallSiteRemountTest`, o teste de timing em `DealGuessViewModelTest`)
também ficam, como regressão.

**Status final**: a causa raiz exata da remontagem orgânica do Compose (rodadas 3-9) nunca foi identificada com
certeza — mas o sintoma está coberto por dois ângulos independentes (hoisting do número para o `GameViewModel`,
que sobrevive a qualquer remontagem; e o timing de limpeza corrigido para nunca soltar o número antes do selo
sumir), e o usuário confirmou não reproduzir mais depois de ambos aplicados.
