# **Regras Oficiais do Jogo de Tranca**
### *Documento técnico para implementação digital*

> Esta é a **especificação final** usada pelo motor de regras. Cada regra tem um número de seção (ex.: `§5.4`), que deve ser citado nos testes automatizados que a verificam.
>
> O documento descreve as **regras-base** (perfil **Clássica**). Os pontos que podem variar de uma mesa para outra são **parâmetros de regra**, marcados no texto como *(parâmetro `nome`; base: valor)*. A lista completa e os perfis que alteram esses valores estão em §14.2 e §14.3; tudo que não é parâmetro vale igual em qualquer perfil.

---

## 📌 **1. Componentes do Jogo**

- O jogo utiliza **2 baralhos padrão**, sem curingas de fábrica (total de **104 cartas**).
- Cada baralho contém cartas de **2 a 10**, **Valete (J)**, **Dama (Q)**, **Rei (K)** e **Ás (A)**, nos quatro naipes tradicionais.
- Com o parâmetro `maxWildsPerMeld` em **0** (§6.3, §14.2), os **oito 2** (coringas) **saem do jogo**: o baralho fica com **96 cartas**.
- As cartas são embaralhadas aleatoriamente no início de cada partida, formando **um único monte**. O mesmo algoritmo é repetido uma quantidade sorteada de vezes entre **2 e 7** (sorteio feito com a mesma semente da partida: reprodutível); essa quantidade é **pública** e, com a distribuição certeira (§3.6) ligada, aparece numa mensagem simples na tela antes do primeiro palpite.

### **1.1. Lados**
- **Modo individual:** 2 jogadores (humano × máquina). Cada jogador é um **lado**.
- **Modo duplas:** 4 jogadores (humano + parceiro virtual × dupla virtual). Cada dupla é um **lado**; os parceiros sentam em posições opostas.
- Neste documento, **"lado"** significa o jogador (modo individual) ou a dupla (modo duplas).
- No **multijogador local** (§16), os assentos de uma mesa podem ser ocupados por **jogadores humanos**, cada um no seu celular, e os demais por jogadores virtuais; os lados e as regras de jogo são exatamente os mesmos.

---

## 📌 **2. Estrutura do Jogo**

- O jogo é composto por **múltiplas partidas**.
- O vencedor do jogo é o lado que atingir a **pontuação-alvo** (ver §14), padrão **3.000 pontos**, com a maior pontuação.

---

# **3. Distribuição das Cartas**

### **3.1. Mão dos jogadores**
- Cada jogador recebe, como alvo, **11 cartas** (44 cartas no total em duplas, 22 em individual).
- **Estilo de distribuição** (sorteado por partida, com a mesma semente da partida: reproduzível; **50%** de chance para cada um, 01/12/2026): **um a um** (uma carta por vez, revezando entre os jogadores, sentido anti-horário a partir de quem abre a partida, §4.2) ou **de três em três** (até 3 cartas por vez para cada jogador, revezando do mesmo jeito; o último lote de um jogador pode ter menos de 3, se o restante não for múltiplo de 3). O mesmo estilo sorteado vale para os mortos (§3.2), e a tela de distribuição anima exatamente esse estilo (`docs/telas-app.md` 3.8.1) — não é mais um sorteio só da animação, independente da regra.
- Com a distribuição certeira desligada (`dealGuessBonusEnabled`, §3.6), a mão sempre recebe exatamente o alvo (11 por jogador), do topo do monte, no estilo sorteado. Ligada, a contagem real tirada do monte é o **palpite de quem distribui a mão**, com as correções do §3.6 — que garantem que o resultado final continue sempre em 11 cartas por jogador.

### **3.2. Mortos**
- São formados **2 mortos**, cada um com **11 cartas** como alvo (22 no total), distribuídos **depois das mãos**, no estilo sorteado (§3.1): **um a um**, alternando entre os dois mortos a cada carta (1ª carta para o 1º morto, 2ª para o 2º morto, 3ª para o 1º morto…); ou **de três em três**, alternando a cada lote de até 3 cartas.
- Os mortos ficam na mesa como **dois montes separados**, com as cartas **viradas para baixo**: todos sabem que eles existem, mas ninguém pode ver suas cartas até pegá-los.
- Com a distribuição certeira desligada, os mortos sempre recebem exatamente o alvo (11 cada). Ligada, a contagem real tirada do monte é o **palpite de quem distribui o morto**, com as correções do §3.6 — que garantem que o resultado final continue sempre em 11 cartas por morto.

### **3.3. Monte**
- As cartas restantes formam o **monte**, virado para baixo. Com a distribuição certeira desligada, ou com os dois palpites exatos, tem sempre o mesmo tamanho de hoje (60 cartas no modo individual, 38 no modo duplas; sem os 2, §1: 52 e 30). Ligada, só o **erro pra mais na mão** de fato encolhe o monte final: as cartas em excesso somem da partida (§3.6), então o monte fica menor por essa mesma quantidade. O erro pra mais no morto **não** encolhe o monte (o excedente volta pro topo dele). Erros pra menos, em qualquer um dos dois papéis, **tiram** cartas do fim do monte pra completar a mão/morto — mas, sozinhos (sem um erro pra mais acompanhando), a conta se fecha: o monte final acaba no mesmo tamanho de sempre, só muda quais cartas específicas ficam nele. Fora da distribuição, nada sai do monte: as reposições de 3 vermelho (§6.5) só começam na vez de cada jogador (§3.5).

### **3.4. Lixo inicial**
- O lixo começa **vazio**. O primeiro jogador, portanto, compra obrigatoriamente do monte.

### **3.5. Três vermelhos recebidos na distribuição**
- Os 3 vermelhos recebidos ficam **na mão** do jogador (só ele os vê). **Nada é trocado na distribuição.**
- Um 3 vermelho só pode ser trocado **na vez do jogador, nunca antes**. No **início de cada vez** (e, para o primeiro jogador, no início da sua primeira jogada), **antes de comprar**, todos os 3 vermelhos da mão são **baixados automaticamente** e **repostos imediatamente** com cartas do topo do monte, incluindo as reposições em cadeia (ver §6.5).
- Assim, cada jogador troca os seus 3 vermelhos apenas quando chega a sua vez: o 1º jogador antes da sua primeira compra, o seguinte (sentido anti-horário, §4.2) no início da sua primeira vez, e assim por diante.
- As trocas são **públicas**: todos os jogadores são avisados, na ordem em que aconteceram, de **quem** baixou cada 3 vermelho. As cartas recebidas como reposição continuam ocultas (vão para a mão de quem trocou).
- O registro público de trocas também diz, de cada 3 vermelho baixado, se ele chegou como **reposição em cadeia** (veio do monte durante a própria troca) ou se já estava na mão. É informação pública (todos veem o 3 vermelho baixado) e serve para a interface encenar a troca na ordem certa.
- **Encenação na interface (não muda regra):** quando um jogador baixa **dois ou mais** 3 vermelhos de uma vez (os da mão no início da vez, §3.5, ou os que vieram no morto, §9.4), a troca é mostrada **de uma só vez**: os 3 vermelhos saem juntos da mão (ou do morto) para a área dos 3 vermelhos do lado, a segunda carta um pouco depois da primeira, e em seguida as reposições saem juntas do monte para a mão, também com a segunda um pouco depois. Um 3 vermelho que chega como reposição em cadeia (§6.5) é uma troca seguinte. A troca do **próprio jogador** é só um **aviso**, como a dos demais jogadores (sem botões nem confirmação), e fecha sozinha.
- **Histórico da vez:** os 3 vermelhos que um jogador baixou na sua vez mais recente (no início dela ou durante a jogada, inclusive os do morto e as reposições em cadeia) aparecem **em primeiro lugar** no resumo da última jogada dele na pílula do jogador (símbolo ♥ com as cartas) e no detalhe que abre ao tocar no jogador, antes das demais ações da vez.

### **3.6. Distribuição certeira** *(parâmetro `dealGuessBonusEnabled`; base: sim)*
- Antes de qualquer palpite, a tela mostra uma mensagem simples informando quantas vezes as cartas foram embaralhadas naquela partida (§1): **"Embaralhamos XX vezes as cartas."**.
- Antes da distribuição, dois assentos **palpitam** a quantidade certa de cartas, por um jogo de pontaria numa barra. Desde o ajuste de 01/12/2026, **o palpite determina a contagem real** tirada do monte para a mão e para o morto — ver "O que acontece com o palpite" abaixo, cujas correções garantem que o resultado final sempre feche em 11 cartas por jogador e 11 por morto, **mesmo quando ninguém acerta o número**. Acertar o número exato ainda rende, à parte disso, um **bônus de pontos** (§12.1).
- **Quem palpita:** o jogador que distribui a mão é o **anterior** (sentido anti-horário, §4.2) ao jogador que abre a partida (§4.1); o jogador que distribui o morto é o **anterior** a esse. No modo individual (2 assentos), "o anterior" ao jogador que abre a partida é o **outro** jogador (que palpita a mão), e "o anterior a esse" volta a ser o próprio jogador que abre a partida (que palpita o morto e, por já ser quem inicia a partida, joga a seguir): os dois papéis ficam sempre em assentos diferentes, assim como em duplas.
- **Palpite da mão:** o jogador escolhe, com um **único toque**, um número de cartas numa barra cujo indicador percorre, ida e volta, só os estágios entre **35 e 55** (modo duplas) ou **12 e 32** (modo individual) — não mais o baralho inteiro (ajuste de 14/11/2026, pra facilitar o jogo: faixa bem mais estreita que antes, sempre em torno do alvo de verdade). O toque marca o estágio em que o indicador estiver naquele instante como o número escolhido. O alvo de verdade é **44** (modo duplas) ou **22** (modo individual) — o total de cartas que as mãos devem receber (§3.1); acertar esse número exato ainda ganha o bônus (§12.1), e a mão é dessa vez distribuída sem nenhuma correção.
- **O que acontece com o palpite da mão** (número escolhido `N`, alvo `A` = 44 ou 22, contando a partir do topo do monte):
  - **`N == A`:** a mão recebe exatamente `A` cartas, no estilo sorteado (§3.1). Sem correção.
  - **`N < A` (erro pra menos, ex.: 40 em vez de 44):** a mão recebe, por ora, as `N` cartas do topo do monte. A diferença (`A - N`) é completada **no final de toda a distribuição** (depois do palpite do morto, abaixo), tirando `A - N` cartas do **fim do monte** e entregando-as aos mesmos jogadores, na mesma ordem, em que a distribuição normal (§3.1) continuaria a partir da carta `N` — nenhum jogador fica abaixo de 11 cartas.
  - **`N > A` (erro pra mais, ex.: 48 em vez de 44):** a mão recebe só as `A` cartas certas — nenhum jogador passa de 11. As `N - A` cartas seguintes do monte **somem da partida**: não vão para a mão, nem ficam disponíveis para o morto ou para o monte final. Quem distribui o morto a seguir passa a contar a partir da carta `N` (não da carta `A`) — com `N - A` cartas de monte a menos disponíveis do que teria se o palpite tivesse sido exato.
- **Palpite do morto:** feito **depois** do palpite da mão, do mesmo jeito (um único toque), numa barra cujo indicador percorre os estágios entre **12 e 32**, em qualquer modo, contando a partir de onde a mão parou (acima). O alvo de verdade é **22** — o total de cartas que os dois mortos devem receber (§3.2); acertar esse número exato ainda ganha o bônus (§12.1), e o morto é dessa vez distribuído sem nenhuma correção.
- **O que acontece com o palpite do morto** (número escolhido `M`, alvo 22), nos mesmos princípios do palpite da mão, com uma diferença no erro pra mais:
  - **`M == 22`:** o morto recebe exatamente 22 cartas, no estilo sorteado, alternando entre os dois mortos (§3.2). Sem correção.
  - **`M < 22` (erro pra menos, ex.: 19):** o morto recebe, por ora, as `M` cartas; a diferença (`22 - M`) é completada **no final da distribuição**, tirando `22 - M` cartas do fim do monte, do mesmo jeito que a correção da mão acima — sempre fechando os dois mortos em 11 cada.
  - **`M > 22` (erro pra mais, ex.: 25):** o morto recebe só as 22 cartas certas. As `M - 22` cartas em excesso **voltam para o topo do monte** (ficam disponíveis: são as primeiras cartas do monte final) — diferente do erro pra mais da mão (acima), porque não existe um terceiro palpite depois do morto que perderia acesso a elas.
- A distribuição de verdade (mão e morto) só acontece depois de resolvido o palpite do morto, o segundo dos dois: antes disso ninguém tem carta nenhuma na mão nem no morto, e nenhuma carta do monte é mostrada (§3.3). A encenação na tela segue mostrando mão primeiro, depois morto (`docs/telas-app.md` 3.8.1), mesmo a distribuição de verdade sendo um único passo.
- **Jogadores virtuais:** participam do palpite com uma taxa de acerto pelo seu nível (§14.5): Fácil 5%, Médio 15%, Difícil 25%. Quando não acertam, o número escolhido é qualquer outro dentro da faixa (35–55 ou 12–32, conforme o papel e o modo) — e, desde o ajuste de 01/12/2026, esse erro passa a valer de verdade na distribuição (acima), não só na pontuação.
- Com o parâmetro desligado, a fase de palpite não acontece: a distribuição começa direto, como hoje, sempre no alvo (11 por jogador, 11 por morto).

---

# **4. Ordem de Jogada**

### **4.1. Primeiro jogador**
- Na **primeira partida** do jogo, o jogador inicial é escolhido aleatoriamente.
- Nas partidas seguintes, depois que a partida anterior terminar (com ou sem vencedor) e seus pontos forem computados, a nova partida é iniciada pelo **próximo jogador, no sentido anti-horário (§4.2), depois do que iniciou a partida anterior**.

### **4.2. Sentido**
- A ordem de jogada segue **sentido anti-horário**: o próximo a jogar é o jogador **à direita** de quem acabou de jogar.
- Assim, cada jogador recebe o descarte do jogador **à sua esquerda** (que joga antes dele) e descarta para o jogador **à sua direita** (que joga depois dele).

### **4.3. Estrutura de uma jogada**
Cada jogador, na sua vez, executa as ações na seguinte ordem:

1. **Comprar uma carta do monte**
   ou
   **Pegar o lixo**, se permitido (ver §5).

   São **alternativas exclusivas**, feitas **uma única vez**, no **início** da jogada: quem comprou do monte não pode pegar o lixo, e quem pegou o lixo não compra do monte. Nenhuma outra ação (baixar, acrescentar, descartar) pode ser feita antes desta etapa.

2. **Realizar qualquer ação, em qualquer ordem e quantas vezes quiser**, até descartar:
   - Baixar novos conjuntos.
   - Acrescentar cartas a conjuntos do seu lado já na mesa.

3. **Descartar uma carta**, finalizando sua jogada (ver §8), exceto quando bater baixando todas as cartas (ver §11).

> Antes da etapa 1, no **início da vez**, os 3 vermelhos que o jogador tem na mão são baixados e repostos **automaticamente** (§3.5, §6.5). Os que chegam durante a jogada (compra do monte, morto direto, reposição) também são trocados na hora. A troca não é uma ação do jogador.

---

# **5. Regras do Lixo**

### **5.1. Condições para pegar o lixo**
O jogador **só pode pegar o lixo** se conseguir **levar imediatamente para a mesa** a **carta do topo** (a última descartada pelo jogador anterior), de uma das formas:

- **Formando um novo conjunto** com a carta do topo e **pelo menos 2 cartas da própria mão** (um coringa da mão pode ser usado, respeitando o limite de 1 coringa por conjunto); ou
- **Acrescentando** a carta do topo a um **conjunto do seu lado já na mesa**, sozinha ou junto com cartas da própria mão, desde que o acréscimo todo seja válido (ex.: com 4-5-6♥ na mesa e 8♥ no topo, o jogador pode acrescentar 7♥ da mão e o 8♥ do topo juntos).

A carta do topo **não pode ir para a mão** e **não pode ser combinada com as demais cartas do lixo** para formar o conjunto. As "cartas da própria mão" são as que o jogador já tinha **antes de pegar o lixo**; as demais cartas do lixo só chegam à mão depois que o topo foi levado à mesa (§5.2).

**Sem misturar origens** *(parâmetro `discardPickupRequiresSingleOrigin`; base: não)*. Com o parâmetro em **sim**, o acréscimo da carta do topo (aqui e em §5.4) só pode ser feito **sozinha** — nunca combinada com cartas da própria mão na mesma jogada de pegar o lixo. No exemplo acima (4-5-6♥ na mesa, 8♥ no topo), pegar esse lixo **deixa de ser possível**: o 8♥ sozinho não fecha o buraco do 7 (vira uma sequência com buraco sem coringa, proibido por §6.2), e não há como usar o 7♥ da mão junto com ele nessa jogada. Restam só as duas formas que não misturam origem: um **conjunto novo** feito só com cartas da mão (mais o topo), ou um **acréscimo** feito só com a carta do topo, sem nenhuma carta da mão junto.

### **5.2. Conteúdo do lixo**
Ao pegar o lixo de forma válida:

- O jogador recebe **todas as demais cartas do lixo**, que vão para a **mão**.
- A partir daí, essas cartas podem ser usadas normalmente na mesma jogada.

### **5.3. Travamento do lixo (3 preto)**
- Se o topo do lixo for um **3 preto**, ele **não pode ser levado à mesa**.
- Portanto, o lixo fica **travado** para o próximo jogador, que **não pode pegar o lixo** e deve **comprar do monte**.
- Depois que esse jogador descartar, o próximo pode pegar o lixo normalmente (se puder levar o novo topo à mesa), e o 3 preto vai para a mão junto com as demais cartas.

### **5.4. Coringa no topo**
- Se o topo do lixo for um **coringa (2)**, o lixo **pode ser pego** normalmente, seguindo §5.1, §5.2 e todas as regras de conjuntos com coringa (§6.3):
  - **Conjunto novo:** o coringa do topo com **pelo menos 2 cartas naturais da mão** (como o conjunto só pode ter 1 coringa, as cartas da mão não podem incluir outro coringa); ou
  - **Acréscimo:** o coringa do topo a um conjunto do seu lado **que ainda não tenha coringa**, sozinho ou junto com cartas da mão (sujeito ao mesmo `discardPickupRequiresSingleOrigin` de §5.1: com o parâmetro em sim, só sozinho). Se o conjunto for uma canastra limpa, ela passa a ser **suja**.
- O jogador leva **todas as demais cartas do lixo** para a mão (§5.2).
- Pegar ou não esse lixo, sabendo que o coringa pode sujar um jogo limpo, é decisão de estratégia do jogador.

### **5.5. Lixo vazio**
- Não é possível pegar o lixo quando ele está vazio.

### **5.6. Visibilidade**
- O lixo é **aberto**: todas as cartas que o compõem ficam visíveis a todos os jogadores (humanos e virtuais).
- No multijogador local (§16.4), o lixo inteiro é enviado a todos os celulares; as demais cartas ocultas (mãos dos outros, monte e mortos) nunca são.

### **5.7. Lixo oculto (opcional)** *(parâmetro `discardPileVisible`; base: sim, como em §5.6)*
Regra opcional. Com o parâmetro em **não**:

- Na tela, o lixo passa a aparecer **empilhado, carta sobre carta**: só a **carta do topo** continua sempre visível (é indispensável para decidir se vale a pena pegar o lixo, §5.1); as demais cartas da pilha somem de vista.
- O **contador de cartas do lixo** e a função de **ver o lixo completo** ficam **bloqueados** enquanto essa regra estiver ligada.
- Isso é só uma restrição de **tela**: continua valendo tudo o que já estava decidido antes (§5.1 a §5.5, §5.2 — ao pegar o lixo, o jogador recebe todas as cartas normalmente) e nada muda na sincronização entre jogadores (§16.4); o que muda é só o que fica visível no momento, para forçar o jogador a **memorizar** o que foi descartado em vez de poder conferir depois.
- Depois de cada descarte, o jogo espera **mais 1 segundo** antes de seguir para a próxima etapa, dando tempo de todos os jogadores (humanos) verem a carta que acabou de ir para o lixo antes que ela "desapareça" na pilha. Esse segundo a mais é só uma pausa de apresentação entre jogadas: quando a mesa também tem um **tempo de jogada** limitado (§18.4, só no jogo online), esse segundo não é descontado do relógio de ninguém, porque acontece **depois** do descarte de quem jogou e **antes** de o relógio do próximo jogador começar a contar.

---

# **6. Formação de Conjuntos**

### **6.1. Tipos de conjuntos**
Um conjunto pode ser:

- **Sequência** de cartas consecutivas do mesmo naipe.
- **Grupo** de cartas do mesmo número (naipes quaisquer, repetições permitidas). Os números que podem formar grupo são definidos pelo parâmetro `groupRanks` (base: **qualquer número**, de 4 a A); as opções estão em §14.2. Quando restrito, a restrição vale para todo grupo, inclusive o formado ao pegar o lixo (§5.1); o coringa continua podendo compor um grupo permitido (§6.3).

### **6.2. Regras gerais**
- Conjuntos devem ter **mínimo de 3 cartas**.
- **Nenhum 3** pode compor conjuntos.
- **Ás não é circular** e vale somente como carta alta:
  - Não existe A-2-3.
  - Não existe sequência que passe do Ás para o 2.
  - A sequência mais longa possível é **4-5-6-7-8-9-10-J-Q-K-A**.
- Cartas baixadas **não podem voltar à mão**.

### **6.3. Coringa (2)**
- O **2 é sempre coringa**; nunca é usado como carta natural. Não existe grupo de 2.
- O coringa substitui uma carta de uma sequência ou grupo (na sequência, conforme as situações abaixo).
- **Máximo de 1 coringa por conjunto** *(parâmetro `maxWildsPerMeld`; base: 1; opções 0 ou 1)*. Todo conjunto tem, portanto, pelo menos 2 cartas naturais. Com o parâmetro em **0**, não há coringa no jogo: os 2 saem do baralho (§1).
- **Posição do coringa na sequência:** é definida pelas cartas naturais do conjunto, nunca escolhida pelo jogador. Há três situações:
  - **Travado:** se falta exatamente um valor entre as cartas naturais, o coringa ocupa esse buraco e vale esse número. Ex.: em 5-2-7 o coringa vale 6; só se acrescentam cartas do 4 para baixo ou do 8 para cima.
  - **Solto:** se as cartas naturais não têm buraco, o coringa fica numa ponta **sem valor fixo** e pode servir em qualquer um dos lados. Ex.: em 6-7-2 o jogador pode acrescentar 8 (o coringa continua solto), 5 (continua solto), 5 e 4 (continua solto), apenas 4 (o coringa passa a valer 5 e fica travado) ou apenas 9 (o coringa passa a valer 8 e fica travado). Se a sequência já chega ao Ás (ex.: Q-K-A-2), o coringa só pode estar na ponta de baixo.
  - **Sem posição:** se as cartas naturais já formam a sequência completa 4-5-6-7-8-9-10-J-Q-K-A, o coringa permanece no conjunto sem representar nenhuma carta.
