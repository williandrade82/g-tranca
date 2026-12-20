# Ficha da loja (Google Play)

Revisado em 18/12/2026 para o **primeiro lançamento**: conta **pessoal** no Play Console ("Funny 'n Play
Entertainment"), app **gratuito, sem anúncios e sem compras no app**, com os modos contra robôs e multijogador
local. A monetização (combos de moedas e vídeo premiado, só no online) entra numa atualização futura, já na conta
da empresa; quando isso acontecer, revisar as seções "Anúncios", "Compras no app", "Segurança dos dados" e a
[política de privacidade](politica-de-privacidade.md).

> **Pendente de decisão:** o botão **Jogar online** (§18) aparece no Início também no build de release. Se o
> servidor não estiver no ar e público até o lançamento, o revisor do Google e os jogadores vão encontrar um modo
> que não funciona. Este texto assume que o **online fica fora do primeiro lançamento** (escondido no release ou
> com o servidor fora). Se ele for junto, a descrição ganha uma seção "Online", e a privacidade e a Segurança dos
> dados mudam (conta por e-mail, foto, amigos e carteira ficam no servidor).

## Nome do app (até 30 caracteres)

Tranca-Bot

Identificador do app (definitivo): `br.com.funnyandplay.trancabot`

## Descrição curta (até 80 caracteres)

Tranca clássica contra robôs ou com a família por perto, mesmo sem internet. (76)

## Descrição completa (até 4.000 caracteres)

Jogue **Tranca**, o clássico da família da Canastra, do Buraco e do Biriba, quando e onde quiser.

**Contra os robôs, sem internet**
• Individual: você contra um robô. Duplas: você e um robô parceiro contra uma dupla de robôs.
• Quatro robôs com nome, rosto e jeito próprio de jogar, em três níveis: Iniciante, Maduro e Sênior.

**Com a família, na mesma sala**
• Multijogador local: até 4 celulares próximos jogam na mesma mesa, sem internet (Wi-Fi e Bluetooth direto
  entre os aparelhos).
• Caiu a conexão? Volte à mesa e continue de onde parou.

**Moedas, boosters e loja**
• Ganhe moedas jogando, aposte na mesa e resgate o ganho diário.
• Troque moedas por boosters na loja: Green-LED (mostra as cartas que dá para baixar), Yellow-LED (mostra as
  cartas que servem no jogo do adversário) e Reações (para provocar a mesa).
• As moedas são só do jogo: não se compram com dinheiro e não valem dinheiro.

**Regras completas da Tranca**
Monte, lixo e dois mortos; 3 vermelhos e 3 pretos; canastras limpas e sujas; batida; pontuação detalhada
partida a partida; regras Clássica, Tranca Paulista, Super Tranca ou do seu jeito, e pontuação-alvo configurável.

**Veja sua evolução**
• Nota de desempenho (XP) que mede a qualidade das suas jogadas, ganhe ou perca.
• Reveja o jogo jogada a jogada e compare suas escolhas.
• Estatísticas de vitórias por modo e nível.

**Feito para jogar com conforto**
• Tour guiado na primeira vez em cada tela.
• Ordene a mão por valor ou naipe; animações das cartas, sons e velocidade ajustável.
• Continue o jogo de onde parou, mesmo depois de fechar o app.
• Escolha nome, cor, verso do baralho e foto de perfil.

**Privacidade:** nos modos contra robôs e multijogador local nenhum dado pessoal sai do seu celular, a não ser
seu nome e foto, que vão direto para os celulares da mesma mesa. Sem anúncios e sem cadastro.

## Categoria, tags e contato

- Categoria: **Jogos › Cartas**.
- Tags sugeridas: Cartas, Jogos de tabuleiro clássicos, Offline, Multijogador local.
- E-mail de contato (público na loja): **funnyandplay.br@gmail.com**, nunca o pessoal.

## Classificação indicativa (questionário IARC)

- Categoria do questionário: **Jogo**.
- **Jogo de azar simulado: sim.** Há apostas em moedas virtuais na mesa. Não há jogo com dinheiro real e as
  moedas não podem ser trocadas por dinheiro nem por prêmios. Isso costuma elevar a classificação (algo como
  12 ou 14 anos, conforme o resultado do IARC).
- Interação entre usuários: **não** no primeiro lançamento (o multijogador local troca só jogadas, nome e foto
  entre celulares próximos, sem chat livre; as Reações são figuras fixas). Revisar se o online entrar.
- Compras digitais: **não** no primeiro lançamento.
- Violência, linguagem, conteúdo sexual, drogas: não.

## Público-alvo e conteúdo

- Faixa etária: **13 anos ou mais** (não marcar faixas abaixo de 13, para o app não entrar no programa
  Famílias, que restringe anúncios e coleta de dados e complicaria a monetização futura).
- O app pode atrair crianças? **Não** (jogo de cartas tradicional, visual de salão de jogos).
- Anúncios: **não contém anúncios** (primeiro lançamento).
- App de notícias, saúde, governo, finanças: não.

## Segurança dos dados (Data Safety)

Primeiro lançamento (online fora):

- **Coleta ou compartilha algum dado do usuário?** Não. Tudo fica no armazenamento do app no próprio celular.
  O nome e a foto que vão para os outros celulares da mesa local são enviados direto entre os aparelhos, por
  ação do próprio jogador, sem passar por servidor da Funny 'n Play nem de terceiros.
- **Criptografia em trânsito:** não se aplica (nada é enviado a servidor).
- **Pedido de exclusão de dados:** não se aplica (nenhum dado coletado); a política explica como apagar os dados
  locais.
- Conferir se nenhuma biblioteca coleta dados: o Nearby Connections (Google Play services) está no app; ler a
  seção dele na [lista de SDKs do Google](https://developers.google.com/android/guides/play-services-sdks-data-safety)
  antes de responder.

## Recursos gráficos a preparar

- Ícone 512 × 512 (PNG, 32 bits).
- Imagem de destaque 1024 × 500 (sem texto pequeno; usar logotipo, robôs e a mesa).
- 4 a 8 capturas de tela de celular, na ordem: Início, mesa individual, mesa em duplas, multijogador local,
  loja/inventário, estatísticas (XP). Usar as mais recentes de [`../assets/telas/`](../assets/telas/).

## Notas da versão para o teste fechado

Primeira versão de teste do Tranca-Bot! Jogue contra os robôs ou com a família por perto e conte o que achou:
travamentos, regras estranhas e o que poderia ser mais fácil. Mantenha o app instalado e jogue um pouco todos os
dias durante o teste.