- **Coringa que "corre":** quando é baixada a carta natural do valor em que o coringa está travado, o buraco deixa de existir e o coringa volta a ficar **solto** (ou **sem posição**, se a sequência ficar completa). A carta natural é sempre aceita; o conjunto continua com coringa.
- Um coringa **pode** ser acrescentado a uma **canastra limpa** (respeitando o máximo de 1 coringa), inclusive à sequência completa 4…A; ela passa a ser **suja** (§7.2). Sujar ou não uma canastra limpa (por exemplo, para poder bater) é decisão de estratégia do jogador, não uma restrição da regra.
- No **grupo**, o coringa vale o número do grupo e não tem posição.

### **6.4. Conjuntos na mesa**
- Os conjuntos pertencem ao **lado**. No modo duplas, os parceiros compartilham os conjuntos e podem acrescentar cartas aos jogos um do outro.
- Um lado pode ter **mais de um grupo do mesmo número** na mesa, e pode criar um grupo novo mesmo que as cartas coubessem num grupo já existente. Manter um só grupo por número ou não é decisão de estratégia do jogador (ex.: abrir um segundo grupo para baixar um coringa que sobraria na mão).
- Um lado pode ter **mais de uma sequência do mesmo naipe**, e pode criar uma sequência nova **mesmo que as cartas coubessem numa sequência já existente** (com ou sem coringa, limpa ou suja, canastra ou não), tanto ao baixar da mão quanto ao pegar o lixo (§5.1). Acrescentar à existente ou abrir outra é decisão de estratégia do jogador. *(Decisão de 30/12/2026: a regra anterior proibia a sequência nova que fosse "continuação" de outra do mesmo naipe; ela estava errada e foi retirada.)*

  Exemplos, todos **permitidos** como conjunto novo:
  - 7-8-9♥ com 4-5-6♥ na mesa (o jogador também pode, se preferir, acrescentar as cartas à existente).
  - 8♥-9♥-2 com 4-5-6♥ na mesa.
  - 4-5-6♦ com a canastra 7…K♦ na mesa, limpa ou suja, inclusive com o 6♦ vindo do topo do lixo e o 4♦ e o 5♦ da mão.
  - 6♥'-7♥-8♥ (6 do 2º baralho) com 4-5-6♥ na mesa.
- **Sequências na mesa nunca se unem.** Ao acrescentar cartas, o jogador **indica em qual conjunto** elas entram. Se uma carta servir para mais de um conjunto (ex.: com 4-5-6♥ e 8-9-10♥ na mesa, o 7♥ pode prolongar qualquer um dos dois), o jogador escolhe o conjunto; as duas sequências continuam separadas, mesmo que passem a ficar encostadas.

### **6.5. Três vermelhos**
- **3 vermelho (copas ou ouros)**:
  - É baixado **automaticamente**, sozinho, **sempre na vez do jogador**: no início da vez, se já estava na mão (recebido na distribuição, §3.5, ou vindo do morto indireto, §9.4), ou na hora, durante a vez, se entra na mão pela compra do monte, pelo morto direto (§9.2) ou por reposição.
  - Vale **+100 ou –100 pontos** na mesa, conforme o lado tenha ou não canastra ao fim da partida, e soma ainda **+5** como carta na mesa (§12.1): no total, +105 ou –95.
  - Ao ser baixado, o jogador recebe **uma carta do monte** como reposição. Se a reposição também for 3 vermelho, o processo se repete (**reposição em cadeia**).
  - A troca é **pública**: todos são avisados de quem baixou o 3 vermelho e em que momento (no início da vez, §3.5, ou durante a jogada). A carta de reposição é oculta.
  - Se o monte estiver vazio, a reposição segue §10. Se não houver monte nem morto, o 3 vermelho é baixado **sem reposição**.
  - **Não pode ser descartado.**
- Baixar um 3 vermelho não conta como "baixar conjunto" e não altera as regras de morto e batida.

### **6.6. Três pretos**
- **3 preto (espadas ou paus)**:
  - Não pode ser baixado.
  - Pode ser descartado; se descartado, **trava o lixo** para o próximo jogador (ver §5.3).

### **6.7. Baixada mínima após metade da pontuação** *(parâmetro `openWithMinCardsPastHalfScore`; base: não)*
Regra opcional, **desligada por padrão**. Sugestão de um jogador da comunidade (achado de 18–19/12/2026); quando **ligada**:

**Quando passa a valer:** assim que a **pontuação total do jogo** de um lado (a soma usada em §13, não a de uma só partida) **atingir metade da pontuação-alvo** (`targetScore / 2`, arredondando para cima se for ímpar), esse lado passa a precisar **abrir** cada partida a partir da **próxima**, e em **todas as partidas seguintes até o fim do jogo** — mesmo que a pontuação do lado caia de novo abaixo da metade depois.

**Valor exigido para abrir, por partida:** em cada partida nova, o valor começa em **7** para esse lado. Cada **queimada** (abaixo) soma **+2** ao valor (7 → 9 → 11 → …), valendo já para a próxima tentativa **dentro da mesma partida**. Na partida seguinte, o valor **volta a começar em 7**, mesmo que tenha subido na anterior.

**Abrir:** a soma das cartas de todos os conjuntos novos que o lado baixar na tentativa (um único jogador, numa única jogada dele, antes do descarte) tem que ser **igual ou maior** que o valor exigido no momento. Vale:
- um único conjunto (inclusive já uma canastra); ou
- dois ou mais conjuntos novos, baixados na mesma jogada, cuja soma feche o valor (ex.: com o valor em 7, um grupo/sequência de 3 cartas e outro de 4).

Pra completar o valor, o jogador pode pegar o lixo (§5.1: sempre formando um conjunto novo com o topo e **pelo menos 2 cartas da própria mão**) e usar as **demais cartas do lixo** que vierem pra mão junto com o topo (§5.2) — tanto no mesmo conjunto quanto em conjuntos novos separados, na mesma jogada.

**A exigência só trava a jogada depois que o lado tenta baixar (achado de 19/12/2026):** enquanto o lado não tiver aberto a partida **e não tiver baixado nenhum conjunto novo nesta jogada** (nem direto da mão, nem pegando o lixo), o jogador da vez pode simplesmente **comprar/pegar o lixo sem formar conjunto e descartar normalmente** — sem precisar abrir nem apertar "Queimar jogada", e sem nenhum custo. A exigência (o valor e a partida) continua exatamente igual e passa para a próxima vez: a do parceiro, em duplas, ou a dele mesmo, em individual. Isso vale mesmo que o jogador tivesse, na própria mão, cartas suficientes para abrir — abrir nunca é obrigatório, e agora simplesmente não tentar também não é.

**Queimar a jogada:** a partir do momento em que o lado **já baixou algum conjunto novo** nesta jogada (abaixo do valor exigido — uma tentativa em andamento), o jogador da vez fica preso: não pode descartar (terminar a jogada) sem **completar** o valor exigido **ou** apertar o botão **"Queimar jogada"**, disponível desde esse momento até o descarte. Sem nenhum conjunto novo baixado na jogada, o botão não se aplica (não há nada para desfazer) — ver o parágrafo anterior. "Queimar jogada":
- desfaz qualquer conjunto novo que o jogador tenha baixado nessa tentativa (as cartas voltam);
- devolve ao lixo a carta do topo pega nessa jogada (se houve) e todas as demais cartas do lixo que tiverem ido para a mão do jogador junto com ela (§5.2);
- soma **+2** ao valor exigido do lado **nesta partida**, já valendo na próxima tentativa.

Depois de queimar, a jogada **continua** (não termina): o jogador segue livre para comprar do monte (ou tentar o lixo de novo) e, se juntar o novo valor exigido, ainda pode abrir a partida nessa mesma jogada; senão, descarta normalmente para terminar a vez (agora sem conjunto novo pendente, já que queimar desfez tudo), e a partida segue aberta para a próxima tentativa do lado, na vez seguinte de qualquer um dos parceiros.

**Depois de abrir:** os dois parceiros voltam a baixar e acrescentar normalmente (carta por carta, sem mínimo) pelo **resto daquela partida**. Acrescentar cartas a conjunto do lado (§6.4) não é possível antes de abrir, porque o lado ainda não tem nenhum conjunto próprio na mesa naquela partida.

**Não muda nenhuma outra regra:** batida (§11), morto (§9) e 3 vermelho (§6.5) continuam exatamente iguais, inclusive para um lado que ainda não abriu a partida.

---

# **7. Canastras**

### **7.1. Definição**
- Conjunto com **7 ou mais cartas**, limpa ou suja.

### **7.2. Tipos**
- **Canastra limpa**: sem coringa → **+200 pontos** *(parâmetro `cleanCanastaPoints`; base: 200)*
- **Canastra suja**: com coringa → **+100 pontos** *(parâmetro `dirtyCanastaPoints`; base: 100)*
- **Sem coringas** (§1): não existe canastra suja; toda canastra vale `cleanCanastaPoints` e é chamada apenas de **canastra** (a exigência de canastra limpa para bater, §11.1, não se aplica).

### **7.3. Crescimento**
- Uma canastra pode continuar recebendo cartas naturais.
- Uma canastra limpa pode receber coringa e passa a ser **suja** (ver §6.3).

---

# **8. Descarte**

- Toda jogada termina com **exatamente um descarte**, exceto a batida feita baixando todas as cartas (ver §11).
- Qualquer carta pode ser descartada, **exceto o 3 vermelho**. Coringas e 3 pretos podem ser descartados.
- A carta do topo do lixo que o jogador pegou nesta jogada vai obrigatoriamente para a mesa e, portanto, não pode ser descartada.
- **Ficar sem cartas é restrito:** o jogador só pode ficar com a mão vazia (baixando tudo ou descartando a última carta) se isso resultar em **pegar o morto** (§9) ou em **batida** (§11). Nos demais casos, a jogada é ilegal.
- **Manter cartas para descartar:** quando ficar sem cartas não for permitido, as jogadas de baixar conjuntos, acrescentar cartas e pegar o lixo devem deixar **pelo menos 2 cartas na mão** (uma para descartar e outra que permanece). Ex.: sem morto disponível e sem canastra, um jogador com 3 cartas não pode baixar 2 delas.
- **Última carta sem reposição:** se o jogador ficar com apenas 1 carta porque um 3 vermelho comprado não pôde ser reposto (sem monte e sem morto, §6.5/§10) e não puder bater descartando essa carta, a **partida termina sem vencedor** (§11.2).

---

# **9. Mortos**

### **9.1. Direito ao morto**
- Cada lado pode pegar **no máximo um morto** por partida.
- No modo duplas, o morto é pego pelo **primeiro jogador da dupla** que ficar sem cartas; o parceiro não pega outro.
- Um morto só está **disponível** enquanto não tiver sido pego por nenhum lado nem transformado em monte (§10).

### **9.2. Morto direto**
- Se o jogador **baixar todas as cartas da mão** durante a jogada (antes do descarte), seu lado ainda não tiver morto e houver morto disponível:
  - O jogador pega o morto **imediatamente** e **continua jogando** (volta à etapa 2 de §4.3), podendo baixar cartas e conjuntos antes de descartar.
  - Pode inclusive **bater na mesma jogada**, se cumprir §11.

### **9.3. Morto indireto**
- Se o jogador **descartar a última carta da mão**, seu lado ainda não tiver morto e houver morto disponível:
  - O jogador pega o morto e **joga com ele somente na sua próxima vez**.

### **9.4. 3 vermelhos no morto**
- No **morto direto** (§9.2), os 3 vermelhos que vierem no morto são baixados e repostos automaticamente, na hora (§6.5).
- No **morto indireto** (§9.3), eles ficam na mão e são baixados e repostos no **início da próxima vez** do jogador, como os recebidos na distribuição (§3.5).

### **9.5. Sem morto disponível**
- Se o lado ainda não pegou morto e **não há morto disponível** (os dois foram pegos pelo outro lado ou um deles virou monte, §10), o lado **pode bater sem ter pego o morto**, desde que cumpra o restante de §11.1 (a canastra exigida para bater). Vale nos dois modos (individual e duplas).
- A batida segue a pontuação normal (§12): o lado que bate ganha os **+100 da batida** (§12.1) e, por não ter pego morto, sofre os **–100 de morto não pego** (§12.2); um compensa o outro.
- Sem a canastra exigida para bater, o jogador **não pode ficar sem cartas** (§8), como antes.

---

# **10. Monte Esgotado**

**Morto vira monte assim que o monte acaba** *(com `mortoBecomesStock` = sim)*: o morto não espera a próxima compra.
- Se o monte ficar vazio durante uma jogada (compra da última carta ou reposição de 3 vermelho), o morto disponível vira o novo monte **assim que essa jogada termina**, com o descarte, antes da vez do próximo jogador.
- Se o monte ficar vazio no início da vez (reposição dos 3 vermelhos, §3.5), o morto vira monte **antes da compra** desse jogador.
- Se a partida terminar nessa jogada (batida), nada muda.

Quando for necessário comprar do monte (compra da jogada ou reposição de 3 vermelho) e ele estiver vazio:

1. Se houver **morto disponível**, ele se torna o **novo monte** (se houver dois, apenas um deles; o outro continua disponível como morto) *(parâmetro `mortoBecomesStock`; base: sim)*. Com o parâmetro em **não**, nenhum morto vira monte: segue-se direto o item 2, como se não houvesse morto disponível para isso (os mortos continuam disponíveis para serem pegos, §9).
2. Se não houver morto disponível (ou ele não puder virar monte, item 1):
   - **Reposição de 3 vermelho:** o 3 vermelho fica sem reposição.
   - **Compra da jogada:** o jogador pode pegar o lixo, se for permitido (§5). Caso não possa ou não queira, a **partida termina sem vencedor**.

---

# **11. Batida e Fim da Partida**

### **11.1. Condições para bater**
O jogador bate, encerrando a partida com vitória do seu lado, quando:

1. Seu **lado já pegou o morto** (no modo duplas, vale o morto pego por qualquer um dos parceiros) **ou não há mais morto disponível** (§9.5);
2. Seu **lado tem pelo menos uma canastra** na mesa (limpa ou suja) *(parâmetro `goOutRequiresCleanCanasta`; base: não)*. Com o parâmetro em **sim**, é preciso ter **pelo menos uma canastra limpa**; canastras sujas não permitem bater. Em todo o documento, "a canastra exigida para bater" refere-se a esta condição (inclusive em §8 e §9.5); e
3. O jogador fica **sem cartas na mão**, de uma das formas:
   - **baixando todas as cartas** (sem descarte); ou
   - **descartando a última carta**.

### **11.2. Fim sem vencedor**
A partida termina sem vencedor apenas nos casos de:
- §10: monte esgotado, sem morto disponível e sem possibilidade de pegar o lixo (ou o jogador não quer pegá-lo);
- §8: jogador com apenas 1 carta após 3 vermelho sem reposição, sem poder bater.

### **11.3. Mãos reveladas no fim da partida (opcional)** *(parâmetro `revealHandsOnGoOut`; base: não)*
Regra opcional, para dar transparência ao fim da partida. Com o parâmetro em **sim**:

- Assim que a **partida termina**, com **batida** (§11.1) ou **sem vencedor** (§11.2, ex.: o monte acabou e ninguém bateu), todos os jogadores passam a ver as **cartas que sobraram na mão de cada um dos outros** (adversários e parceiro). A própria mão continua como sempre esteve.
- Vale **só depois do fim da partida**. Durante a partida e na **desistência** (§13.1, que interrompe a partida sem terminá-la) nenhuma mão é revelada. O monte e os mortos nunca são revelados.
- **Integridade:** as mãos dos outros só saem de quem guarda o jogo (o próprio aparelho contra os robôs, o anfitrião no multijogador local, o servidor no online) **na vista enviada depois do fim da partida**; antes dele não chegam a nenhum outro jogador nem aos robôs (§14.5, §16.4, §18.3).
- É só informação de fim de partida: **não muda** nenhuma jogada, a batida nem a pontuação (§12).
- Com o **b4 Placar** (§17.11) no seu jogo, aparece também o **valor de cada mão**, pela tabela do §12.2 (sempre zero ou negativo; quem bateu tem 0).
- O nome do parâmetro no código (`revealHandsOnGoOut`) é da 1ª versão da regra, que revelava só na batida; foi mantido para as regras já salvas nos aparelhos continuarem valendo.
- Com o parâmetro em **não**, nada muda: as mãos dos outros continuam viradas para baixo.

---

# **12. Pontuação da Partida**

Ao final de cada partida (com ou sem vencedor), cada lado soma:

### **12.1. Pontos na mesa**
- **3 vermelho** baixado na mesa: **+100** cada, **se o lado tiver pelo menos uma canastra (limpa ou suja) na mesa** ao fim da partida.
  - Se o lado **não tiver canastra** na mesa, cada 3 vermelho baixado vale **–100** (penalidade).
  - Vale com ou sem vencedor da partida.
- **Canastra limpa**: +200 cada
- **Canastra suja**: +100 cada
- **Batida**: +100 (somente o lado vencedor; não se aplica a partidas sem vencedor)
- **Cartas na mesa**: depois dos pontos especiais acima, **cada carta baixada na mesa** do lado soma o seu valor, com a mesma tabela das cartas na mão (§12.2), porém **positiva**:
  - **3 vermelho**: +5 (além do ±100 acima)
  - **4 a 10**: +8
  - **J, Q, K, A**: +10
  - **Coringa (2)**: +10
  - Não há 3 preto na mesa (nenhum 3 compõe conjuntos, §6.2).
  - Contam todas as cartas de todos os conjuntos do lado (canastras ou não) e os 3 vermelhos baixados, sempre (com ou sem vencedor, com ou sem canastra).
  - Exemplo: canastra limpa 4-5-6-7-8-9-10 de copas = 200 (canastra limpa) + 7 × 8 (cartas) = **256**.
- **Distribuição certeira** (§3.6): **+100** para o lado de quem acertou o palpite da mão, e mais **+100** para o lado de quem acertou o palpite do morto — os dois assentos que palpitam (`dealerSeat` e `mortoDealerSeat`, §3.6) ficam sempre em lados diferentes, então os dois bônus nunca vão para o mesmo lado *(parâmetro `dealGuessBonusEnabled`; base: sim)*.

### **12.2. Penalidades (negativas)**
- **Morto não pego**: –100 para cada lado que terminar a partida sem ter pego um morto — inclusive o lado que bate quando não havia mais morto disponível (§9.5).
- **Cartas na mão**, de todos os jogadores do lado:
  - **3 vermelho**: –5
  - **3 preto**: –5 *(parâmetro `handBlackThreePoints`; base: –5)*
  - **4 a 10**: –8
  - **J, Q, K, A**: –10
  - **Coringa (2)**: –10

### **12.3. Pontuação em duplas**
- Os pontos dos dois parceiros são **somados** no total da dupla.

---

# **13. Condições de Vitória do Jogo**

- Ao final de cada partida, se algum lado tiver pontuação total **maior ou igual (≥)** à pontuação-alvo, o jogo termina.
- Se mais de um lado atingir a pontuação-alvo, vence quem tiver a **maior pontuação**.
- Se houver empate na maior pontuação, joga-se **nova partida** até desempatar.

### **13.1. Desistência**
- Durante o jogo, o jogador humano pode **desistir**, depois de confirmar a decisão (se cancelar, o jogo continua exatamente como estava). A opção não é oferecida na tela de pontuação da partida (§12).
- Ao desistir, o jogo termina imediatamente e o **outro lado** (o jogador virtual ou a dupla adversária) é declarado **vencedor**. A partida em andamento não é pontuada. O jogador **perde a aposta** (§14.6).
- **Jogo em grupo (multijogador, §16):** o parágrafo acima vale só para o jogo contra jogadores virtuais (um humano). Na mesa multijogador de 4 posições, quem desiste **não encerra o jogo**: o assento fica **VAGO**, o jogador perde a aposta e o jogo segue para os demais até a vez desse assento, quando o anfitrião decide como seguir (§16.9). A exceção é o **1×1 entre dois humanos** (§16.3), onde não há robô para assumir: o outro humano é declarado **vencedor**, como acima.

---

# **14. Parâmetros Configuráveis**

Definidos **antes do início do jogo**, na criação da mesa (§14.4); não mudam durante o jogo.

| Parâmetro | Valores | Padrão |
|---|---|---|
| Perfil de regras | um perfil da casa (§14.3) ou personalizado | Clássica |
| Pontuação-alvo | número inteiro positivo | a do perfil (**3.000** nos perfis da casa) |
| Modo | individual / duplas | o último modo escolhido (individual na primeira vez) |
| Dificuldade dos jogadores virtuais | fácil / médio / difícil | médio |
| Aposta da mesa (§14.6) | três valores por dificuldade: Iniciante 50/80/100, Maduro 100/150/200, Sênior 200/300/500 | o 1º valor do nível |

### **14.1. Perfis (apresentação; não alteram nenhuma regra)**

- O **jogador** define o próprio **perfil**, de forma simples: **nome** (até 16 caracteres; vazio = "Você") e **avatar**. O perfil vale para todos os jogos e é lembrado entre eles.
- O avatar do jogador é uma **foto pessoal** escolhida da galeria do aparelho ou, sem foto, um **medalhão com a inicial do nome** e uma **cor** à escolha entre as da paleta do app. A foto é recortada em círculo a partir do centro, reduzida e guardada **só no aparelho**; ela aparece em todos os lugares onde aparece o avatar do jogador. O jogador pode trocar ou remover a foto (volta a valer o medalhão).
- Os **adversários e o parceiro** (jogadores virtuais) **não são configurados pelo jogador**: são os **personagens** de §14.5, sorteados **ao formar a mesa** (§14.4), antes de o jogador escolhê-la, e são exatamente os que jogam ("Continuar" mostra os mesmos personagens).
- O jogador escolhe também a **cor do baralho** (o verso das cartas): **azul** (padrão), **verde** ou **vermelho**. Ela vale em todo o jogo (monte, mãos dos outros jogadores e cartas em voo) e é lembrada entre os jogos.
- Não existem gênero nem profissão nos perfis.
- A imagem e o nome do jogador (ou do personagem) aparecem de forma discreta na mesa e em **toda** comunicação do jogo: avisos, janelas de decisão, tela de pontos e declaração do vencedor.

### **14.2. Parâmetros de regra**

São os únicos pontos das regras que mudam de um perfil para outro. Cada um é citado na seção onde age.

| Parâmetro | Seção | Opções | Base (Clássica) |
|---|---|---|---|
| `groupRanks` — números que podem formar grupo | §6.1 | **qualquer número** (4 a A) / **só A, K, Q, J** / **nenhum** (grupos proibidos) | qualquer número |
| `maxWildsPerMeld` — máximo de coringas por conjunto | §1, §6.3 | 0 (sem coringas: os 2 saem do baralho) / 1 | 1 |
| `cleanCanastaPoints` — canastra limpa | §7.2, §12.1 | inteiro ≥ 0 | 200 |
| `dirtyCanastaPoints` — canastra suja | §7.2, §12.1 | inteiro ≥ 0 | 100 |
| `mortoBecomesStock` — morto vira monte quando o monte acaba | §10 | sim / não | sim |
| `goOutRequiresCleanCanasta` — bater exige canastra limpa | §11.1 | sim / não | não |
| `handBlackThreePoints` — cada 3 preto na mão no fim da partida | §12.2 | inteiro ≤ 0 | –5 |
| `targetScore` — pontuação-alvo | §13, §14 | inteiro > 0 | 3.000 |
| `dealGuessBonusEnabled` — palpite da distribuição certeira | §3.6, §12.1 | sim / não | sim |
| `openWithMinCardsPastHalfScore` — baixada mínima pra abrir a partida após metade da pontuação (7, +2 por queimada) | §6.7 | sim / não | não |
| `discardPickupRequiresSingleOrigin` — pegar o lixo sem misturar mão e mesa | §5.1, §5.4 | sim / não | não |
| `discardPileVisible` — lixo visível por inteiro | §5.7 | sim / não | sim |
| `revealHandsOnGoOut` — mostrar as mãos de todos no fim da partida | §11.3 | sim / não | não |

- Um perfil com valor **fora das faixas** da tabela não pode ser salvo nem usado numa mesa. Qualquer combinação de valores dentro das faixas é válida (ex.: grupos proibidos e 0 coringas = só sequências naturais).
- Todas as demais regras deste documento são **fixas** em qualquer perfil (cartas por mão = 11, cartas por morto = 11, tamanho mínimo de conjunto = 3 e de canastra = 7, demais valores de pontuação etc.). No código, ficam no `RuleSet` com os valores-base e não são expostas ao jogador.

### **14.3. Perfis de regras**

- Um **perfil de regras** tem **identificador, nome, versão e perfil de origem**, e define um valor para cada parâmetro de §14.2.
- **Perfis da casa** (fornecidos pelo app), descritos pelas diferenças em relação à base:

| Parâmetro | Clássica (base) | Tranca Paulista | Super Tranca |
|---|---|---|---|
| `groupRanks` | qualquer número | **só A, K, Q, J** (com ou sem coringa) | **só A, K, Q, J** (com ou sem coringa) |
| `maxWildsPerMeld` | 1 | 1 | 1 |
| `cleanCanastaPoints` / `dirtyCanastaPoints` | 200 / 100 | 200 / 100 | 200 / 100 |
| `mortoBecomesStock` | sim | **não** (monte acaba → §10 item 2: pega o lixo ou a partida termina sem vencedor) | sim |
| `goOutRequiresCleanCanasta` | não | **sim** | **sim** |
| `handBlackThreePoints` | –5 | **–100** | **–50** |
| `targetScore` | 3.000 | 3.000 | 3.000 |
| `dealGuessBonusEnabled` | sim | sim | sim |
| `openWithMinCardsPastHalfScore` | não | não | **sim** |
| `discardPickupRequiresSingleOrigin` | não | não | **sim** |
| `discardPileVisible` | sim | sim | **não** |
| `revealHandsOnGoOut` | não | não | não |

- **Perfis personalizados:** o jogador pode **duplicar** qualquer perfil (da casa ou personalizado), dar um nome e alterar os parâmetros de §14.2. A origem fica registrada, e o app mostra o que difere dela.
- No editor das regras personalizadas, o jogador pode **começar a partir** dos valores de qualquer perfil da casa e ajustá-los (os perfis da casa em si não mudam).
- Alterar um perfil **não afeta** jogos já iniciados: cada jogo guarda uma cópia completa das regras com que começou (§14.4).

### **14.4. Mesa**

- Uma **mesa** reúne o perfil de regras, a pontuação-alvo e o modo (individual ou duplas).
- Antes de entrar numa mesa, o jogador pode **ver as regras** (as diferenças em relação à Clássica). Ao entrar, as regras são aceitas e **não mudam mais** até o fim do jogo; o jogo salvo ("Continuar") retoma com as mesmas regras.
- Uma mesa reúne também a **dificuldade** dos jogadores virtuais e a **aposta** (§14.6).
- **Toda mesa é montada pelo jogador** e funciona como uma mesa multijogador (§16): o jogador que a monta é o **anfitrião** (também chamado **recrutador** quando chama jogadores). Não há mesas abertas pelos jogadores virtuais nem **lista de mesas** de outros anfitriões: ninguém entra numa mesa em formação, só **sendo chamado** (§16.2).
- **Montar a mesa, em duas telas:**
  - **1. Iniciar novo jogo:** o jogador escolhe o **modo** (individual, 2 lugares; duplas, 4 lugares), a **dificuldade dos robôs**, a **aposta** (§14.6), as **regras** (**Clássica**, **Tranca Paulista**, **Super Tranca** ou **Personalizada**), a **pontuação-alvo** (padrão 3.000) e se a mesa **permite ou não os boosters de skill** (§17.9). O resumo das regras **não fica na tela**: um botão discreto **"Ver detalhes da regra"**, dentro do quadro de regras, abre o resumo num modal. Com o **Wi-Fi do jogo** ligado, a tela lista, **só para informar**, os outros jogadores próximos que estão **recrutando** (§16.2): tocar neles não faz nada, só se entra numa mesa sendo chamado. O botão **Selecionar jogadores** leva à tela 2; **Voltar** sai.
  - **2. Seleção de jogadores:** a **mesa de lugares** (individual: 2 lugares, um em cima e outro embaixo; duplas: 4), com o jogador **sempre embaixo** e os demais lugares **VAGO**; abaixo, a lista dos **8 robôs** (§14.5) e o bloco **Multiplayer** (sinal de Wi-Fi). O jogador toca num lugar e depois num robô ou num jogador próximo livre; recruta, move e remove gente (§16.2); **Completar com robôs** sorteia robôs ainda não usados nos lugares VAGO. **Começar Partida** só fica habilitado com **todos os lugares preenchidos** e **nenhum Chamado pendente**; ao tocar, **todos os celulares** mostram a imagem **"Prepare-se! O jogo vai começar!"** por **no mínimo 1,5 s** (§16.15) e então o jogo começa (distribuição das cartas, §3).
  - O **modo** só muda na tela 1 (ele define 2 ou 4 lugares). **Voltar** da tela 2 à tela 1 **encerra o recrutamento** (*decisão provisória*): os convites pendentes são cancelados e os recrutados recebem "Mesa encerrada".
  - A configuração lembrada no aparelho é **modo, dificuldade dos robôs, aposta, regras, pontuação-alvo e boosters de skill**; os **lugares não são lembrados** (sempre VAGO ao abrir a tela 2) e não há robôs gravados.
- **Regras personalizadas do jogador:** cada jogador tem **um** perfil personalizado (origem: Clássica na primeira vez), que é o seu padrão ao escolher "Personalizada". Ele é editado no **Perfil** do jogador ("Meu padrão para regras personalizadas") ou na montagem da mesa: tocar em "Personalizada" sempre abre a tela "Personalizar regra" (mesmo já escolhida); ao salvar, volta-se à montagem da mesa com "Personalizada" escolhida; ao voltar sem salvar, a escolha anterior é mantida. Os parâmetros editáveis são os de §14.2, exceto a pontuação-alvo, escolhida na mesa.


### **14.5. Personagens (jogadores virtuais)**

Os jogadores virtuais são **8 perfis de robô** (4 masculinos e 4 femininos), cada um com **visual**, **estilo de jogo**, **nome** e **bordão** próprios, e **3 níveis**.

| Perfil | Código | Visual | Estilo de jogo |
|---|---|---|---|
| Jovem | `JOVEM` | adolescente, pele azulada, traços robóticos, fone de ouvido e boné | habilidoso e sagaz |
| Sóbrio | `SOBRIO` | adulto maduro (nem jovem nem idoso), mais volumoso, pele azul com detalhes esbranquiçados envelhecidos, adornos dourados, olhos cansados | sóbrio e conservador |
| Alternativo | `ALTERNATIVO` | pele esverdiada, traços arredondados, braços mais longos, colar natural marrom, colete marrom-escuro e chapéu de palha | ousado, procura sentido oculto em cada descarte |
| Atleta | `ATLETA` | adulto musculoso de feições humanizadas, pele laranja, bandana e regata | agressivo: pressiona o adversário |
| Cientista | `CIENTISTA` | jovem adulta esguia, pele violeta, cabelo curto assimétrico, óculos luminosos e jaleco | defensiva: não alimenta o adversário no descarte |
| Colecionadora | `COLECIONADORA` | madura e elegante, pele rubi, coque prateado, brincos, xale e luvas | perfeccionista: guarda o coringa e busca a canastra limpa, sem pressa de bater |
| Roqueira | `ROQUEIRA` | adulta atlética, pele amarela, moicano vermelho, raio no rosto e jaqueta preta | velocista: evita encher a mão, gasta o coringa e bate assim que pode |
| Misteriosa | `MISTERIOSA` | sem idade definida, esguia, pele turquesa, cabelo longo azul, capa com capuz e pingente de lua | dissimulada: baixa pouco e tarde, com descartes difíceis de ler |

- **Nome e bordão:** cada perfil tem **um nome único e fixo**, o mesmo em qualquer nível, e um **bordão** exibido como texto decorativo: **Jovem — Bolt** ("Bora fechar essa mesa!"), **Sóbrio — Domino** ("Cada carta tem seu propósito."), **Atleta — Turbo** ("Agora é pra valer!"), **Alternativo — Zen** ("Calma parceiro! A próxima carta pode mudar tudo!"), **Cientista — Pixel** ("Eu já calculei essa jogada!"), **Colecionadora — Dama** ("Canastra boa é canastra limpa, meu bem."), **Roqueira — Faísca** ("Pisquei, bati!"), **Misteriosa — Luna** ("Você só vê o que eu quero mostrar..."). O modelo de identidade (nome, sobrenome, abreviação, posição) **continua previsto** para os jogadores online futuros, mas **não é sorteado** para os robôs.

- **Níveis:** **Iniciante** (dificuldade Fácil), **Maduro** (Médio) e **Sênior** (Difícil). Todos os personagens de uma mesa têm o nível da **dificuldade dos robôs** escolhida na montagem (§14.4). O nível aparece como insígnia de 1, 2 ou 3 estrelas junto da imagem. A dificuldade também define a taxa de acerto no palpite da distribuição certeira (§3.6).
- **Estilo × nível:** o nível define a força do jogador virtual; o estilo só muda **preferências entre jogadas legais** (por exemplo, quando pegar o lixo ou bater). **Nenhum estilo altera regra**, e o jogador virtual continua vendo apenas a informação visível a um jogador.
- **Sequências encostadas (estratégia, não regra):** quando as cartas cabem numa sequência que o lado já tem, os jogadores virtuais de todos os níveis preferem **acrescentá-las** a abrir outra sequência do mesmo naipe (§6.4). Abrem outra se isso preserva uma canastra limpa ou o coringa da existente, se a sequência nova já nasce canastra, se o acréscimo não é possível ou enquanto o lado ainda precisa abrir a partida (§6.7).
- **Escolha e sorteio ao formar a mesa:** os personagens da mesa têm **perfis diferentes entre si**. Os que o jogador **escolhe** na seleção de jogadores (§14.4) ocupam o lugar escolhido; **Completar com robôs** sorteia, com a semente da mesa, personagens entre os **não usados** para os lugares VAGO. Quem recusa o convite, sai da mesa ou some **deixa o lugar VAGO** (não entra robô sorteado sozinho). O nome do personagem é o do seu perfil (acima), então não há nomes repetidos na mesa; o nome do jogador não influencia o sorteio. O perfil vale durante todo o jogo, e iniciar o jogo **não sorteia de novo**.
- **Como são chamados:** na **comunicação** do jogo (avisos, janelas de decisão, "Vez de", detalhe da última jogada, tela de pontos, declaração do vencedor), pelo **nome** com a **imagem** do personagem. Em todos os modos (individual e duplas) o jogador virtual é chamado **só pelo nome**, **sem** a posição em relação ao jogador (não há mais `(dir)` nem `(esq)`). O jogador é "Você". Na **montagem da mesa**, cada personagem aparece com o retrato e o **nome**. Na **mesa de jogo** (o personagem já está sentado na sua posição), o nome vem **sem** a posição; só o parceiro leva a legenda "Parceiro". No **detalhe da última jogada** (o modal que abre ao tocar no jogador), o personagem aparece **inteiro** (sem recorte em círculo), na mesma imagem de **apresentação** da lista de robôs da seleção de jogadores, com o **bordão** logo abaixo da imagem e, depois, o nome.
- **Imagens:** cada personagem (perfil × nível) tem 4 poses: **apresentação** (painel de seleção de mesas, mostra o perfil), **vencedor**, **perdedor** e **pensador** (pequena, na mesa de jogo). Cada pose tem uma animação curta e cíclica (2 a 4 segundos). Na **mesa de jogo**, o robô aparece por padrão **com as cartas na mão** (uma imagem por perfil, igual em todos os níveis); só **na vez dele** (enquanto ele joga) aparece a pose de **pensador**, sem as cartas.
- **Animação:** cada pose tem um movimento suave e um efeito próprio (brilho, confete, nuvem com chuva, pensamentos), sempre dentro do ciclo de 2 a 4 s.
- **Fim da partida e do jogo:** o anúncio e a tela final mostram os **dois lados completos**: os vencedores na pose de vencedor, com confete (o jogador, com a sua foto ou medalhão), e os perdedores na de perdedor, com a nuvem de chuva, sobre um **degradê vermelho** (vermelho escuro embaixo, totalmente transparente em cima) que **esmaece e reaparece** devagar em ciclo. Na **tela de pontos** o jogador aparece com a sua foto ou medalhão; cada personagem aparece no **rosto** de vencedor se o seu lado lidera o placar acumulado, de perdedor se está atrás, e de pensador se há empate (na tela final, o vencedor do jogo, inclusive por desistência).
- **"Continuar":** o sorteio depende só da semente do jogo, então "Continuar" mostra os mesmos personagens mesmo que o perfil do jogador seja renomeado.
### **14.6. Moedas e apostas**

As moedas são só do jogo contra os jogadores virtuais: **nunca há compra de moedas**; só se ganha jogando e pelo ganho diário. A carteira fica **no aparelho** (não é protegida contra alteração) e é independente de qualquer carteira online futura.

- **Carteira:** saldo inteiro, **nunca negativo**. O saldo inicial é de **1.000 moedas**.
- **Ganho diário:** uma vez por **dia** (data do aparelho), o jogador pode **resgatar 200 moedas**. Os dias sem resgate **não acumulam**. Com o resgate, o saldo nunca fica abaixo de 200. Com o relógio do aparelho atrasado (data anterior ou igual à do último resgate), o resgate não é liberado de novo.
- **Aposta da mesa:** cada mesa tem uma aposta escolhida entre **três valores que dependem da dificuldade dos robôs** (§14.5): **Iniciante (Fácil): 50, 80 ou 100**; **Maduro (Médio): 100, 150 ou 200**; **Sênior (Difícil): 200, 300 ou 500**. Ao trocar a dificuldade, a aposta mantém o **mesmo índice** (o 1º, o 2º ou o 3º valor). Se o valor do novo nível passa do saldo, a aposta vira o **maior valor do nível que o saldo cobre**; se nem o menor é coberto, fica o menor e a mesa fica **bloqueada por saldo insuficiente**. Uma aposta gravada que não existe na tabela do nível (versões anteriores aceitavam 50, 100, 250 e 500) vira o **valor mais próximo da tabela** (empate: o menor). **Todos** os jogadores da mesa (o jogador, o parceiro e os adversários) apostam o valor da mesa; as moedas dos jogadores virtuais não se acabam.
- **Entrar na mesa:** o jogador só entra se o saldo for **maior ou igual** à aposta da mesa; senão a mesa fica **bloqueada** ("saldo insuficiente"). Se o saldo mudou entre a tela da mesa e o início e o débito não passa, o jogo começa **sem aposta** (nada é debitado nem pago). A aposta é **debitada ao começar** o jogo. O jogo salvo ("Continuar") guarda a aposta já debitada, e retomá-lo não debita de novo.
- **Fim do jogo (§13):** os apostadores do lado **perdedor** perdem a aposta (já debitada); o **prêmio** é a soma das apostas dos perdedores, repartido entre os vencedores **na proporção da aposta de cada um**: cada vencedor recebe a **própria aposta** mais **prêmio × (aposta dele ÷ soma das apostas dos vencedores)**. O arredondamento para moedas inteiras é feito pelo **maior resto** (a moeda que sobra vai a quem tem a maior parte fracionária; empate: o primeiro na ordem dos assentos). A soma do que se recebe é sempre igual à soma das apostas.
- **Exemplos** (todos apostam a mesma quantia A): no **individual**, o vencedor recebe **2A** (a sua e a do outro); em **duplas**, cada vencedor recebe **2A** (a sua mais metade das duas apostas perdidas). Com apostas diferentes (uso futuro), 2 vencedores com 100 e 300 e 2 perdedores com 200 e 200: prêmio 400; o de 100 recebe 100 + 100 = 200 e o de 300 recebe 300 + 300 = 600.
- **Desistência (§13.1):** o jogador **perde a aposta**; nada é creditado.
- **Mesa multijogador (§16):** valem as regras acima, com as diferenças de §16.13 (aposta de cada humano retida no próprio celular, herança da aposta e prêmio **dividido por assento vencedor**, com a parte de robô ou de assento VAGO perdida). O saldo de cada humano é **local e não verificável** (risco de adulteração aceito por ora).
- **Resultado em moedas:** o jogador vê, no fim do jogo, quanto ganhou ou perdeu (recebido menos a aposta), e as estatísticas mostram a soma desse resultado. O saldo e essa soma pertencem à **carteira**: zerar as estatísticas (contagem de jogos) não os altera. Se o aplicativo for fechado entre o débito da aposta e o primeiro salvamento do jogo, a aposta se perde (nunca se ganha sem apostar).

---

# **15. Resumo do Fluxo de Jogo**

Este resumo **não acrescenta regras**: ele organiza as seções anteriores, que prevalecem em caso de dúvida. O fluxo é apresentado em três níveis: o jogo (várias partidas), a partida (várias jogadas) e a jogada de um jogador.

### **15.1. Jogo**

```mermaid
flowchart TD
    A["Início do jogo: modo e pontuação-alvo (§14)"] --> B["Sorteia o primeiro jogador (§4.1)"]
    B --> C["Partida (§15.2)"]
    C --> D["Pontua a partida e soma aos totais de cada lado (§12)"]
    D --> E{"Algum lado tem total maior ou igual à pontuação-alvo? (§13)"}
    E -->|Não| F["Próxima partida, iniciada pelo jogador seguinte ao que iniciou a anterior (§4.1)"]
    C -.->|"Desistência do jogador humano, confirmada (§13.1)"| I["Fim do jogo: vence o outro lado; a partida em andamento não é pontuada"]
    E -->|Sim| G{"Há um único lado com a maior pontuação? (§13)"}
    G -->|Sim| H["Fim do jogo: vence esse lado"]
    G -->|Não, há empate| F
    F --> C
```

### **15.2. Partida**

```mermaid
flowchart TD
    A0["Cada humano escolhe os boosters da partida, sem ver as cartas (§17.3)"] --> A
    A["Embaralha e distribui: 11 cartas por jogador, 2 mortos de 11 cartas, o restante no monte; lixo vazio; 3 vermelhos ficam na mão (§1, §3)"] --> C["Jogada do jogador da vez (§15.3), começando pelo primeiro jogador"]
    C --> D{"A partida terminou? (§11)"}
    D -->|"Sim: batida ou fim sem vencedor"| E["Fim da partida"]
    D -->|Não| F["Próximo jogador, no sentido anti-horário (§4.2)"]
    F --> C
```

### **15.3. Jogada**

```mermaid
flowchart TD
    A0["Início da vez: 3 vermelhos da mão são baixados e repostos automaticamente (§3.5, §6.5)"] --> A["Início da jogada"]
    A --> B{"Pegar o lixo? O lixo pode ser pego (§5) e o jogador quer"}
    B -->|Sim| C["Leva o topo à mesa e recebe as demais cartas do lixo (§5.1, §5.2)"]
    B -->|Não| D{"O monte tem cartas?"}
    D -->|Sim| E["Compra uma carta do monte (§4.3)"]
    D -->|Não| F{"Há morto disponível? (§10)"}
    F -->|Sim| G["Um morto vira o novo monte (§10)"]
    G --> E
    F -->|Não| Z1["Fim da partida sem vencedor (§10, §11.2)"]
    E --> H{"Ficou com 1 carta porque um 3 vermelho comprado não pôde ser reposto, e não pode bater? (§8)"}
    H -->|Sim| Z1
    H -->|Não| J["Baixa conjuntos e acrescenta cartas aos conjuntos do lado, em qualquer ordem e quantidade (§4.3, §6, §7)"]
    C --> J
    J --> K{"Ficou sem cartas antes de descartar?"}
    K -->|Não| L["Descarta uma carta (§8)"]
    K -->|Sim| M{"O lado ainda não pegou o morto e há morto disponível? (§9.5)"}
    M -->|Sim| N["Pega o morto direto e continua jogando (§9.2)"]
    N --> J
    M -->|Não| Z2["Batida: fim da partida com vitória do lado (§11.1)"]
    L --> O{"Ficou sem cartas?"}
    O -->|Não| P["Fim da jogada"]
    O -->|Sim| Q{"O lado ainda não pegou o morto e há morto disponível? (§9.5)"}
    Q -->|Sim| R["Pega o morto indireto, para jogar com ele na próxima vez (§9.3)"]
    R --> P
    Q -->|Não| Z2
```

### **15.4. Observações**
- **Ficar sem cartas** só é permitido quando leva a pegar o morto ou a bater (§8), e bater exige também que o lado tenha pelo menos uma canastra (§11.1). Sem morto disponível, o lado que ainda não pegou morto pode bater assim mesmo (§9.5). Como o motor só oferece jogadas válidas, os fluxogramas não mostram caminhos ilegais.
- **3 vermelhos** que entram na mão por qualquer via (compra, morto ou reposição) são baixados e repostos automaticamente, inclusive em cadeia (§6.5, §9.4); não são uma ação do jogador.
- **Duplas:** os parceiros compartilham os conjuntos e o morto do lado (§6.4, §9.1); o morto pego por um deles vale para a batida do outro (§11.1).

---

# **16. Multijogador Local**

**Sem internet**: até 4 pessoas, cada uma no seu celular, na mesma mesa. **Toda mesa** é montada como mesa multijogador (§14.4); com o **Wi-Fi do jogo** desligado, ou sem jogadores próximos, ela é jogada só com robôs no próprio aparelho, sem usar a rede. As regras de jogo (§1 a §13) valem sem alteração; esta seção trata só de quem joga onde, do que cada celular vê e do que acontece quando alguém cai ou sai.

### **16.1. Papéis**
- **Anfitrião:** o celular que cria e sustenta a mesa. É a **autoridade**: só ele roda o jogo e conhece **todas** as cartas. Valida cada jogada com as jogadas legais (§4.3), aplica e transmite o resultado. O anfitrião também joga.
- **Convidado:** o celular que entra numa mesa. Envia **apenas a jogada pretendida** e pedidos de sala (nome, sair, desistir); nunca valida regra por conta própria. Jogada ilegal, fora da vez, duplicada ou de assento alheio é **recusada com o motivo**, sem alterar o jogo.
- **Robô:** todo assento sem humano é de um jogador virtual (§14.5). Os personagens (escolhidos ou sorteados, §14.5) e a dificuldade são definidos pelo **anfitrião** na montagem; nada é sorteado de novo ao iniciar.
- **Sucessores:** o 1º e o 2º convidados humanos na ordem de entrada **e** com a comunicação disponível; ver §16.10.
- **Aparelhos e versões:** só participam aparelhos com o serviço de comunicação por proximidade do Google (Google Play Services). Versões diferentes do jogo **não jogam juntas**, e o app diz isso com clareza ("O anfitrião está com outra versão do jogo (anfitrião: versão N; você: versão M). Atualizem todos os celulares para a mesma versão e criem uma mesa nova.").

### **16.2. Mesa multijogador**
- **Jogadores próximos:** o aparelho com o **Wi-Fi do jogo** ligado (no Perfil, na tela *Iniciar novo jogo* ou na *Seleção de jogadores*) e fora de um jogo anuncia a sua **presença** (nome) e procura a dos outros. A presença diz também o **estado** do jogador: **livre** (na tela *Iniciar novo jogo*, podendo ser chamado) ou **recrutando** (na *Seleção de jogadores*). A tela *Iniciar novo jogo* lista os jogadores **recrutando** (sem o próprio; só informativo); a *Seleção de jogadores* lista os jogadores **livres** com Wi-Fi ligado. Quem está em outra tela (Início, Perfil...) anuncia a presença mas **não aparece** nas listas e não pode ser chamado. A lista fica **sempre atualizada**: quem **desliga o Wi-Fi do jogo** anuncia por um instante que está **saindo** (§16.15) antes de parar, e quem vê esse aviso o tira da lista **na hora**; quem some sem avisar (fora do alcance, aparelho desligado) sai da lista depois de **duas verificações seguidas** sem ser revisto (§16.15), e quem continua visível não pisca. A **foto** do jogador próximo (pequena e comprimida, a mesma de §14.1) vem **pela conexão de espera** (abaixo), uma vez por conexão, e fica **só em memória** enquanto o Wi-Fi do jogo está ligado (nunca em disco); sem foto, ou antes de ela chegar, aparece a inicial; com **"Ver fotos nas mesas compartilhadas"** desligada, aparece a inicial. O recrutador lista o jogador livre **assim que a conexão de espera dele chega**, sem esperar a própria busca achá-lo (a busca continua valendo para quem não conectou); quando a conexão cai e a busca não o vê, ele sai da lista. **A conexão de espera abre cedo (29/12/2026):** dois jogadores que se veem se conectam **já na tela *Iniciar novo jogo***, antes de alguém recrutar, e a conexão **continua a mesma** quando um deles passa à *Seleção de jogadores* ou volta dela. Enquanto a conexão com um jogador livre não abriu, a lista do recrutador mostra **"Conectando..."** embaixo do nome; ele já pode ser chamado, e o convite sai **assim que a conexão abrir**.
- **Dados da mesa:** o recrutador define na tela *Iniciar novo jogo* (§14.4) o **modo**, o **perfil de regras** (§14.3), a **pontuação-alvo**, a **aposta** (§14.6), a **dificuldade dos robôs** e a permissão dos **boosters de skill** (§17.9); na *Seleção de jogadores*, o personagem (§14.5) de cada lugar de robô. Esses dados vão ao chamado **no convite** (o modal mostra aposta, tipo, posição e título da regra) e, depois que ele aceita, ficam **sincronizados ao vivo** na tela dele, **só para leitura**; aceitar o convite é aceitar as regras (§14.4). Não mudam depois que o jogo começa. O **nome da mesa** é o do anfitrião ("Mesa de <nome>").
- **Lugares:** a mesa de **duplas** tem **4 lugares** (duas duplas, "Dupla 1" e "Dupla 2", parceiros em posições opostas, §1.1); a **individual**, **2 lugares**, um em frente ao outro (§16.3). O recrutador ocupa sempre o lugar de **baixo** (o lugar 1, §4.1) e **não se move**; o lugar da frente é o do **parceiro**. Na seleção cada lugar está **VAGO**, ocupado por um **robô**, por um **Chamado** (convite sem resposta) ou por um **Recrutado** (aceitou); ao começar, **todos** estão preenchidos (humano ou robô). Humanos podem ser **parceiros, adversários ou ambos**, conforme o lugar.
- **Recrutamento (chamar):** o recrutador (anfitrião com a *Seleção de jogadores* aberta e o Wi-Fi do jogo ligado) toca num lugar VAGO e, depois, num jogador próximo **livre**.
  - **Chamado:** o jogador fica **esmaecido na lista com o selo "Chamado"** e o lugar na mesa ganha o avatar dele com o mesmo selo; tocar nele não faz mais nada. O **convite** chega **na hora** (cerca de 1 s) ao chamado, em qualquer tela fora de um jogo.
  - **Convite (modal):** "<recrutador> está te recrutando", a **aposta**, o **tipo** (individual ou duplas), se os **boosters de skill** são **permitidos ou não** na mesa (§17.9), a **posição** (**Parceiro** se o lugar é o da frente do recrutador; senão **Adversário**; no individual, **Adversário**) e o **título da regra** (Clássica, Tranca Paulista, Super Tranca ou Personalizada); botões **Detalhes da regra** (abre o resumo num modal), **Recusar** e **Aceitar**. **O chamado tem 25 s para responder** (§16.15), contados no relógio do próprio aparelho a partir da chegada do convite; a tela mostra a contagem. **Sem resposta no prazo vale como recusa** (motivo "não respondeu a tempo"): o modal fecha, o recrutador é avisado, o lugar volta a VAGO e o jogador pode ser chamado de novo. **O aceite nunca é automático.** O recrutador vê o Chamado com o mesmo prazo. Saldo menor que a aposta: **recusa automática** com o motivo "saldo insuficiente" (§14.6). Se o recrutador mover o chamado para outro lugar, a posição do convite acompanha.
  - **Recusar:** o modal fecha, o recrutador é **avisado** (com o motivo), o lugar volta a **VAGO**, o avatar perde o selo e pode ser chamado de novo (por qualquer recrutador).
  - **Aceitar:** o modal fecha, o recrutador é avisado, o selo vira **"Recrutado"** e o avatar perde o esmaecimento. O recrutado vai para a **tela do recrutado**: o que o recrutador definiu (modo, dificuldade, aposta, regras, pontuação-alvo) e a **mesa com os lugares**, sincronizados ao vivo, **só para leitura**, **sem** a lista de jogadores próximos e com o botão **Sair da mesa** (o lugar volta a VAGO e o recrutador é avisado). O recrutado vê a mesa **com ele embaixo** (*decisão provisória*). Quem estava em *Personalizar regra* ao aceitar volta à tela anterior sem salvar.
  - Um jogador só pode estar chamado ou recrutado por **um** recrutador: a partir do convite ele aparece para os **outros** recrutadores como **"Recrutado"** (não selecionável); ao recusar, sair ou ser removido, volta a aparecer livre.
  - **Só o recrutador move gente:** **arrastar** o avatar de um lugar para outro (**ocupado → troca**; **VAGO → move**); ele **não move a si mesmo**; pode mover também um **Chamado**. Tocar num lugar preenchido (que não seja o dele) oferece **Remover**: um **robô** volta à lista; um **Chamado** tem o convite cancelado (some sem aviso); um **Recrutado** recebe "<recrutador> tirou você da mesa" e fica livre.
  - **Completar com robôs:** atalho que sorteia, com a semente da mesa, robôs **ainda não usados** nos lugares VAGO (§14.5).
  - **Começar Partida:** habilitado com todos os lugares preenchidos e **nenhum Chamado**. Ao tocar, os recrutados recebem o início e **todos** mostram "Prepare-se! O jogo vai começar!" por **no mínimo 1,5 s**; nesse tempo os recrutados entram na mesa do jogo (pela conexão de mesa, §16.5) e a imagem fica até o jogo começar. **Ordem do início (§16.15):** o anfitrião publica o **anúncio da mesa do jogo ANTES** de mandar o início aos recrutados e o mantém no ar enquanto algum recrutado não confirmou; parar ou reanunciar a **presença** nunca apaga nem substitui o anúncio da mesa (a mesa tem prioridade). O recrutado procura a mesa por até **30 s**, repetindo a busca (dentro do orçamento de buscas) e a conexão com espera crescente; ao entrar, envia **Pronto** ao anfitrião. Recrutado que **não confirma Pronto em 30 s** (§16.15) vira **robô sorteado** (§14.5) e o recrutador é avisado; o recrutado, por sua vez, vê *Mesa encerrada* com o texto da causa e volta ao Início: *Mesa não encontrada por perto.* (não viu o anúncio da mesa em 30 s), *Não foi possível conectar à mesa.* (viu a mesa, mas a conexão falhou em todas as tentativas), *A mesa não respondeu a tempo.* (conectou, mas o anfitrião não respondeu) ou *O lugar passou para um robô porque você não chegou a tempo.* (o anfitrião já tinha dado o lugar a um robô). O "Prepare-se!" do recrutador só termina quando todos confirmaram ou viraram robô.
  - **O recrutador não "sai" antes do início (§16.15):** entre montar o plano e enviar o início, o recrutador **não** manda aviso de saída, nem encerra, nem fecha as conexões dos recrutados (para eles isso seria "o recrutador saiu"): ordem plano, mesa no ar, início pelas conexões vivas (esperando a confirmação até 2 s), e só então fecha as conexões. Quem estava só em espera (sem ser recrutado) recebe o aviso de saída junto com o início. O recrutado ignora o aviso de saída do próprio recrutador enquanto está na mesa dele, e, se a conexão cair, mantém a busca viva por **8 s** e entra assim que vir a mesa com a sua chave de convite (também numa última olhada ao fim dos 8 s).
  - **Lista que não fica velha (§16.2, §16.15):** quando o recrutador fecha a mesa de lugares (volta à tela 1, cancela ou sai), ele manda o **estado novo** (ou o aviso de saída, se saiu) também às conexões de espera abertas e quem recebe o tira da lista de recrutadores na hora, sem esperar o anúncio. Se o pedido de conexão a um jogador próximo falhar com "endpoint desconhecido" (o anúncio antigo morreu quando ele reanunciou), o aparelho **esquece só aquele endpoint**, não insiste nele e dispara **uma** busca extra dentro do orçamento de buscas; o jogador reaparece com o anúncio novo.
  - **Entrar na mesa sem mexer no anúncio (§16.15):** o recrutado que recebe o início **para o anúncio de presença sem anunciar "saindo"** (o aviso já foi por mensagem) e **antes** de procurar a mesa; o primeiro pedido de conexão espera 0,25 s depois da última mudança de anúncio. A troca de anúncio no meio do pedido de conexão fazia a primeira tentativa falhar com erro de rádio.
  - **Recrutador que começa a partida (§16.15):** também **para o anúncio de presença sem anunciar "saindo"**: o anúncio da mesa vem em seguida no lugar dele (o "saindo" atrasava o início em cerca de 2,4 s). Quem não foi recrutado o tira da lista pelo aviso por mensagem ou quando a presença deixa de ser vista.
  - **Entrada que cai antes da resposta (§16.15):** se a conexão do recrutado com a mesa cai antes de o anfitrião responder, ele procura a mesa e conecta de novo (até **3** vezes) antes de ver *Mesa encerrada*. A conexão do recrutamento **nunca** é aproveitada para a mesa: ela está sendo encerrada, e a entrada espera isso terminar.
  - **Rádio sem travar o início (§16.15):** as conexões usam o Nearby **sem troca de banda** (nada de subir para Wi-Fi Direct ou hotspot: as mensagens são pequenas), porque a troca deixava o serviço ocupado por dezenas de segundos. Toda chamada ao Nearby tem prazo: **5 s** para iniciar o anúncio e aceitar conexão, **8 s** para iniciar a busca e **20 s** para pedir conexão (o pedido demora quando o serviço está ocupado e ainda assim costuma completar); estourado, vira falha e é tentada de novo, sem prender o resto. Conexão que já completou no serviço ("já conectado") vale como sucesso. O anúncio e a busca têm travas separadas, e nada do início espera a desconexão das conexões de espera nem o aviso de "saindo": o recrutado procura a mesa no mesmo instante em que recebe o início.
  - O recrutador **volta à tela 1**, **sai** da seleção ou **desliga o Wi-Fi do jogo**: os chamados têm o convite cancelado e os recrutados recebem **"Mesa encerrada"** e ficam livres.
  - Quem está **num jogo** não anuncia presença e não pode ser chamado.
  - **Sincronização** (detalhes e máquina de estados em `docs/recrutamento.md`): quem está **livre** na tela 1 com o Wi-Fi ligado se liga aos outros livres (até 3) e aos recrutadores que vê (conexões de **espera**; até 6 por aparelho), e cada mudança de estado (livre, recrutando, recrutado por quem) vai também por essas conexões; **chamar um jogador nunca troca o anúncio**; quem recebe um convite já estando chamado ou recrutado por outro recusa sozinho (motivo "já foi chamado por outro jogador"); o convite, o cancelamento, a resposta, os lugares, a saída, a remoção e o início vão por **mensagens** nessa conexão (o convite aparece em cerca de 1 s depois do toque); o anúncio só serve para o chamado achar o recrutador e para os outros recrutadores verem "Recrutado". Os lugares chegam **completos e numerados** (a versão mais nova vence), **0,3 s** depois da última mudança; o convite, a resposta e a remoção **não esperam**. Sumir da busca por um instante **não** cancela convite nem tira ninguém da mesa. Se a conexão de um **Recrutado** cair, ele fica na mesa por até **8 s** tentando voltar (os lugares são reenviados inteiros); passado o prazo, o lugar volta a **VAGO** e ambos são avisados. Um **Chamado** sem conexão que some da busca por **10 s** tem o lugar devolvido a **VAGO** ("fora do alcance").
- **Nome e foto dos jogadores:** o nome do jogador é o do perfil (§14.1); nome em branco vira **"Jogador N"** (N = número do jogador na mesa). A **foto do perfil** (§14.1) vai aos outros aparelhos da mesa, **pequena e comprimida**, uma única vez por jogador (na conexão de espera e, no jogo, na entrada, e de novo a quem reingressa ou entra no meio); jogador sem foto aparece com o medalhão com a inicial. A foto recebida **só fica na memória** do aparelho enquanto ele está na mesa (nunca é gravada em disco) e é descartada ao sair; ela não vai no anúncio. Cada jogador escolhe no Perfil se **vê** as fotos dos outros (opção **"Ver fotos nas mesas compartilhadas"**, ligada por padrão); desligada, os outros humanos aparecem com o medalhão com a inicial. A **cor do baralho não trafega**: cada um vê o baralho na própria cor. Nomes repetidos entre humanos são permitidos. O nome pode ser mudado **também durante o jogo** (todos veem). Depois que o jogo começa, **ninguém troca de assento** (só a entrada no meio do jogo, §16.7, e a substituição, §16.8, mudam quem ocupa um assento).
- **Mesa só com robôs:** com o Wi-Fi do jogo desligado, ou sem ninguém chamado, a *Seleção de jogadores* é a mesma tela, sem rede: o jogador escolhe robôs (ou **Completar com robôs**), toca em **Começar Partida**, vê o "Prepare-se!" e o jogo começa no próprio aparelho.
- **Saldo:** cada humano só entra se o saldo for maior ou igual à aposta (§14.6); caso contrário o convite é recusado automaticamente com o motivo "saldo insuficiente". Toda recusa informa o **motivo** aos dois lados ("recusou o convite", "saldo insuficiente", "fora do alcance"; no pedido de entrada do meio do jogo, §16.7, também "o anfitrião recusou" e "mesa cheia").

### **16.3. Mesa reduzida (1×1)**
- A mesa **individual** (2 lugares, um **em frente** ao outro, §1.1: um em cima e o outro embaixo na *Seleção de jogadores*) é escolhida no **modo** da tela *Iniciar novo jogo* (§14.4). Com **1 recrutado** humano, é um **1×1 entre dois humanos**; **anfitrião sozinho** (ou sem ninguém recrutado): o adversário é um robô.
- O modo não muda depois da montagem. Numa mesa individual com dois humanos ninguém mais entra. **Desistência no 1×1** entre humanos: §13.1 (o outro vence). **Queda de conexão** no 1×1: §16.8.
- A mesa reduzida segue as regras do modo **individual** (§1.1, §14.4, §14.6).

### **16.4. Informação visível e oculta**
- **Cada celular recebe tudo o que é visível na mesa daquele assento:** a **própria mão**, o tamanho das mãos dos outros, o **lixo inteiro**, os jogos baixados dos dois lados, os 3 vermelhos, a **última jogada de cada jogador**, o placar, de quem é a vez e a situação dos mortos (pego ou não).
- **Mãos reveladas no fim da partida (§11.3):** com a regra ligada, a vista enviada **depois do fim da partida** (com ou sem batida) traz também as mãos dos outros assentos. Só nesse caso e só a partir desse momento.
- **Nunca** vai a um convidado (fora o caso acima): a **mão dos outros**, as **cartas do monte**, as **cartas dos mortos**, a **semente** do sorteio nem o estado completo do jogo. O que vai nas mensagens segue exatamente a vista de um jogador (§14.5: a mesma informação que um robô recebe).
- **Única exceção:** o **1º e o 2º sucessores** (§16.10) recebem, e mantêm **atualizado o tempo todo**, o estado completo do jogo (inclusive mãos, monte, mortos e a semente), para assumir se o anfitrião cair ou desistir. Os demais convidados **nunca** recebem isso. Salvaguardas: o estado do sucessor vive **só em memória** (nunca em disco, registro ou tela), o app **nunca o exibe**, e ele é **descartado** quando o jogador deixa de ser sucessor ou o jogo termina.
- O **token** de cada jogador (§16.5) só é conhecido pelo dono, pelo anfitrião e pelos sucessores.
- **Endurecimento futuro (fora do escopo):** o estado do sucessor poderia ir **cifrado**, com a chave liberada só na passagem do cargo. Registrado como ideia, no mesmo espírito do risco das moedas.
- **Risco aceito (convite):** a presença de quem chama leva as **chaves de presença** dos jogadores chamados que ainda não se ligaram a ele (reserva do convite), e o anúncio da mesa, no início do jogo, as dos recrutados que ainda não entraram (§16.2); outro aparelho com o app poderia usar uma delas e ocupar o lugar do chamado, que veria "fora do alcance". Os lugares sincronizados com os chamados e recrutados levam **só a chave do próprio destinatário** (a dos outros sai, e fica só o nome). A chave do anúncio da mesa em andamento (`invited`) segue exposta enquanto algum recrutado não entrou. Não expõe cartas, semente nem tokens. Endurecimento futuro, como acima.

### **16.5. Identidade e reconexão**
- Cada jogador recebe um **token** ao entrar. O token identifica o jogador (não o aparelho nem a conexão) e dá o direito de **reingressar no mesmo assento**.
- **Todos** conhecem a identificação (id, nome e ordem de entrada) de todos os demais; o token não faz parte dela.
- **Reingresso:** com o token certo, o jogador volta ao assento enquanto este **não foi substituído nem ocupado**. Token desconhecido ou de outro assento é recusado.
- **Sessão duplicada:** se o token certo chega por uma conexão nova enquanto o dono ainda aparece conectado, **a conexão nova assume** e a antiga recebe só um aviso de encerramento (para não tentar voltar nem assumir como sucessor), é fechada e não recebe mais nenhuma mensagem (nem o estado completo, se ele for sucessor, que ela descarta). A mesa fica anunciada durante todo o jogo (§16.7), então a conexão nova sempre a encontra. A nova recebe a vista atual e o jogo segue, mesmo que seja a vez dele.
- **Reconexão do convidado:** quem cai tenta voltar sozinho, **sem limite de tentativas enquanto a mesa existir**: quem decide o que fazer com o assento é o anfitrião, pela pausa (§16.8). As tentativas são espaçadas (§16.15), para poupar bateria. A mesa **ausente da busca** pelo tempo de §16.15 é dada como encerrada. Vale **desde que o token existe** (a partir do *Welcome*, §16.2) — inclusive a queda **na sala, antes do início** (entre entrar na mesa e o anfitrião terminar "Começar Partida"): não é só uma reconexão de partida em andamento.
- **Quem cai durante a pausa de outro assento** recebe, ao voltar, a pausa atual. Há **uma decisão por vez**: a do assento da vez.
- **Fim de partida perdido:** se o jogador ainda não recebeu o pacote de fim da última partida (§16.11), ele é reenviado no reingresso, antes da vista atual; o jogador percorre as telas de resultado normalmente.
- **Eventos simultâneos:** quem chega primeiro fica com o assento, o dono pelo token ou o candidato aprovado (§16.7). Se o dono volta antes, a vaga fecha e os pedidos para ela são recusados com **"A vaga foi preenchida."**; se o candidato é aprovado antes, o token do antigo dono deixa de valer.
- Cada mensagem tem **número de sequência**: mensagem duplicada ou atrasada é descartada e a perdida é reenviada, sem alterar o jogo.

### **16.6. Ritmo e animações**
- Cada jogada processada pelo anfitrião é enviada às telas, que apenas a **processam**. O jogo só **pára** quando precisa da decisão de um humano.
- **Cada aparelho** executa a própria animação, na velocidade escolhida pelo seu jogador; **não há sincronização** de animação entre aparelhos. A vez de um humano só é **entregue a ele** depois de a animação do seu aparelho terminar.
- **Sem limite de tempo** por jogada.
- A mesa mostra o **indicador de vez** também para humanos remotos (nome e medalhão com a inicial).

### **16.7. Entrada no meio do jogo**
- Uma pessoa pode **ocupar o lugar de um robô** ou de quem saiu, desde que o **anfitrião permita** (ele aprova cada pedido). Quem entra herda o assento **exatamente como está** (mão, jogos e vez) e já entra jogando, como num jogo pausado que acaba de abrir.
- **Boosters:** quem entra herda também os **boosters do assento** na partida em curso, sem descontar do seu inventário (§17.4).
- **Aposta:** quem ocupa o lugar de **quem saiu** herda a aposta já retida, e **nada é debitado de novo**. Quem ocupa o lugar de um **robô** debita a aposta normalmente (§14.6) e a aposta virtual do robô deixa de existir; para isso o saldo deve ser maior ou igual à aposta.
- A mesa fica **anunciada durante todo o jogo**, para que quem tem token sempre consiga voltar (§16.5), mesmo sem a mesa na lista. Ninguém escolhe uma mesa em andamento numa lista: a tela *Iniciar novo jogo* não lista mesas ("só se entra sendo chamado", §14.4). A única porta de entrada é a **chamada** abaixo.
- **Chamar um jogador (a porta de entrada, decidido em 2026-10-27):** com um assento **ocupável** (o da vez de quem caiu, depois de "Recrutar outro jogador" de §16.8, ou um assento de robô que o anfitrião liberou), o anfitrião vê os **jogadores livres por perto** (os que estão na tela *Iniciar novo jogo*, §16.2) e **chama** um deles, como no recrutamento. **Chamar é a aprovação do anfitrião**: não há segunda aprovação.
  - O chamado recebe o modal *Convite* (§16.2), agora de uma **partida em andamento**: anfitrião, **o que vai debitar** (a aposta cheia no lugar de um robô, §16.13; **nada** no lugar de quem saiu, que herda a aposta retida), tipo, posição, regras e **25 s** para responder. **Aceitar** leva o chamado direto ao assento, já jogando (sem "Prepare-se!"); nunca é automático.
  - **Uma chamada por assento** de cada vez (no máximo 3 chamadas ao mesmo tempo, o limite do anúncio). Enquanto espera, o anfitrião vê "Aguardando <nome>" e pode **cancelar** a chamada. Recusa, falta de resposta no prazo, saldo menor que o débito ou fora do alcance só **limpam a chamada**: o assento continua aberto, o anfitrião é avisado do motivo (§16.2) e pode chamar outro, pôr um robô ou aguardar.
  - A chamada **cai sozinha** se o assento deixa de estar ocupável: o dono volta pelo token (§16.5), o anfitrião põe um robô (§16.8, opção 2) ou o assento é ocupado. O chamado vê **"A vaga foi preenchida."**.
  - **Anfitrião cai com chamada pendente:** a chamada **não** passa ao sucessor (§16.10), como os pedidos de entrada; o sucessor chama de novo.
  - A mensagem de **pedido de entrada** sem chamada (um aparelho que se conecta sozinho à mesa em andamento) continua existindo na rede, mas nenhuma tela a oferece.
- **Pedido durante a pausa:** enquanto o anfitrião decide a pausa (§16.8), um pedido de entrada para o **assento da vez** é aceito e aparece junto das três ações; **aprovar** = abrir a vaga e aprovar.
- **Assento de robô que substituiu um humano** (§16.8 opção 2, §16.9): quem entra nele **herda a aposta retida** do humano que saiu, sem novo débito. Só o assento de **robô de origem** debita (§16.13).
- **Mesa reduzida com robô** (§16.3, anfitrião sozinho): o anfitrião pode liberar o assento do robô; quem entra faz da mesa um **1×1 entre humanos**.
- **Anfitrião cai com pedido pendente:** as vagas abertas e a escolha já feita na pausa passam ao novo anfitrião (§16.10), e o candidato **refaz o pedido sozinho** ao novo anfitrião (o pedido em si não trafega no estado do sucessor: ele precisa da conexão do candidato).
- Durante o jogo, quem entra **só pode ocupar o assento que o anfitrião abriu** para recrutamento (nunca escolhe outro).
- **Wi-Fi ligado no meio de um jogo só com robôs:** o jogo não muda; o jogador **vira anfitrião** da mesa e pode liberar assentos de robô para entrada, como acima. A partir desse momento o jogo passa a seguir §16.12: o **jogo salvo** ("Continuar") é **apagado** e deixa de ser gravado (o jogo continua normalmente; se o aplicativo fechar, ele não volta).
- **Wi-Fi desligado no meio de um jogo com humanos** (só o anfitrião, depois de confirmar): o anfitrião se desconecta e **todos os humanos remotos são substituídos por robôs** (como na opção 2 de §16.8, com as mesmas regras de aposta); o jogo segue no aparelho dele. Se a mesa só tem robôs, o Wi-Fi desliga sem pergunta e o jogo continua normalmente. **Convidado:** desligar o Wi-Fi do jogo vale como **desistência** (§16.9) e passa pela mesma confirmação ("Desistir da mesa?"); cancelar mantém o Wi-Fi ligado e o jogo.

### **16.8. Queda de conexão**
- O jogo **pausa quando chega a vez de quem caiu**: a mesa espera o **mesmo jogador**, e os demais são informados. O anfitrião escolhe entre três ações, e **todos são avisados** de cada ação dele:
  1. **Aguardar o reingresso:** a tela de espera fecha quando o jogador reconecta e o jogo segue. Se ele **desistir**, o anfitrião é avisado e a opção 3 é ativada na hora; **aguardar continua disponível** (quem desistiu pode voltar pelo token, §16.9).
  2. **Substituir por um robô:** efeito **imediato**, enviado a todos; a jogada continua. O robô é **sempre um personagem que não está na mesa** (da lista completa de personagens, §14.5), no nível da mesa; todos veem qual personagem assumiu.
  3. **Recrutar outro jogador:** o assento fica **aberto** e o anfitrião **chama** um jogador livre por perto (§16.7); o jogo fica **pausado para todos**, que são informados das ações do anfitrião; o anfitrião vê **"aguardando recrutamento"** e ainda pode **substituir por robô**. Quem entra (o chamado que aceita, §16.7) ocupa **exatamente o assento da vez** e já entra jogando; quem caiu **perde a aposta**, que fica com quem entrou (herança).
- O jogador que caiu pode **reingressar** (§16.5) enquanto o assento não for substituído nem ocupado.
- Se quem caiu é o **anfitrião**: §16.10. No **1×1** entre humanos valem as mesmas três ações; o robô da opção 2 passa a ser o adversário.
- **Aposta de quem foi substituído por robô** (opção 2): **perde a aposta**, que fica retida no assento (no robô), como na desistência (§16.9). Se o jogador reingressar **antes** da substituição, nada se perde.

### **16.9. Desistência**
- **Voluntária** (tecla Voltar do Android, ou bandeira e confirmação): é o **mesmo mecanismo** da desistência contra robôs (§13.1: confirmação, derrota e aposta perdida para quem desistiu, §14.6), com uma diferença: o convidado **envia ao anfitrião uma mensagem de desistência**. O anfitrião aceita essa mensagem **a qualquer momento** (na vez de qualquer jogador, inclusive na de quem desiste, e entre partidas). A desistência encerra **só para quem desistiu** e ele **perde a aposta**, que fica **retida no assento** (§16.13).
- **Assento VAGO (mesa de 4 posições):** o assento de quem desistiu **não** passa na hora a um robô: o medalhão dele aparece como **"VAGO"** na mesa de todos e o jogo **segue normalmente** até chegar a **vez desse assento**. Nesse ponto o jogo pausa e o anfitrião escolhe, como na queda de conexão (§16.8): **aguardar** o jogador reingressar (token, §16.5), **substituir por um robô** (primeiro personagem não usado) ou **abrir a vaga** para outro convidado (recrutamento, §16.7: quem entra herda a aposta retida). Se a desistência chega **na vez** do próprio assento, a escolha abre na hora. Isso vale para **toda mesa de 4 posições**, qualquer que seja o número de convidados. Quem desistiu e **volta pelo token** (o anfitrião aguardou) **recupera a aposta** e joga normalmente.
- **Sair** durante o jogo vale como **desistência** (a mesma mensagem e o mesmo efeito).
- **Voltar à mesa:** quem desistiu pode voltar pelo token ("Voltar à mesa") enquanto o assento não for substituído nem ocupado (o anfitrião aguardou ou ainda não decidiu); recupera a aposta e joga normalmente.
- **Prêmio do assento desistente:** se o lado desse assento vencer, a **parte dele se perde** (§16.13): não vai a ninguém, nem ao parceiro nem ao anfitrião. Se ele voltou pelo token antes do fim, recebe normalmente.
- **Anfitrião que desiste** (mesa de 4) **passa o cargo** (§16.10) a outro **humano** (nunca a robô); a desistência dele vira a de um jogador comum e o assento dele fica **VAGO**. Se não há humano conectado para receber o cargo (ou ele é o último humano que não desistiu), é a **desistência do lado dele** (§13.1): o jogo termina, o outro lado vence e o anfitrião perde a aposta. Quem estava fora (desconectado) do lado vencedor recebe o resultado e o prêmio ao voltar pelo token (§16.11).
- **No 1×1 entre dois humanos** (mesa reduzida, §16.3): se **qualquer um** dos dois desistir (inclusive o anfitrião), o **outro vence imediatamente** (§13.1) e leva a aposta.

### **16.10. Anfitrião e sucessão**
- **Sucessores:** o **1º e o 2º** seguem a **ordem de entrada** e a **disponibilidade de comunicação** (quem está conectado e respondendo). Eles recebem o estado completo (§16.4) para poder assumir.
- **Confirmação de jogada:** o anfitrião só considera uma jogada **confirmada** depois que o **1º sucessor confirmou o recebimento** da atualização, para uma queda abrupta não perder jogadas. Se o 1º sucessor não confirma dentro de um **tempo limite** (§16.15), ele é marcado como indisponível e o **2º** passa a 1º; quem foi marcado indisponível volta a contar ao reingressar ou ao confirmar o estado mais recente. Sem sucessor disponível, o jogo **segue** e o anfitrião é avisado de que uma queda dele encerrará a mesa.
- **Anfitrião cai ou desiste:** deixa de ser anfitrião. O **1º sucessor humano disponível assume sozinho** (ou o humano que o anfitrião que desiste escolher); **nunca um robô**. O escolhido é **avisado**. Ao assumir, o sucessor inicia o jogo a partir do estado recebido, **avisa a todos**, os convidados reconectam à mesa pelo token e o jogo **continua**. Se não houver humano para assumir, o **jogo termina** e a mesa fecha.
- **Evidência de queda:** perder a **própria** conexão não basta. O sucessor só assume se a mesa **sumiu da busca**: o 1º depois de ficar sem vê-la pelo tempo de §16.15, o 2º depois do dobro (assim o 2º assume se o 1º também caiu; se o anúncio do 1º aparecer antes, o 2º reingressa nele). Enquanto vê a mesa, ele só tenta reingressar.
- **Anfitrião provisório:** quem assume por queda começa **provisório**: anuncia a mesa e recebe os reingressos, mas **não retoma o jogo** até ser **confirmado**, o que acontece quando outro jogador reingressa nele pelo token (prova de que também perdeu o anfitrião) ou, se não há outro humano que possa confirmar, depois do tempo de §16.15. Se há outros humanos e nenhum reingressa nele, depois do tempo de §16.15 o provisório vê a opção **"Assumir mesmo assim"**: ao usá-la, ele passa a confirmado e retoma o jogo (*provisório, revisar com produto*). Se o anfitrião original **reaparece** enquanto o outro é provisório (só o sucessor tinha perdido a conexão), o provisório **volta a ser convidado** e reingressa pelo token no original: não há mesa nem aposta duplicada, porque o provisório não jogou nem pagou nada. Depois de confirmado, ele é o anfitrião: se o original reaparecer, é o original que deixa o cargo e volta como jogador comum (abaixo). Quem procura a mesa prefere, nesta ordem: o anfitrião confirmado mais recente, o original e o provisório (o 1º antes do 2º).
- **Passagem do cargo:** o anfitrião que sai só fecha depois que o escolhido **confirma** o recebimento do estado; sem confirmação no tempo de §16.15, o cargo passa ao próximo disponível (sucessores, depois ordem de entrada), e quem não confirmou descarta o estado (se não for sucessor). Se ninguém confirma: com desistência, vale a desistência do lado (§16.9); sem desistência, ele continua anfitrião. Na passagem, quem era sucessor e não é o novo anfitrião **descarta** o estado completo.
- **Herança da sala:** o novo anfitrião herda as vagas abertas e a escolha já feita na pausa (§16.7, §16.8).
- O antigo anfitrião, se voltar, **reingressa como jogador comum** (token).

### **16.11. Próxima partida**
- Ao fim de cada partida (§12), o anfitrião faz a pontuação e envia a **cada convidado** um **pacote completo** com o fim da partida (pontos de §12 por lado, totais) e, se o jogo terminou (§13), o fim do jogo (vencedor). O pacote só tem informação visível (§16.4): nada de mãos alheias, monte, mortos ou semente.
- **Boosters:** ao receber o início da **1ª partida** (ou ao entrar num assento que ainda não escolheu), cada humano passa pelo **seletor de boosters** (§17.3) antes de ver a distribuição; a escolha vale até o fim do jogo; o anfitrião registra a escolha de cada assento e, na vez de quem ainda não escolheu, espera até o prazo de §16.15.
- **Cada aparelho conduz sozinho** a sua sequência de telas de resultado (anúncio, pontos, fim de jogo), no seu tempo.
- O **anfitrião** segue para a próxima partida (§4.1) quando **ele mesmo** avança nas suas telas: distribui e envia as informações de início a todos. O convidado recebe isso **a qualquer momento** e **guarda** até o seu jogador avançar nas telas de resultado.
- O jogo **nunca espera** os convidados avançarem telas: só pára para aguardar a jogada do jogador da vez (§16.6).
- **Fora no fim do jogo:** quem estava desconectado quando o jogo terminou pode voltar pelo token **só para receber** o fim do jogo e o prêmio (sem jogar), e o resultado conta nas estatísticas (§16.14). A mesa fica anunciada (fora da lista) enquanto o anfitrião a mantiver aberta e alguém ainda não recebeu. Depois do fim, o anfitrião mantém a mesa aberta até **todos os humanos receberem** ou até o tempo de §16.15, o que vier primeiro; então a mesa fecha: deixa de ser anunciada e recusa reingressos, mas quem está conectado não é desligado e segue nas suas telas de resultado (*provisório, revisar com produto*). Quem desistiu e não voltou não recebe nada (perdeu a aposta, §16.9).

### **16.12. Salvamento e "Continuar"**
- O **anfitrião não retoma como anfitrião**: ao desconectar ou desistir ele deixa de ser anfitrião. "Continuar" (início) pode aparecer para quem era anfitrião, mas ele volta à mesa como **jogador comum**, reingressando com o token.
- O aparelho de um **jogador comum** guarda **só a sessão** (mesa, assento, token e nome), **nunca o jogo**. O aparelho que é **anfitrião ou sucessor** **não grava** o estado completo em disco para retomada.
- A sessão multijogador e o jogo salvo contra robôs (§14) ficam em **espaços separados** e coexistem; "Continuar" mostra o que existir.
- **O que a sessão guarda:** o identificador da mesa, o assento, o token, o nome do jogador, o nome do anfitrião (só para exibir) e se o jogador era o anfitrião (que volta como jogador comum). Grava-se quando o jogador entra na mesa (e a cada vez que o token ou o assento mudam). **Apaga-se** quando o jogo termina e o resultado é entregue (§16.11), quando o jogador desiste e não volta, quando a mesa é encerrada, quando a vaga foi preenchida (token recusado), quando ele sai da mesa pelo botão e **12 h** depois de gravada (a mesa já não existe).
- **Continuar a sessão:** o jogador procura a mesa por até **30 s** (com o Wi-Fi do jogo ligado, com confirmação se estiver desligado) e reingressa com o token (§16.5). Mesa não encontrada não apaga a sessão; token recusado ("A vaga foi preenchida.") e mesa encerrada, sim.

### **16.13. Moedas e apostas na mesa multijogador**
- A aposta vale **em grupo**: cada humano aposta o valor da mesa, **debitado no próprio celular** ao começar; os robôs também apostam (virtualmente). O fim do jogo é calculado pelo anfitrião e enviado a cada humano.
- **Prêmio:** o prêmio da mesa (a soma das apostas de todos os assentos) é **dividido igualmente entre os assentos vencedores**. Cada **humano vencedor** recebe a parte do seu assento. A parte de um assento com **robô** (de origem ou substituto) **se perde**: não vai a ninguém, nem ao anfitrião. A parte de um assento **VAGO** ou de quem desistiu, no lado vencedor, também se perde (quem voltou pelo token antes do fim recebe normalmente). Ex.: anfitrião vencedor com robô parceiro recebe **só a sua parte** (2A em duplas). No **1×1** o vencedor leva o prêmio inteiro (2A).
- **Herança** (§16.7): quem entra no lugar de quem saiu assume a aposta retida, sem novo débito, **inclusive** no lugar de um robô que substituiu um humano; só no lugar de um robô **de origem** debita.
- O saldo é **local e não verificável**; o código de apostas de grupo é isolado para endurecer depois.

### **16.14. Estatísticas**
- Os jogos multijogador contam nas estatísticas e no resultado em moedas de **cada** jogador, como os demais, marcados como multijogador.

### **16.15. Tempos da comunicação**
| O quê | Tempo |
|---|---|
| Convite sem resposta vale como recusa (§16.2) | 25 s no relógio de quem recebe; o recrutador espera mais 2 s de folga da rede |
| Chamada no meio do jogo sem resposta (§16.7) | os mesmos 25 s no relógio do chamado, contados da chegada do convite; o anfitrião espera 25 s + 2 s depois de o chamado conectar, e dá a chamada por perdida se ele não conectar em 30 s (a busca da mesa em andamento, como em §16.2) |
| Percepção das mudanças dos outros nas telas *Iniciar novo jogo* e *Seleção de jogadores* — modo ativo (§16.2) | aviso explícito (Wi-Fi desligado, saída): cerca de 1 s; conexão aberta que cai: cerca de 4 s (mensagem de teste a cada 400 ms; a conexão só é dada como caída depois de 4 s sem receber **nenhum** byte, para o atraso do rádio não derrubar conexão viva; o aviso explícito é o caminho rápido); convite que perde a conexão fica na tela por 1,5 s à espera de ela voltar; jogador novo: em até cerca de 8 s (a busca recomeça a cada 7,5 s) ou antes com a **atualização imediata** (botão ou puxar para atualizar: até 2 recomeços rápidos, 2,5 s depois um do outro, dentro do orçamento abaixo; toques repetidos durante a rajada são ignorados); queda silenciosa sem conexão: até cerca de 16 s no modo ativo (sai quem não reaparece em dois recomeços seguidos). **Orçamento de buscas:** o Android limita os inícios de varredura por app (cerca de 5 a cada 30 s; acima disso a varredura volta vazia sem aviso), então a busca recomeça **no máximo 4 vezes por janela de 30 s e nunca em menos de 2,5 s**; recomeço pulado ou que falhou **nunca** conta como "perda" de ninguém |
| Jogador próximo que reanuncia a presença (parou e voltou) continua na lista dos outros (§16.2) | 3 s de folga depois do aviso de perda do Nearby (1 s no modo ativo) |
| Tentativas de conexão de espera ao recrutador (§16.2) | 0,3 s, 1 s, 2 s, 4 s e, daí em diante, a cada 8 s, enquanto o outro estiver recrutando ou livre. Entre dois livres, quem tem a **menor chave** de presença conecta; entre um livre e um recrutador, o **livre**. O outro lado só tenta se a conexão não veio em **10 s**. Tentativa num anúncio que já foi substituído por um novo é largada na hora |
| Lugares do recrutador enviados a chamados e recrutados (§16.2) | 0,3 s depois da última mudança (convite, resposta e remoção não esperam) |
| Reingresso do recrutado que perdeu a conexão (§16.2) | 8 s |
| Chamado sem conexão que sumiu da busca tem o lugar devolvido a VAGO (§16.2) | 10 s |
| Aviso de "saindo" ao desligar o Wi-Fi do jogo, antes de parar de anunciar (§16.2) | por mensagem nas conexões abertas (espera até 0,5 s pelas confirmações) e pelo anúncio por 0,5 s |
| Jogador próximo que sumiu sem avisar sai da lista dos outros, fora das duas telas — modo econômico (§16.2) | até cerca de 31 s (a busca recomeça a cada 15 s; sai quem não reaparece 3 s depois de dois recomeços seguidos) |
| Chamada ao Nearby (§16.15) | iniciar anúncio e aceitar conexão 5 s; iniciar busca 8 s; pedir conexão 6,5 s só com Bluetooth de baixa energia (estourado, o pedido é cancelado e o próximo pode usar qualquer meio, com 20 s) e, pedida, 10 s pela resposta (o pedido em andamento só adia o recomeço da busca por 8 s); estourado, vira falha e é tentada de novo |
| Recrutado procura a mesa do jogo depois de receber o início (§16.2) | até 30 s, repetindo busca e conexão com espera crescente (1 s, 2 s, 3 s...) |
| Recrutado que não confirma Pronto na mesa do jogo depois de Começar Partida (§16.2) | 30 s; depois, vira robô sorteado e é avisado |
| Conexão que não recebe a resposta do anfitrião ao entrar na mesa (§16.2) | 20 s; depois, falha *A mesa não respondeu a tempo.* |
| "Prepare-se! O jogo vai começar!" depois de Começar Partida (§14.4, §16.2) | no mínimo 1,5 s em todos os celulares; fica na tela até o jogo começar (até 30 s esperando os recrutados confirmarem Pronto) |
| Confirmação do 1º sucessor (§16.10) | 3 s; sem ela, o sucessor é marcado indisponível |
| Confirmação do escolhido na passagem do cargo (§16.10) | 3 s por candidato |
| Mesa sumida da busca para o 1º sucessor assumir (§16.10) | 3 s (o 2º: 6 s) |
| Anfitrião provisório sem outro humano que possa confirmar (§16.10) | 15 s |
| Anfitrião provisório com outros humanos, sem reingresso, até oferecer "Assumir mesmo assim" (§16.10) | 30 s (*provisório, revisar com produto*) |
| Mesa aberta depois do fim do jogo para entregar o resultado a quem estava fora (§16.11) | até todos receberem ou 5 min (*provisório, revisar com produto*) |
| Reconexão do convidado (§16.5) | 1 s, dobrando até 15 s; depois, a cada 15 s |
| Mesa ausente da busca até ser dada como encerrada (§16.5) | 60 s seguidos |
| Reenvio de mensagem sem confirmação (§16.5) | 1 s, até 5 vezes |
| Confirmação de recebimento sem outra mensagem a enviar | 200 ms |
| Mensagem de teste da qualidade da conexão (convidado sem enviar nada) | a cada 5 s |
| Seletor de boosters no início do jogo (§17.3) | 30 s no relógio de quem escolhe; sem confirmar, vale o que está selecionado; o jogo só espera na vez dele |

- **Qualidade da conexão (sinal na tela do convidado):** medida no convidado pelo tempo entre enviar uma mensagem ao anfitrião e receber a confirmação (média móvel), sem tráfego extra frequente: só quando o convidado passou **5 s** sem enviar nada, ele manda uma mensagem curta de teste. **3 barras** (boa): média até **500 ms** e nenhum reenvio recente; **2 barras** (média): média até **1.500 ms** e até **2** reenvios recentes; **1 barra** (ruim): acima disso, ou reconectando. É só informação na tela; não muda o jogo.

---

# **17. Boosters**

Boosters são itens do **inventário** do jogador que ele escolhe usar **no início do jogo** (valem em todas as partidas dele). Valem só para o jogo contra os jogadores virtuais e a mesa multijogador local; o inventário fica **no aparelho** (adulterável, risco aceito por ora, como a carteira de §14.6). Os robôs **não** usam boosters. Plano (arquivado, executado): `docs/archive/plano-boosters.md`.

### **17.1. Inventário e catálogo**
- O inventário guarda a **quantidade** de cada item. As **moedas** (§14.6) são um item do inventário, mas o saldo continua na carteira e é o **único** item que muda de dono entre jogos (ganha-se ao vencer, perde-se ao perder) e o que se gasta na **loja** (§17.10). Os boosters nunca são ganhos nem perdidos por resultado de jogo; entram no inventário pelo valor inicial, pelo presente diário (§17.5) e pela compra (§17.10).
- O **catálogo** é uma lista de boosters com: identificação, nome, resumo, **custo por uso** (padrão **1**), **quantidade inicial** e **faixa de quantidade do sorteio** (§17.5). Fica num arquivo JSON local, pensado para virar banco com sincronização on-line depois.
- Quem ainda não tem inventário recebe a **quantidade inicial** de cada booster.

- Todo booster tem um **tipo** (campo do catálogo): **Booster de Skill**, que aumenta a **percepção do jogador sobre uma jogada**, ou **Booster de Interação**, que permite **interagir com os outros jogadores**. Os boosters de skill podem ser **proibidos na mesa** (§17.9); os de interação, não.

| Id | Nome | Tipo | Resumo | Qtd. inicial | Sorteio |
|---|---|---|---|---|---|
| b1 | Green-LED | Skill | Mostra um ponto verde nas cartas que pode baixar | 5 | 1 a 3 |
| b2 | Yellow-LED | Skill | Mostra um ponto amarelo nas cartas que se encaixam no jogo do adversário | 5 | 1 a 3 |
| b3 | Reações | Interação | Permite expressar até 3 reações durante a partida | 5 | 2 a 7 |
| b4 | Placar | Skill | Mostra os pontos da mesa de cada lado e o valor de cada conjunto | 5 | 1 a 3 |

### **17.2. Escolha no inventário**
- No Inventário (3.18) o jogador marca **até 3 boosters locais distintos** para a próxima partida contra os robôs ou no multijogador local; **moedas não podem** ser marcadas. A marcação é gravada **no aparelho** e **vale também para as próximas partidas** até ser mudada; booster com quantidade **0** não pode ser marcado e, se estava marcado, sai da marcação. O mesmo Inventário tem, de forma **independente** e com o mesmo limite de 3, a marcação dos boosters **online**, guardada na conta (§18.5).

### **17.3. Escolha no início do jogo**
- **No início do jogo** (antes da 1ª partida; *mudança de 30/10/2026: antes era a cada partida*), cada jogador **humano** vê o **seletor de boosters** **sem ver a distribuição das cartas**: a mesa só mostra as cartas (mão, jogos e descartes já feitos) depois que ele confirma.
- O seletor começa **preenchido com a marcação do inventário** (§17.2), sem os de quantidade 0. O jogador pode trocar, tirar ou deixar como está. Booster de quantidade **0** aparece esmaecido e **não pode ser escolhido**.
- **Seguir** confirma: debita **o custo de cada booster escolhido** (padrão 1) do inventário e registra a escolha **no aparelho e no anfitrião** (§17.4). Se o débito não passar (a quantidade acabou), o booster fica de fora.
- **Prazo de 30 s** a partir de quando o seletor aparece. Sem confirmar, vale **o que estiver selecionado na tela** (como se tivesse tocado em Seguir); sem nenhum selecionado, a partida começa **sem boosters**.
- O jogo **não espera** quem ainda não escolheu: os demais começam. Ao chegar a **vez** de quem ainda não escolheu, o jogo **espera**, como parte da jogada dele, no máximo até o fim dos 30 s. Depois de confirmar, o jogador vê as **animações de distribuição e os descartes já feitos** (§16.6).
- Os boosters escolhidos valem **em todas as partidas do jogo**, até ele acabar, e são **debitados uma vez só** (no Seguir do início do jogo); as partidas seguintes **não** têm seletor nem nova cobrança. **Desistir** (§13.1) ou cair da mesa não devolve o que foi debitado.
- Jogo salvo ("Continuar", §14): guarda **por assento** os boosters da partida em andamento (já debitados) e as **reações já usadas** (§17.4, §17.8); retomar **não debita de novo** e devolve os boosters e os usos de reação como estavam. Salvo antes de confirmar o seletor, o seletor volta a aparecer ao retomar.
- **Alterar no meio do jogo** (11/12/2026): depois da escolha inicial, o jogador pode reabrir o seletor **a qualquer momento**, pela ficha "Seus boosters" (tocar na fileira de boosters da mesa, botão **Alterar boosters**) — sem prazo, o jogo não espera por ele. Pode trocar, tirar e recolocar livremente; um booster só é **debitado uma vez por jogo**: tirar e recolocar o **mesmo** booster, na mesma partida ou numa partida seguinte **do mesmo jogo**, não desconta de novo do inventário (o que já foi pago uma vez nesse jogo fica disponível para reequipar de graça até o jogo acabar, mesmo que o inventário mostre quantidade 0 desse booster). Essa troca **não** muda a partida em que o seletor foi confirmado nem **reinicia os usos de reação já gastos** (§17.8) — só a lista de boosters do assento muda. Sem booster nenhum escolhido, a ficha mostra um aviso de que não há boosters nesta partida (em vez de nada), e o botão de Alterar continua ali.

### **17.4. Boosters e assentos (multijogador)**
- O booster fica **no assento**, não no jogador: o jogador põe o booster na **posição da mesa**, e o que vale é o estado do assento (boosters escolhidos, **usos de reação que sobraram** e se o seletor foi confirmado). Esse estado vive **onde a mesa é guardada**: no jogo salvo, para o "Continuar" (§14), e no **anfitrião**, que conhece o de **todos** os assentos humanos (§16.12), para que outro jogador possa assumir o assento.
- Quem **sai** do assento (§16.8, §16.9) leva o que sobrou do inventário, mas **não** os boosters já debitados da partida; quem **entra** depois (§16.7) **herda o estado do assento** nessa partida (os mesmos boosters e os **usos de reação que sobraram**) **sem descontar do seu inventário**. Se o assento ainda não tinha confirmado o seletor, o novo ocupante o faz.
- **Na mesa multijogador** (protocolo 18): cada humano vê o seletor no **início do jogo** (ou ao ocupar um assento que ainda não escolheu), **cada um no seu tempo** (não ao mesmo tempo). O convidado debita do **próprio** inventário ao tocar Seguir e **registra a escolha no anfitrião** (partida + boosters); o anfitrião a guarda no assento e devolve o estado do assento ao jogador. Enquanto o jogador não confirma, **o aparelho dele não mostra a distribuição**: as vistas que chegam esperam na fila e, depois do Seguir, ele vê a distribuição e as jogadas dos outros já feitas. Os demais jogadores jogam normalmente; ao chegar a vez de quem ainda não escolheu, o jogo espera como parte da jogada dele (no máximo o prazo de §16.15).
- Um **assento de robô** que herdou o lugar de um humano **guarda os boosters** e as reações que sobraram; quem entrar depois nesse assento os herda (§16.7). O anfitrião cai com o estado: o sucessor o recebe (§16.10).
- Nas partidas seguintes, o assento continua com os mesmos boosters (§17.3); só os usos de reação recomeçam (§17.8).

### **17.5. Presente diário**
- Na **primeira abertura do dia** (data do aparelho), **só na tela inicial**, o jogador pode receber **um booster de presente**, com a mensagem "Você recebeu um presente", o ícone, o nome e a quantidade.
- Há um **sorteio por dia**, com **chance de 3 em 5** (60 %). Ganhando, sorteia-se **um booster** entre os que o jogador tem **menos de 10**, com o mesmo peso, e a **quantidade** dentro da faixa do catálogo (§17.1), **limitada de modo que o total não passe de 10**. Quem já tem **10 ou mais** de todos não recebe nada. Moedas **não** entram no sorteio.
- O dia é marcado **mesmo sem prêmio** (um sorteio por dia). Com o relógio do aparelho atrasado (data anterior ou igual à do último sorteio), não há novo sorteio.

### **17.6. b1 Green-LED**
- Na **vez** do jogador, as cartas da mão que **participam de alguma jogada** (baixar, acrescentar ou pegar o lixo, a partir de `legalActions`, sem o descarte) ganham um **ponto verde no canto superior direito**. Com cartas selecionadas, as que **completam jogada junto com a seleção** ganham o destaque forte e as demais ficam esmaecidas. **Sem o b1 na partida, nada disso aparece**: só a seleção (carta levantada) é mostrada.
- Pelo mesmo motivo, cada **conjunto já baixado na mesa do próprio lado** que aceitaria o topo do lixo agora (um plano de acrescentar a ele em `legalActions`, com ou sem cartas da mão junto) também ganha um **ponto verde**, no **canto superior esquerdo** (ou direito, se o valor do conjunto do b4, §17.11, não estiver ali). Ao contrário do primeiro ponto deste parágrafo, este **não muda com a seleção atual**: fica aceso enquanto o plano existir em `legalActions`, selecionada alguma carta ou não. As cartas da mão que entram num desses planos já ganham o próprio ponto verde pela regra acima, sem precisar de nada a mais aqui.

### **17.7. b2 Yellow-LED**
- Na vez do jogador, **depois de comprar ou pegar o lixo** (§4.3, etapa 2: baixar ou descartar), cada carta da mão que **poderia ser acrescentada a um conjunto da mesa do adversário** (pelas regras de §6.2, §6.3 e §7.3, como se fosse a vez do adversário) ganha um **círculo amarelo do mesmo tamanho do ponto verde**, no **canto superior direito**, e, se a carta também tiver o ponto verde (§17.6), o amarelo fica **à esquerda dele**, sem sobrepô-lo. Em duplas valem os conjuntos dos **dois adversários**.
- A carta **pulsa** se acrescentá-la **fecharia uma canastra** do adversário (o conjunto passaria de 6 para **7 cartas**, §7.1).
- Só usa informação **visível** da mesa (§16.4); nunca a mão dos outros. Não é uma jogada e **não** muda `legalActions`.

### **17.8. b3 Reações**
- Com o b3 no jogo, **cada partida** dá **3 reações** (no total, de qualquer tipo; os usos recomeçam a cada partida). *(provisório, revisar com produto)* As reações são: **Aplausos**, **Amei**, **Pensativo**, **Nervoso** e **Frango**.
- O jogador abre o menu e escolhe uma; ela **aparece para toda a mesa** por alguns segundos junto do assento de quem a enviou (*tempo provisório, revisar com produto*) e **gasta 1** das 3. Sem usos restantes, o botão fica esmaecido. As reações valem a **qualquer momento** da partida (não só na vez) e não alteram o jogo.
- No multijogador a reação viaja pelo anfitrião a todos os humanos (§16.4: não revela nada oculto); o anfitrião valida (b3 no assento, usos restantes e partida certa) e a repassa a todos, inclusive a quem a enviou. A reação aparece em **tamanho médio no meio da tela**, com um **zoom** que **sai da pílula de quem a enviou** (a própria, da mão) até o centro, com o **nome do dono** embaixo e o **avatar** dele no **canto esquerdo da imagem**, logo acima do nome; a imagem final tem **1,5 vez** o tamanho de antes; um **véu leve** escurece a mesa para focar o olhar, **em todos os celulares** da mesa; depois **fica transparente rapidamente e some** (*tamanho e tempos provisórios, revisar com produto*); sem animações, só aparece e some.
- **Sons:** três reações têm som próprio, tocado **em todos os celulares** da mesa junto com a animação (inclusive no de quem enviou): **Aplausos** toca palmas, **Amei** toca beijos e **Frango** toca uma galinha (arquivos `docs/assets/boosters/sound-booster3-claps.mp3`, `-kiss.mp3` e `-chicken.mp3`). **Pensativo** e **Nervoso** não têm som. Os sons respeitam a chave de som do Perfil.

### **17.9. Boosters de skill na mesa**
- Ao **iniciar uma nova mesa** (§14.4, tela *Iniciar novo jogo*), o jogador escolhe se a mesa **permite** ou **não permite** os **boosters de skill** (§17.1). O padrão é **permitir** e a escolha é lembrada com as demais opções da mesa. Vale para o jogo **todo** e **não muda** depois que o jogo começa, como as regras (§14.4); o jogo salvo ("Continuar") e o jogo que passa a ser hospedado (§16.7) mantêm a escolha.
- Com os boosters de skill **não permitidos**: no seletor (§17.3) eles aparecem **esmaecidos**, com um aviso de que a mesa não os permite, e **não podem ser escolhidos** nem são debitados; a marcação do inventário (§17.2) não muda, só não vale nessa mesa. O anfitrião **recusa** a escolha de um booster de skill nessa mesa (como recusa um id fora do catálogo, §17.4). Os **boosters de interação** (b3) continuam permitidos; b1, b2 e b4 são de skill.
- Quem é **recrutado** (§16.2) é informado no **convite** se os boosters de skill são **permitidos ou não** na mesa, antes de aceitar; aceitar o convite é aceitar essa regra, como as demais (§14.4). A informação aparece também na *Mesa do recrutado* e no convite de partida em andamento (§16.7).

### **17.10. Loja**
- A **loja** troca **moedas** (§14.6) por **boosters**. O acesso é pelo botão **Comprar +** da tela do inventário, sobre o booster escolhido. Vale só no aparelho, como o inventário e a carteira.
- As ofertas são fixas por ora (a quantidade e o valor são o **total do pacote**):

| Booster | Quantidade | Valor (moedas) |
|---|---|---|
| b1 Green-LED | 10 | 50 |
| b1 Green-LED | 5 | 30 |
| b1 Green-LED | 1 | 10 |
| b2 Yellow-LED | 10 | 50 |
| b2 Yellow-LED | 5 | 30 |
| b2 Yellow-LED | 1 | 10 |
| b3 Reações | 10 | 50 |
| b3 Reações | 5 | 30 |
| b3 Reações | 1 | 10 |
| b4 Placar | 10 | 50 |
| b4 Placar | 5 | 30 |
| b4 Placar | 1 | 10 |

- Antes de confirmar, o jogador vê o booster, a quantidade, o **valor total**, as moedas que **tem** e as que **terá depois**. A compra **pode zerar** o saldo, mas **nunca deixá-lo negativo**: com saldo menor que o valor, a compra **não é feita** e nada muda.
- Confirmada, **debita** o valor da carteira e **soma** a quantidade ao inventário numa só operação (nunca um sem o outro, nem em caso de queda do app no meio); o booster já vale para o **próximo seletor** (§17.3) e o saldo na tela é atualizado.
- A compra **não tem limite** de estoque (o teto de 10 do presente, §17.5, só vale para o presente). Não conta como aposta nem entra no resultado em moedas das estatísticas (§14.6).

### **17.11. b4 Placar**
- Com o b4 no jogo, a mesa mostra, **o tempo todo** (não só na vez do jogador):
  - no **canto superior direito da área de jogos de cada lado** (o próprio e o adversário; em duplas, a mesa da dupla), o **total da mesa** daquele lado;
  - no **canto superior direito de cada conjunto** baixado, o **valor daquele conjunto**.
- Os valores seguem a tabela do §12.1, quase só com o que está na mesa — a única exceção é o bônus da distribuição certeira, abaixo, que não vem de carta nenhuma:
  - **valor do conjunto** = bônus de canastra (limpa **+200**, suja **+100**; nada se ainda não é canastra) + o valor de cada carta dele (4 a 10: **+8**; J, Q, K, A e coringa: **+10**). Ex.: canastra limpa 4-5-6-7-8-9-10 = **256**;
  - **total da mesa** = soma dos valores dos conjuntos do lado + cada 3 vermelho baixado: **+5** mais **+100** se o lado já tem canastra, ou **–100** se ainda não tem (o valor muda na hora em que a 1ª canastra fecha) + o **morto não pego** (§12.2, o valor da regra da mesa, normalmente **–100**) enquanto o lado ainda não pegou o morto + o **bônus da distribuição certeira** (§3.6/§12.1, 100 por palpite certo da mão e/ou do morto que já caiu neste lado), assim que resolvido. Cada lado começa a partida em **–100** (mais 100 se já tiver acertado algum palpite da distribuição certeira, resolvido antes da 1ª vez — nunca 200 do mesmo lado: `dealerSeat` e `mortoDealerSeat` ficam sempre em lados diferentes, §12.1 — o total da mesa já reflete isso mesmo sem nenhuma carta baixada); pegar o morto **soma 100** ao total.
- **Mãos reveladas (§11.3):** com a regra ligada, depois do fim da partida o b4 mostra também o **valor da mão** de cada jogador (§12.2), junto das cartas dele. É informativo: esse valor já faz parte da pontuação final.
- **Não entram** no total da mesa os pontos que só existem no fim da partida: batida (+100) e cartas na mão (§12.2). O bônus da distribuição certeira entra porque é informação pública resolvida antes da 1ª vez, não um bônus de fim de partida; ele já integrava o total oficial da partida (§12.1, `SideScore.dealGuessBonus`) desde que a regra existe — o b4 só passou a **exibi-lo** também ao vivo, sem mudar nenhum valor. Só usa informação **visível** da mesa (§16.4); sem a regra do §3.6 ligada (`dealGuessBonusEnabled`), essa parcela é sempre zero.
- O número muda quando a jogada **pousa** na mesa (fim da animação), não antes — exceto o bônus da distribuição certeira, que soma assim que o palpite resolve, antes de qualquer carta baixar. Não é uma jogada e **não** muda `legalActions`. Sem o b4 na partida, nada disso aparece.

#### **17.11.1. Barra de progressão**
- Com o b4, o jogador vê também a **barra de progressão**, logo abaixo da barra de títulos, **fixa** (não rola com a mesa). Sem o b4, ela não aparece.
- Com o b4, esse bloco **substitui o placar "Nós × Eles"** do cabeçalho e tem três linhas, de cima para baixo, sempre no estilo "Nós × Eles" (o próprio lado à **esquerda**, o adversário à **direita**):
  1. **apresentação**: a arte do próprio lado encostada na ponta esquerda, seguida do texto "Nós" (no individual, o nome curto do lado, como no placar); o texto "Eles" seguido da arte do adversário, encostada na ponta direita. Os textos ficam mais ao centro. Em duplas, os dois da dupla lado a lado, a imagem mais perto do centro cobrindo 40% da outra;
  2. **barra do jogo** (§17.11.2);
  3. **barra da partida** (esta seção).
- **Barra da partida**: o **zero fica nas pontas** e cada metade cresce **da ponta para o centro** (o centro é o teto da escala). Na metade **esquerda**, o total da mesa (§17.11) do próprio lado; na **direita**, o do lado adversário. O número de cada lado fica na ponta do seu lado.
- Cada lado tem **um só valor** (o total da mesa): positivo, a barra é **dourada**; negativo, **vermelha**. Nunca as duas no mesmo lado ao mesmo tempo.
- **Escala** (igual para os dois lados, começa em **500** a cada partida e **nunca diminui** dentro dela):
  - quando um lado chega a **500**: animação empolgante e a escala vai a **750**;
  - quando um lado chega a **750**: animação mais emocionante e a escala vai a **1000**;
  - quando um lado **passa de 1000**: a última animação, a mais forte, e, dali em diante, a escala acompanha o maior total (ele enche a metade da barra).
  - se um salto passa por mais de um marco, toca só a animação do maior.
- **Marcação** de cada marco alcançado (500, 750, 1000), com o número embaixo, nas duas metades: na metade do lado que **já alcançou** aquele marco em algum momento da partida, uma **estrela**; na metade do lado que ainda não alcançou (o marco só aparece porque o outro lado chegou lá), só uma **fina linha vertical** no ponto.
- **Toda** mudança de valor é animada: a barra cresce ou diminui até o novo valor e o número gira como um letreiro. O valor muda quando a jogada pousa (§17.11, com a mesma exceção do bônus da distribuição certeira, que entra assim que resolvido).
- **Fim da partida**: depois dos fogos de artifício, a barra recebe a **pontuação final da partida** de cada lado (§12, com batida e cartas na mão). Os dois números giram juntos em **0,5 s** e o novo valor aparece com um destaque; se um marco foi alcançado, toca a animação dele; só então aparece a arte de bateu ou perdeu e o fim de partida segue como antes.
- Só usa informação visível (§16.4). Não é jogada, não muda `legalActions` nem a pontuação oficial (§12).

#### **17.11.2. Barra do jogo**
- Linha 2 do bloco do §17.11.1, semelhante à barra da partida, mas com os **pontos do jogo** (o placar acumulado das partidas já terminadas, §13), não só os da partida.
- Também crescendo **da ponta para o centro** (zero nas pontas, o alvo no centro), o próprio lado na metade **esquerda** e o adversário na **direita**, o número de cada lado na ponta. A escala vai de **0** à **pontuação-alvo** da mesa (`targetScore`) e não muda; acima do alvo a barra fica cheia.
- A barra é **cinza bem claro** e **não marca valores negativos**: com placar negativo ela fica vazia (o número mostra o valor real).
- O placar de cada lado **ao fim de cada partida** fica marcado na metade daquele lado (uma marca fina por partida terminada).
- Muda com animação (a barra cresce ou diminui e o número gira como letreiro) quando uma partida termina e o placar do jogo muda.

# **18. Jogo online**

O jogo online é um **adicional**: permite jogar pela internet, em **mesas mantidas pelo servidor**, com um **servidor dedicado**. Tudo o que existe para jogadores **próximos** (jogo contra robôs, §14, e multijogador local por Nearby, §16) **continua exatamente como está** e não depende de conta nem de internet. Plano e arquitetura (microserviços): `docs/plano-online.md`. Onde esta seção não diz o contrário, valem as regras do jogo (§1 a §13), as regras por mesa (§14.2 a §14.5), as moedas (§14.6) e os boosters (§17).

### **18.1. Servidor e conta**
- O **servidor online é fixo** no aplicativo (o campo do Perfil saiu em 01/12/2026). Sem conexão com ele, as telas online mostram o que falta e o resto do app segue normal.
- **Conta: entra-se com o Google ou com e-mail e senha** (e-mail e senha desde 02/11/2026; Google desde 31/12/2026). O servidor **nunca guarda a senha em texto puro**, só o hash.
  - **Cadastro:** e-mail (único no servidor; **o cadastro não espera a confirmação**, ver abaixo) e senha (**mínimo de 6 caracteres**, sem outra exigência — baixa complexidade por ora). Uma conta tem **nome** e **foto** opcional de perfil (sem foto própria nesta fase).
  - **Confirmar o e-mail (31/12/2026):** o jogador recebe um **código** no e-mail e o digita no app. **Não é obrigatório para jogar**; sem ele, o Google só se une à conta com a senha dela (abaixo).
  - **Esqueci a senha (31/12/2026):** o jogador pede um **código** por e-mail e, com ele, escolhe a senha nova. Isso **encerra todas as sessões** da conta e **confirma o e-mail**. A carteira, o inventário e os amigos continuam os mesmos. O pedido responde **sempre igual**, exista ou não a conta. O suporte ainda pode gerar uma **senha temporária** pelo console (§18.7).
  - **Código:** 6 números, vale **15 minutos**, um uso só e no máximo **5 tentativas**; pedir outro cancela o anterior. O servidor guarda só o hash dele. Cada e-mail pode pedir **1 código por minuto, 5 por hora e 10 por dia**, e cada casa, 10 por hora.
  - **Trocar a senha:** com a conta aberta, informando a senha atual. Continua aberta **neste aparelho** e encerra as sessões dos outros.
  - **Sair da conta:** encerra a sessão **deste aparelho**; os outros continuam.
  - **Nome (31/12/2026):** o jogador tem **um nome só**, o do Perfil (§14.1), no jogo offline e no online, com conta ou como convidado. Trocá-lo no Perfil troca também o do servidor, para os amigos e para as **próximas mesas**; quem já está sentado numa mesa continua nela com o nome de antes, e o histórico (§18.10) guarda o nome de cada jogo. **Ao entrar numa conta**, o Perfil do aparelho passa a usar o nome **dela**; um nome trocado em outro aparelho chega na próxima vez que este abrir o Perfil ou Jogar online. Sem internet, a troca vale no aparelho e segue para o servidor depois. Limite: **10 trocas por hora**.
  - **Foto:** trocar ou remover a foto no Perfil faz o mesmo no servidor.
  - **Excluir a conta (01/01/2027):** o dono da conta a exclui **pelo app**, na hora e **sem volta**. O app mostra antes o que se perde e pede de novo a **senha** ou o **Google** daquela conta, mesmo com a sessão aberta.
    - **Apaga:** o e-mail, a senha e o vínculo com o Google, o nome e a foto no servidor, as moedas e os boosters online (e o que restou do convidado que virou a conta), o nível online, o histórico e os totais de jogos, o código de amigo, as amizades e os pedidos, e as denúncias contra ela (§18.14). Encerra **todas as sessões**. Aposta ainda retida é perdida.
    - **No histórico dos outros**, o nome vira **"Jogador removido"** (§18.10); jogo que não sobra no histórico de ninguém é apagado.
    - **Com jogo em andamento** a exclusão é recusada: o jogador termina ou desiste antes. Quem só está sentado numa mesa aberta sai dela.
    - **Conta bloqueada** (§18.7) não se exclui pelo app; o pedido é feito pelo site.
    - **No aparelho**, o jogo offline, as moedas locais e o Perfil continuam; o online volta a ser de convidado. O mesmo e-mail ou Google pode criar depois uma conta **nova, do zero**.
    - O **convidado**, que não tem senha nem Google, pede a exclusão pelo site, caminho que continua valendo para todos.
  - **Google (31/12/2026):** **Continuar com Google** entra na conta ou a cria. O servidor confere a identidade com o Google e guarda só um código derivado dela, o e-mail e o nome usado no jogo; a foto do Google não é usada. O nome da conta nova é o do Perfil deste aparelho.
    - **Uma conta pode ter os dois jeitos de entrar.** Se já existe uma conta com o mesmo e-mail, **confirmado**, e o Google **garante** esse e-mail (Gmail ou e-mail de organização administrada por ele), o Google passa a entrar **nela**.
    - Se faltar uma dessas garantias, o app **não une sozinho**: o jogador escolhe entre **digitar a senha** da conta, que une as duas e confirma o e-mail, e **criar outra conta**, separada. Isso impede que alguém cadastre antes o e-mail de outra pessoa e fique com acesso à conta dela.
    - **Duas contas que já existem nunca se juntam** e os saldos nunca se somam: cada jeito de entrar abre a sua.
    - Conta criada com o Google não tem senha e tem o e-mail já confirmado. O cadastro por e-mail e senha recusa um e-mail que já entra com o Google.
  - **Força bruta:** limite de tentativas de login erradas por e-mail, além do limite de taxa já existente por IP/token (§18.2).
- **Sessão (31/12/2026):** vence com **24 horas sem uso**, para conta e para convidado.
  - **Conta:** o app avisa **"Sua sessão terminou. Entre de novo"** e **nunca** a troca sozinho por um convidado. O mesmo aviso vale quando o operador encerra a sessão (§18.7). Nada da conta se perde.
  - **Convidado:** perde o acesso à carteira e ao inventário online e recomeça como convidado novo. O app avisa **durante o uso**: "Crie uma conta para não perder suas moedas".
- Quem não tem conta, ou não quer entrar, joga offline e por perto como sempre.

### **18.2. Mesa online**
- **O servidor mantém mesas abertas** (abaixo) **e o jogador também pode criar a própria mesa** (decisão de 09/12/2026), escolhendo modo, perfil de regras, pontuação-alvo, aposta, boosters de skill, tempo de jogada, punição de abandono e nível dos robôs — as mesmas opções descritas em §18.4/§17.9/§14.6. Quem cria senta no **primeiro lugar** e é o **anfitrião**; as regras ficam **imutáveis** depois de criadas, como as da mesa do servidor (§14.4). Só a visibilidade **privada** é aceita nesta fase (pública fica para a versão futura com radar público, `docs/plano-online.md`). Diferente da mesa do servidor, a mesa criada por um jogador **se encerra sozinha**, sem ninguém precisar confirmar nada, quando o **último humano** sai dela antes do jogo — nunca fica aberta e vazia esperando; a mesa do servidor continua voltando a ser uma mesa aberta vazia como sempre (abaixo). *(Convites por link, QR Code e id continuam fora desta fase.)*
- **Mesa do servidor** — toda mesa nova nasce com estas opções, **imutáveis**:

| Opção | Valor |
|---|---|
| Modo | Duplas |
| Perfil de regras | Clássica (§14.3) |
| Boosters de skill (§17.9) | Permitidos |
| Pontuação-alvo | 1500 |
| Tempo de jogada (§18.4) | 15 minutos |
| Punição de abandono (§18.4) | Perde a aposta |
| Aposta (§14.6) | 50 moedas |
| Nível dos robôs (§14.5) | Fácil |

- **Sempre há mesa aberta:** o servidor mantém **ao menos uma mesa aberta** (aguardando jogadores).
  - Quando o **primeiro jogador** entra numa mesa aberta, o servidor começa a contar **5 minutos**; ao fim deles, abre **mais uma mesa**.
  - Se o **último lugar** de uma mesa é ocupado e **não sobra nenhuma mesa com lugar livre**, a contagem em curso é **encerrada na hora** e a nova mesa é aberta já, **antecipando** a abertura por tempo (não se abrem duas).
  - O servidor nunca mantém **mais de uma mesa aberta vazia** (sem ninguém): se já existe uma, não abre outra. *(provisório, revisar com produto)*
- **Lista de mesas:** a tela *Jogar online* mostra a **quantidade de jogadores online** no servidor e **todas as mesas** (as do servidor e as criadas por jogadores), as **abertas** e as **em jogo** (estas marcadas como "em jogo"). Cada mesa mostra o id e as quatro posições — **Dupla 1 – 1**, **Dupla 1 – 2**, **Dupla 2 – 1** e **Dupla 2 – 2** (as duplas de §16.2) — com o **nome e a foto** de quem está nela (robô com o nome e o retrato do personagem; lugar vago como "livre"). Cada mesa aparece como a **mesa de lugares** (§16.2: as quatro posições em cima, embaixo, à esquerda e à direita), igual em todos os celulares que a estão vendo. O jogador entra **tocando no lugar livre** em que quer sentar: aceito, ele passa a aparecer naquele lugar, com o nome e a foto, para todos. Se dois jogadores pedem **o mesmo lugar**, só o **primeiro** pedido que chega ao servidor é aceito e o segundo é recusado ("Esse lugar acabou de ser ocupado"); do mesmo modo, só o primeiro a entrar numa mesa vazia é o anfitrião. Antes de o jogo começar, quem já está sentado pode **trocar de lugar** tocando noutro lugar livre (mesma regra: o primeiro pedido vence; o anfitrião continua o mesmo). A **foto** mostrada é a do Perfil de cada jogador, reduzida e enviada ao servidor quando ele entra no online (sem foto, vale o medalhão com a inicial). Mesa em jogo é só para ver.
- Cada mesa tem um **id da mesa** de **6 caracteres** (letras e números **sem** os que se confundem: 0/O, 1/I/L), **único entre as mesas existentes**; serve para identificar a mesa nos registros e aparece discreto. Cada mesa ganha também um **nome amigável**, sorteado pelo servidor entre nomes de **praias** do Brasil, com as mais conhecidas de Florianópolis ("Mesa Joaquina", "Mesa Ipanema"...), diferente dos das outras mesas existentes; é o nome que o jogador vê.
- **Anfitrião:** o **primeiro jogador** que entra na mesa é o **anfitrião da mesa**. Se a mesa ficar vazia antes do jogo, ela volta a ser uma mesa aberta vazia.
- **Entregar a mesa** (a mesma ferramenta da mesa local, §16.10): o anfitrião pode, a qualquer momento, **passar o cargo** a outro humano **conectado** da mesa, que é avisado. Se o anfitrião **sai, desiste ou cai**, o cargo passa sozinho ao **próximo humano conectado pela ordem de entrada** (**nunca um robô**) e todos são avisados; se ninguém pode assumir, a mesa segue sem anfitrião até alguém poder (o jogo não para: ele roda no servidor, §18.3). O antigo anfitrião, se voltar, é **jogador comum**. Diferente da mesa local, não há troca de estado nem anfitrião provisório: o servidor guarda a mesa.
- **Início:** o anfitrião **inicia** o jogo quando quiser; os lugares ainda vagos são preenchidos com **robôs** do nível da mesa (§14.5). Lugar ocupado por humano não vira robô ao iniciar.
- **Aposta** (§14.6): cada humano precisa de **saldo maior ou igual** à aposta da mesa para ocupar um assento. A aposta é **retida** ao iniciar o jogo. Enquanto não houver carteira online (§18.5, fase 2), a aposta é só **registrada** e nenhuma moeda muda de dono.
- **Só o aplicativo oficial:** o servidor só atende o **Tranca-Bot**. Cada pedido do aplicativo leva uma **assinatura** feita com uma chave do aplicativo e um carimbo de tempo; pedido sem assinatura válida, ou com carimbo velho, é recusado. Quando o app estiver no Google Play, entra também o **atestado do Google** (Play Integrity). Isso impede robôs de terceiros de ocupar as mesas; não substitui a conta (§18.1).

### **18.3. A partida**
- O **servidor** é a autoridade: guarda todas as cartas, valida cada jogada com as mesmas regras do motor e só envia a cada jogador a **vista do assento** dele (§16.4: mão **só** do próprio jogador; nunca a mão dos outros, o monte nem os mortos; a única exceção são as mãos reveladas **depois do fim da partida**, §11.3). O celular só envia a jogada que quer fazer.
- Cada aparelho mostra a **própria animação**, na velocidade escolhida pelo jogador (como em §16.6).
- **Boosters:** vêm do **inventário online** da conta (§18.5). No início do jogo cada humano vê o **seletor** (§17.3, prazo de 30 s), pré-preenchido com a marcação salva na conta (§18.5) quando ela puder ser lida a tempo; o custo é debitado do inventário **da conta**. Vale também a **alteração no meio do jogo** de §17.3 (sem prazo, sem debitar de novo um booster já pago nesta partida).

### **18.4. Critérios da mesa: tempo de jogada e abandono**
- **Tempo de jogada** (opção da mesa): **indeterminado**, **1 minuto**, **5 minutos** ou **15 minutos** (a mesa do servidor usa 15 minutos, §18.2). A contagem é da **vez** do jogador (comprar, baixar e descartar) e aparece na mesa. No **indeterminado** não há limite.
- **Tempo esgotado** vale como **abandono** do jogador (abaixo): nunca se joga por ele escolhendo entre jogadas legais.
- **Punição de abandono** (opção da mesa): **sem punição** ou **perde a aposta**.
  - **Sem punição:** quem abandona **recebe a aposta de volta**.
  - **Perde a aposta:** quem abandona perde a aposta (retida no assento, como em §16.9), **exceto** se sair nos **primeiros 60 segundos do jogo** (contados desde o início da 1ª partida): então a aposta é **devolvida**.
- **Abandonar** é sair voluntariamente da mesa (**desistir**, §13.1) ou deixar o tempo esgotar. Um **robô** assume o assento e o jogo segue para os demais; o robô guarda os boosters e as reações que sobraram (§17.4).
- **1×1 entre dois humanos:** quem abandona (desistir ou tempo esgotado) entrega a vitória ao outro na hora (§13.1, §16.9); não entra robô. Se o anfitrião **encerra** um 1×1 entre humanos, **ninguém vence** e o outro recebe a aposta de volta.
- **Nunca se joga sem humano:** se, depois de um abandono, **não resta nenhum humano** na partida (um 1×1 entre humano e robô, ou o último humano de uma mesa maior), o jogo **termina na hora**: o **lado de quem abandonou perde** e o outro vence (§13.1); nenhum robô assume nem o jogo segue só entre robôs.
- **Todos desconectados:** se **nenhum humano** da partida está conectado por **90 segundos** seguidos (tela bloqueada ou ligação não destroem a mesa na hora), a mesa é **destruída**. Não entra robô e ninguém volta; **todos recebem a aposta de volta**. Quem volta dentro dos 90 s retoma o assento normalmente. A partida recém-iniciada dá **60 segundos** para o primeiro humano conectar antes de valer esta regra.
- **Sem volta:** quem abandonou **não retoma** o assento (o robô fica nele até o fim do jogo); diferente do jogo local (§16.9).
- **Próxima partida:** inicia sozinha alguns segundos depois do fim da anterior (§16.11); a mesa não espera por telas.
- **Nível dos robôs da mesa:** opção da mesa (a do servidor é **Fácil**, §18.2), imutável.
- **Duplas:** cada humano joga a **própria vez** no próprio celular; o parceiro não joga por ele.
- **Moedas dos abandonos em duplas:** como na mesa multijogador local (§16.13).
- **Fim do jogo:** todos veem a **tela final**; a mesa guarda o resultado por **10 minutos** para quem estava fora e então é apagada. Não há "nova partida" na mesma mesa: para jogar de novo, entra-se noutra mesa da lista.
- **Queda de conexão:** o jogador tem de **voltar** pelo mesmo assento (reentrando na mesa com a mesma conta). Se a mesa tem tempo de jogada, a **vez** dele continua contando e o esgotar é abandono; no **indeterminado** a mesa **espera** e o anfitrião pode **substituí-lo por um robô** (conta como abandono).
- **Mesa encerrada durante o jogo:** se o anfitrião da mesa a **encerra** com o jogo em andamento, conta como **abandono do anfitrião** (a punição escolhida vale para ele) e os **demais jogadores humanos recebem a aposta de volta**; nenhum robô assume uma mesa encerrada.
- **Mesa encerrada pelo operador** (console de gerenciamento, §18.7, decisão de 03/11/2026): diferente de um anfitrião encerrando, é o suporte fechando uma mesa **travada**; **ninguém perde a aposta** — **todos os jogadores humanos recebem a aposta de volta**, sem punir nenhum deles. Os conectados veem um aviso honesto (algo como "A mesa foi encerrada pelo suporte."), nunca a mensagem de "o anfitrião encerrou".
- **Boosters de skill:** a mesa os **permite ou não** (a mesma escolha de §17.9); não há escolha por tipo.
- Os critérios aparecem na **lista de mesas** (§18.2), junto da aposta, antes de o jogador ocupar um assento; ocupar o assento é aceitar.

### **18.5. Moedas, inventário e loja online**
- A conta tem **carteira** e **inventário de boosters** **guardados no servidor**, separados dos do aparelho. Nada do que se ganha ou gasta no online altera a carteira e o inventário **locais**, e vice-versa — as duas são **permanentemente separadas** (§18.6).
- **Marcação online (06/12/2026):** no Inventário (3.18), junto com os itens locais, o jogador marca **até 3 boosters online distintos** para o próximo jogo online, do mesmo jeito que a marcação local (§17.2) — moedas não podem ser marcadas, e vale até ser mudada. Essa marcação fica **guardada na conta** (servidor), nunca no aparelho, e **pré-preenche o seletor** (§17.3) ao entrar numa mesa online (§18.3); sem conexão para lê-la a tempo, o seletor abre **sem nenhum marcado** (nunca atrasa nem trava a entrada na mesa).
- Valem as mesmas regras de §14.6 (saldo inicial, ganho diário, aposta, rateio e prêmio), §17.5 (presente diário) e §17.10 (loja e suas ofertas); o servidor as aplica e **registra cada lançamento** (ninguém altera o saldo sem registro).
- Operações são **idempotentes**: repetir uma compra ou uma liquidação por falha de rede não debita nem credita duas vezes. O saldo **nunca fica negativo**.
- **Convidado (30/10/2026):** antes do login Google, o **convidado** do servidor (§18.1) também tem **carteira e inventário online**, criados junto com ele, com o saldo inicial de §14.6 (1.000 moedas) e a quantidade inicial de cada booster (§17.1), e vale tudo o que vale para a conta (apostas, ganho diário, presente, loja).
- **Do convidado para a conta:** ao entrar pela primeira vez **no mesmo aparelho** (por qualquer método de login), a carteira e o inventário do convidado **passam para a conta** se ela **ainda não tem** carteira online; se a conta já tem, a do convidado fica com ele e deixa de ser usada. *(provisório, revisar com produto: evita juntar saldos iniciais de vários convidados numa conta)*
- Cada reinstalação do app sem login cria um convidado novo com saldo inicial: risco aceito até o login Google (o limite de criação de convidados por endereço continua valendo).

### **18.6. Carteiras separadas (sem migração)**
- A carteira e o inventário **locais** (do aparelho — jogo contra robôs e multijogador local entre amigos próximos, §14.6/§16) e a carteira e o inventário **online** (da conta — jogo contra amigos ou desconhecidos pela internet, §18.5) são **permanentemente separados**: não existe nenhuma operação que some o saldo de um no outro.
- **Histórico (decisão de 06/12/2026):** até esta data existia uma migração manual, de uma vez por conta (botão **Trazer minha carteira** na tela *Jogar online*), que copiava o saldo local para a carteira online. Essa migração foi **removida** (regra, botão e rota do servidor); não é mais possível trazer a carteira local para o online, por ninguém, a partir de agora.
- **O que já foi migrado antes da remoção não é desfeito**: o saldo que uma conta já recebeu por essa migração continua na carteira online dela. O operador continua podendo **consultar** o histórico dessas migrações (quem, quanto, quando) pela interface de gerenciamento (§18.7), como antes — só não há mais como criar uma migração nova.

### **18.7. Gerenciamento (operação)**
- Uma **interface web separada** administra o serviço (contas, mesas, economia, configurações). Só entra quem tem o **e-mail numa lista permitida** e um **papel**: **leitor** (só consulta), **operador** (consulta e ações do dia a dia: bloquear conta, encerrar mesa, ajustar saldo ou booster **com motivo**) e **administrador** (tudo, inclusive a lista de e-mails e os papéis, as configurações do serviço e o catálogo e as ofertas da loja).
- **Entra-se com e-mail e senha** (mesmo mecanismo do §18.1, aplicado à equipe do console: hash nunca em texto puro, sem recuperação pela própria pessoa — a redefinição é feita por quem já é administrador). *Login Google fica no backlog, como no app (§18.1).* Cada membro da equipe é cadastrado pelo administrador (e-mail, senha inicial e papel), não há autocadastro.
- Toda ação do operador é **registrada** (quem, quando, o quê e por quê) e o registro **não se altera**.
- **Bloquear conta** (decisão de 03/11/2026): impede a conta de **logar de novo** e de **entrar em mesa nova**; não afeta uma partida já em andamento (quem está jogando segue até o fim, mesmo bloqueado durante o jogo — o bloqueio só vale a partir da próxima vez que a conta tentar entrar). Desbloquear reverte, sem efeito retroativo.
- **Denúncias (02/01/2027):** a fila das denúncias de jogadores e o que o operador pode fazer estão em §18.14.
- **Encerrar sessões** é uma ação **independente** do bloqueio: invalida os tokens válidos da conta (força logar de novo), sem impedir logins futuros. Útil, por exemplo, quando se suspeita de um token roubado sem banir o jogador.
- **Comunicação por e-mail** (pedido de 29/12/2026): o console guarda **modelos** de e-mail (com o nome e o e-mail do destinatário como variáveis), **agenda** o envio de um modelo a um **grupo** (jogadores com conta de e-mail, testadores ou todos) e envia sozinho na hora marcada.
  - **Sair da lista:** todo e-mail leva um link próprio de cada destinatário. Quem sai **não recebe mais nenhum envio**, de nenhum grupo. Abrir o link mostra um botão de confirmação (programas de e-mail abrem links sozinhos; só abrir não descadastra).
  - **Reativar** (30/12/2026): operador e administrador podem pôr de volta na lista quem saiu, **com motivo** e só **a pedido da própria pessoa**. Vale para os próximos envios; os que já começaram sem ela não são refeitos, e o link de saída dela continua funcionando.
  - **Códigos de conta (§18.1, 31/12/2026):** são mensagens de serviço. Saem na hora, **mesmo com os envios desligados** ou para quem saiu da lista, sem link de saída, e **nunca aparecem** no histórico de envios. **20% do limite diário** fica reservado para eles (20 de 100): campanhas, gatilhos e testes param antes.
  - **Limite diário:** nunca saem mais e-mails do que o limite configurado em **24 horas corridas** (mais seguro que o dia do calendário; os testes também contam). O que não couber continua sozinho quando houver vaga.
  - **Nunca em dobro:** cada endereço recebe no máximo uma vez por envio em grupo (e uma vez por evento, no gatilho). Se o servidor cair no meio e não der para saber se um e-mail saiu, ele **não** é repetido.
  - **O que cada grupo recebe** (29/12/2026, o mesmo que a política de privacidade promete): **jogadores** recebem avisos e novidades do próprio Tranca-Bot; **testadores**, só mensagens sobre o teste. Nunca propaganda de terceiros. Quem escreve o e-mail é responsável por isso: o console lembra a regra ao escolher o grupo, mas não lê o texto.
  - **Formato do modelo** (29/12/2026): cada modelo é **Markdown** ou **HTML**; o e-mail sai sempre em HTML, com uma versão em texto simples junto, dentro da moldura do Tranca-Bot e com o link de saída. Scripts, formulários e imagens fora de https são retirados. Imagens que rastreiam a leitura são proibidas (promessa da política de privacidade).
  - **Gatilhos** (29/12/2026): em vez de um grupo, um envio pode ser ligado a um **gatilho** e fica **ativo** até ser cancelado. Cada vez que o evento acontece, o modelo vai **só para a pessoa do evento**. Gatilhos: conta criada, senha redefinida pela equipe, conta bloqueada, conta desbloqueada, novo testador inscrito, e testador que mudou para Pendente, Cadastrado ou Verificar. A inscrição nova é só "novo testador" (não conta como mudança para Pendente) e quem vai para Excluído não recebe nada.
    - Cada gatilho aceita **um modelo só**; cancelar o envio libera o gatilho.
    - **Enviar no gatilho:** o e-mail entra na fila na hora. Sem essa opção, sai no **dia seguinte** ao evento, na hora escolhida (horário de Brasília).
    - Vale só para eventos posteriores à criação do envio. Quem ainda espera um e-mail de um gatilho não entra nele de novo. Limite diário, pausa e saída da lista valem igual; e-mails de gatilho passam na frente dos envios em grupo.
  - **Papéis:** operador cria modelos, cancela envios e reativa quem saiu da lista; só o **administrador** agenda e configura o servidor de e-mail.

### **18.8. Versões**
- O protocolo online tem **versão**. App e servidor de versões incompatíveis recusam a conexão com a mensagem "Atualize o aplicativo" (ou "servidor em manutenção"), sem afetar o jogo offline.
- **Versões aceitas juntas (28/12/2026):** o servidor pode aceitar mais de uma versão. Hoje aceita a **4** (só os quatro robôs originais: Bolt, Domino, Turbo e Zen) e a **5** (os oito robôs, §14.5). O **servidor é atualizado antes** do aplicativo: o app novo num servidor antigo recebe "servidor em manutenção".
- **Mesa com alguém no app antigo** (versão 4) só usa os quatro robôs originais: o sorteio só tira deles, escolher um dos novos é recusado com aviso, e um robô novo já sentado é trocado por um original quando essa pessoa entra na mesa. Nas mesas de que ela não participa, o app antigo mostra um robô original no lugar do novo.
- O robô que assume o lugar de quem abandonou (§18.4) é sempre um dos originais que ainda não estão na mesa.

### **18.9. Amigos e presença (fase 4, decisões de 18/11/2026)**
- **Só conta** (com o Google ou por e-mail, §18.1): a lista de amigos pertence à conta; o **convidado** não tem amigos (consistente com a carteira dele não migrar sozinha, §18.5).
- **Código de amigo:** toda conta tem um **código** de 6 caracteres (mesmo alfabeto do id da mesa, §18.2: letras e números sem 0/O, 1/I/L), único entre as contas, mostrado no **Perfil**. Para adicionar alguém, o jogador digita o **código** do outro. Cada conta pode tentar no máximo **20 pedidos por hora** (código certo ou errado), e cada endereço de internet, 60.
- **Link e QR de amigo (01/01/2027):** o código também vira um **link** e um **QR**, no Perfil. Quem abre o link com o app instalado cai em *Amigos* com o código já preenchido e **confirma** o pedido; sem o app, a página do site leva à loja (enquanto o jogo não está lá, à inscrição de testador). O link **nunca** pede nem aceita amizade sozinho: o pedido continua dependendo do aceite do outro. Sem conta, o app pede para entrar e continua de onde parou.
- **Jogou com você há pouco (01/01/2027):** as contas com quem o jogador dividiu uma mesa em jogos online terminados nos **últimos 7 dias** (§18.10), da mais recente para a mais antiga, no máximo **10**, com **Adicionar**. Não aparecem: convidados, quem já é amigo, quem tem pedido pendente com ele, contas excluídas, quem foi bloqueado (por qualquer dos dois) e quem escolheu **não aparecer** nessa lista. A escolha é da conta, vem ligada ("pode aparecer") e fica na tela *Amigos*.
- **Bloquear jogador (01/01/2027):** ação unilateral e **sem aviso** ao bloqueado. Desfaz a amizade, apaga os pedidos e convites de mesa entre os dois e, enquanto durar:
  - o pedido de amizade do bloqueado parece enviado, mas **não chega**;
  - um não aparece para o outro em "Jogou com você há pouco", nem recebe convite de mesa do outro;
  - quem bloqueou não consegue pedir a amizade do bloqueado sem antes desbloquear.
  - **Não impede** sentarem na mesma mesa do servidor (§18.2), que é aberta a todos.
  - Desbloquear não refaz a amizade nem traz pedidos antigos.
- **Pedido de amizade:** vira **pendente** até o destinatário **aceitar** ou **recusar**; quem enviou vê "pendente" até lá. A lista de amigos mostra separadamente os **pedidos recebidos**, os **enviados** e os **amigos já aceitos**. Recusar não avisa quem enviou (sem mensagem de rejeição) nem impede um novo pedido depois.
- **Remover amigo:** ação unilateral e sem aviso ao outro lado (diferente de bloquear, não impede pedido novo de nenhum dos dois).
- **Presença ("online agora"):** um amigo aparece **online** enquanto a conta dele tem uma **sessão ativa** no servidor (conectado ao lobby ou numa partida); a lista de amigos atualiza ao vivo. Cair a conexão por 90 segundos (§18.4) tira o "online". Quem está conectado a um jogo em andamento aparece como **"em partida"** (01/01/2027); pode ser convidado, e vê o convite quando sair do jogo.
- **Convite direto:** só pode convidar quem **já está sentado** numa mesa online **com lugar livre** (§18.2); o convite vale para **aquele lugar**, naquela mesa. Um amigo **online** recebe o convite na hora (destaque na lista de amigos e, se estiver na tela *Jogar online*, um aviso); um amigo **offline** só vê o convite quando entrar de novo (lista de **convites pendentes**), e, com o app fechado, um aviso no celular, se tiver ativado (§18.13). Aceitar um convite tenta ocupar o lugar pela mesma regra de corrida do §18.2 (quem chega primeiro ao servidor vence); se o lugar já foi ocupado por outra via, o convite cai e mostra "Esse lugar acabou de ser ocupado".
- **Convite expira:** um convite pendente vale só enquanto a mesa de destino existir e tiver aquele lugar livre; mesa encerrada ou lugar ocupado por outro jogador apaga o convite da lista de quem recebeu.

### **18.10. Histórico de jogos online (31/12/2026)**
- Quando um jogo online termina, o **servidor** registra o resultado: início e fim, modo, regras, pontuação-alvo, aposta, placar, motivo do fim, quem ocupava cada lugar e quantas **canastras limpas** cada lado fez (§18.12). **Nunca** guarda cartas nem jogadas, e o celular não envia nada para este registro.
- Cada jogo aparece **uma única vez**. O registro não atrasa o fim do jogo e não se perde se o servidor falhar ou reiniciar logo depois do fim.
- **Resultado de cada humano:**
  - **vitória** ou **derrota**, quando o jogo teve um lado vencedor (§13, §13.1);
  - quem **abandonou** (desistiu, estourou o tempo ou encerrou a própria mesa, §18.4) fica sempre com **derrota**, mesmo que o robô que assumiu o lugar vença;
  - **sem resultado**, para os demais, quando ninguém venceu: mesa encerrada pelo anfitrião ou destruída com todos desconectados (§18.4);
  - mesa encerrada pelo **operador** ou por **erro do servidor** fica **sem resultado para todos**, inclusive para quem tinha abandonado antes.
- O **robô** que assume o lugar de quem abandonou não conta como jogador: o lugar continua em nome do humano, marcado como abandono.
- **Totais** da conta: jogos com resultado, vitórias, derrotas e abandonos. "Sem resultado" aparece na lista e não entra nos totais.
- **Só conta** (não convidado) tem histórico. No histórico de quem jogou com ele, o convidado aparece só como **"Convidado"**, sem o nome; os jogos feitos como convidado não passam para a conta criada depois.
- Cada conta vê **só o próprio** histórico, com o nome (o daquele jogo) dos parceiros e adversários. Se uma dessas contas for excluída, o nome vira **"Jogador removido"**.
- **Prazo:** o detalhe de cada jogo é apagado **12 meses** depois; os totais ficam enquanto a conta existir.
- O histórico online é separado das Estatísticas do aparelho (offline e por perto) e nunca se soma a elas.

### **18.11. Nível e ranking entre amigos (01/01/2027)**
- **Nível:** cada conta tem um **nível** que começa em 1 e **só sobe**, com os **pontos de experiência** dos jogos online terminados. É diferente das **estrelas** de desempenho, que medem a qualidade das jogadas e podem cair. O nível aparece ao lado delas, **nunca dá vantagem na mesa** e não se mistura com nada do aparelho (offline e por perto).
- **Quem apura é o servidor**, junto com o histórico (§18.10): cada jogo pontua uma única vez e o celular não envia nada. **Só conta** tem nível; o convidado não.
- **Pontos por jogo com resultado** (vitória ou derrota, §18.10):

| Situação | Pontos |
|---|---|
| Terminar o jogo | 50 |
| Vencer | +30 |
| Cada outro humano que ficou na mesa até o fim (conta ou convidado) | +10 |
| Primeiro jogo que pontua no dia | +20 |

- **Não pontua:** quem abandonou, jogo sem resultado e jogo com **menos de 5 minutos**.
- **Vale metade** (arredondando para cima; se mais de um caso valer, a metade se aplica de novo):
  - jogo com **pontuação-alvo menor que 1.000**;
  - jogo que **só tinha robôs** além do jogador desde o começo;
  - no individual, **do 4º jogo do dia em diante contra a mesma pessoa** (os convidados contam como uma pessoa só).
- **No máximo 10 jogos pontuam por dia.**
- **Subir de nível:** do nível 1 para o 2 são **100** pontos; cada nível seguinte pede **50 a mais** que o anterior (150, 200, 250…). Não há nível máximo.
- **Dia e semana** seguem o relógio do servidor, no **horário de Brasília**, e valem pelo momento em que o jogo **terminou**. A semana vai de **segunda-feira 00:00** até o fim do domingo.
- **Ranking:** só entre a própria conta e os **amigos** (§18.9), em três listas: **Semana** (pontos de experiência da semana), **Desempenho** (estrelas) e **Vitórias** (com o número de jogos; o percentual só aparece a partir de 10 jogos). O **pódio da semana passada** mostra os três primeiros que pontuaram. Moedas não entram no ranking.
- **O que os amigos veem:** nome, foto, nível, estrelas, pontos da semana, jogos e vitórias. Nunca e-mail, saldo ou jogos com outras pessoas.
- **Página do amigo:** além do que já aparece no ranking, mostra os jogos **entre os dois**, contados pelo servidor a partir do histórico (§18.10), ou seja, os dos **últimos 12 meses**:
  - **Um contra o outro:** em lados opostos, as vitórias de cada um;
  - **Como dupla:** do mesmo lado, quantos jogos e quantas vitórias dos dois juntos.
  - Só contam os jogos em que **os dois** tiveram resultado. Vale o resultado de cada um: quem abandonou leva derrota (§18.10), e a dupla só vence se os dois vencerem. Jogos de antes da amizade também contam.
  - Só se abre a página de quem **é amigo agora**; desfeita a amizade, ela deixa de abrir para os dois.
- **Prazo:** os pontos de cada jogo são apagados **12 meses** depois, como o detalhe do histórico; o nível fica enquanto a conta existir. Os jogos terminados antes desta regra não pontuam.

### **18.12. Missões online (01/01/2027)**
- **Missões:** pequenos objetivos que se renovam e dão recompensa na **carteira online** (§18.5). **Só conta** tem missões; o convidado não.

| Missão | Prazo | Recompensa |
|---|---|---|
| Terminar 1 jogo online | Dia | 100 moedas |
| Terminar 2 jogos online com um amigo | Semana | 10 boosters |
| Fazer 3 canastras limpas em jogos online | Semana | 200 moedas |

- **Quem apura é o servidor**, a partir do histórico (§18.10); o celular não envia nada.
- **Conta para as missões** o jogo com **resultado** (§18.10) que o jogador **não abandonou** e que durou **pelo menos 5 minutos**, com qualquer pontuação-alvo, inclusive só contra robôs.
- **Com um amigo:** na mesma mesa, do mesmo lado ou contra, havia alguém que é **amigo agora** (§18.9) e que também ficou até o fim. Os dois jogos podem ser com amigos diferentes.
- **Canastras limpas** (§7.2): as que estavam na mesa no fim de cada partida terminada do jogo. Em duplas, valem as do **lado**, para os dois parceiros.
- **Dia e semana** são os do nível (§18.11): horário de Brasília, semana de segunda a domingo, pelo momento em que o jogo terminou.
- **Receber:** a recompensa não cai sozinha; o jogador toca em **Receber**. Cada missão paga **uma única vez** por dia ou semana, mesmo que o pedido se repita. Concluída e não recebida, ela ainda pode ser recebida durante o **dia seguinte** (missão do dia) ou a **semana seguinte** (missão da semana); depois se perde.
- **Boosters da recompensa:** os 10 são de **um tipo só**, sorteado pelo servidor para cada jogador e semana e mostrado na missão desde o começo. Pode ser qualquer um do catálogo (§17.1).
- Os jogos terminados antes desta regra valem para as missões do período, mas sem canastras limpas, que não eram contadas.

### **18.13. Avisos no celular (02/01/2027)**
- **Avisos com o app fechado**, entregues pelo serviço do Google (Firebase). **Só conta** recebe; o convidado não. Nada é enviado antes de o jogador **ativar** os avisos no aparelho, e ele pode desligá-los quando quiser.
- **Três tipos**, cada um com a sua chave, guardada na conta e ligada de início:
  - **convite de mesa** (§18.9), com o nome de quem convidou. Perde a validade em 10 minutos;
  - **pedido de amizade** (§18.9), com o nome de quem pediu. Pedido de quem foi bloqueado não gera aviso;
  - **lembrete diário:** no máximo **um por dia**, às 19 h de Brasília, com a recompensa da missão do dia (§18.12), só para quem **não abriu Jogar online naquele dia**. Depois de **7 dias** sem entrar, o lembrete para até o jogador voltar.
- **Com o app aberto** o aviso não aparece: as próprias telas mostram convites e pedidos.
- **Tocar no aviso** abre *Amigos* (convite e pedido) ou *Jogar online* (lembrete). Ele **nunca** senta na mesa nem aceita amizade sozinho.
- **Contra excesso:** o mesmo amigo gera no máximo um aviso de convite a cada **5 minutos** e um de pedido por **dia** para o mesmo jogador, e cada jogador recebe no máximo **20 avisos por dia**. O convite e o pedido continuam valendo no app, só o aviso não se repete.
- **O registro do aparelho é da conta**, não da sessão: o fim da sessão de 24 h (§18.1) não desliga os avisos. Ele é apagado ao desligar os avisos, sair da conta, excluir a conta, trocar ou redefinir a senha, quando a equipe encerra as sessões ou bloqueia a conta, e depois de **60 dias** sem uso. Cada conta guarda no máximo **5 aparelhos**, e um aparelho pertence a uma conta só.

### **18.14. Termos de uso e denúncia de jogador (02/01/2027)**
- **Termos de uso:** antes de usar o jogo online, o jogador **aceita os termos**, publicados no site. Vale para conta e para convidado, e o app só cria o convidado ou envia nome e foto **depois** do aceite. O jogo offline e o multijogador local não pedem nada.
  - O aceite fica guardado no aparelho e no servidor, com a **versão** dos termos e a data. Mudança importante nos termos pede novo aceite.
  - Quem já estava num jogo online quando a exigência chegou não é interrompido: o pedido aparece na próxima vez que abrir uma tela online.
- **Denunciar:** qualquer jogador online, com conta ou convidado, pode denunciar outra **pessoa** (nunca um robô) que ele **encontrou no jogo**: na mesma mesa, em *Jogou com você há pouco*, na lista de amigos ou num pedido de amizade recebido.
  - **Motivo:** nome ofensivo, foto imprópria, comportamento ou outro, com um texto opcional de até **300 letras**.
  - A denúncia guarda uma **cópia do nome e da foto** daquele momento, para a prova não sumir se a pessoa trocar.
  - Quem foi denunciado **não é avisado**. Denunciar de novo a mesma pessoa, com a primeira denúncia ainda esperando, não cria outra.
  - Limite: **5 denúncias por hora** por jogador e 20 por casa.
  - Ao denunciar, quem tem conta pode também **bloquear** a pessoa (§18.9), se ela tiver conta.
- **Quem decide é a equipe**, pelo console (§18.7). **Nada acontece sozinho**, seja qual for o número de denúncias. O operador, sempre com motivo registrado, pode:
  - **arquivar**, sem mudar nada;
  - **apagar o nome:** passa a "Jogador" no servidor, nas mesas abertas, nas próximas e no histórico dos outros (§18.10). Uma partida em andamento termina com o nome que começou;
  - **apagar a foto** do servidor;
  - **bloquear a conta** (§18.7). As três ações podem ir juntas.
- **O que foi apagado não volta:** o servidor recusa para aquele jogador o **mesmo** nome ou a **mesma** foto. O app avisa que a equipe apagou e pede outro no Perfil. O Perfil do aparelho e o jogo offline não mudam.
- **Aviso à equipe:** o painel do console mostra quantas denúncias esperam e, havendo alguma, sai **no máximo um e-mail por dia**, a partir das 9 h de Brasília, para o administrador mais antigo da equipe. Ele gasta uma vaga do limite diário e não leva nome nem foto de ninguém.
- **Prazo:** a denúncia decidida é apagada **90 dias** depois. Excluir a conta (§18.1) apaga as denúncias **contra** ela e tira o nome de quem denunciou das que ela **fez**.
