# Política de privacidade — Tranca-Bot

Última atualização: 2 de janeiro de 2027

O **Tranca-Bot** é um jogo de cartas para Android publicado por **Funny and Play**. Contra os robôs
e no **multijogador local** (até 4 celulares próximos, sem internet) ele funciona **totalmente offline**: nada
sai do seu celular. Só o **modo online**, que é opcional, envia dados para o nosso servidor (veja a seção
"Modo online"). Em nenhum modo exibimos anúncios, usamos ferramentas de análise de uso (analytics) ou enviamos
relatórios de falha a terceiros.

## Dados guardados no próprio aparelho

Para o jogo funcionar, ficam salvos **apenas no armazenamento interno do aplicativo**, no seu celular:

- o nome, a cor, o verso do baralho e a foto de perfil que você escolher (a foto é escolhida por você na galeria
  e copiada para o app; o app não tem acesso às suas outras fotos);
- preferências (som, velocidade das animações, tour guiado, avisos, ordem das cartas na mão, regras
  personalizadas);
- o jogo em andamento, para você continuar depois;
- estatísticas, nota de desempenho (XP) e o histórico jogada a jogada dos últimos jogos;
- as moedas, o inventário de boosters e as apostas da mesa. As moedas são virtuais: não são compradas com
  dinheiro e não podem ser trocadas por dinheiro ou prêmios.

Esses dados não são enviados para nós nem para terceiros. O backup automático do Android pode guardar uma cópia
deles na sua própria conta Google, conforme as configurações de backup do seu celular.

## Multijogador local

Quando você liga o multijogador, o app usa o Nearby Connections, tecnologia do Google Play services, para achar
celulares próximos e trocar as jogadas **direto entre os aparelhos**, sem internet e sem servidor. Durante uma
mesa, seu **nome**, sua **foto ou inicial** e as **jogadas públicas** são enviados só aos outros celulares
**da mesma mesa**. Na tela de procurar mesas, seu nome e inicial ficam visíveis para quem também está procurando
por perto. Você pode desligar a exibição das fotos dos outros jogadores no Perfil.

### Permissões e por que são pedidas

As permissões abaixo são pedidas só quando você liga o multijogador:

- **Wi-Fi e Bluetooth** (`ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`,
  `BLUETOOTH_CONNECT`, `NEARBY_WIFI_DEVICES` e, em Android antigo, `BLUETOOTH`/`BLUETOOTH_ADMIN`): para anunciar e
  achar mesas próximas e trocar as jogadas entre os celulares da mesa.
- **Localização** (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`): a busca de celulares próximos por
  Bluetooth e Wi-Fi só funciona bem com essa permissão. O app **não lê, não guarda e não envia** a sua localização.
- **Rede local** (`ACCESS_LOCAL_NETWORK`): mesma finalidade, exigida pelo Android recente.
- **Internet** (`INTERNET`): usada só pelo modo online. Nos modos contra robôs e multijogador local o app não
  usa a internet.

O app não acessa seus contatos, câmera, microfone, arquivos ou localização.

## Modo online

O modo online é opcional: você só usa se tocar em **Jogar online**. Ele joga em mesas mantidas pelo nosso
servidor, e para isso o app envia e o servidor guarda:

- **Conta:** ao entrar no online pela primeira vez, o app cria uma conta de **convidado** (um identificador
  aleatório guardado no seu celular, sem e-mail). Se você criar uma **conta por e-mail**, guardamos o e-mail e a
  senha, esta só como hash (embaralhada de forma irreversível; ninguém, nem nós, consegue lê-la).
- **Conta com o Google:** se você tocar em **Continuar com Google**, o Google confirma ao nosso servidor quem você é.
  Guardamos o e-mail e uma versão embaralhada do identificador da sua conta Google, para você entrar de novo. Junto
  chegam o seu nome e o endereço da sua foto no Google, que não usamos nem guardamos. Não recebemos a sua senha do
  Google nem acessamos contatos, arquivos ou outros dados da conta.
- **Perfil:** o nome e a foto de perfil que você escolheu no app, para aparecer nas mesas.
- **Jogo:** as mesas e partidas em que você joga, a carteira de moedas online, o inventário e as compras de
  boosters online (sempre com moedas virtuais, nunca com dinheiro), a nota de desempenho (XP) online, e o nível e os pontos que você ganha nos jogos online.
- **Histórico de jogos online** (só para quem tem conta): de cada jogo terminado guardamos a data, as opções da
  mesa, o placar, o resultado e o nome de quem jogou (convidado aparece só como "Convidado"), nunca as cartas nem as jogadas. O detalhe é apagado depois
  de **12 meses**; os totais (jogos, vitórias, derrotas e abandonos) ficam enquanto a conta existir.
- **Termos e denúncias:** a versão dos [termos de uso](https://www.funnyandplay.com.br/termos-de-uso) que você aceitou e quando. Se você
  denuncia alguém, ou se alguém denuncia você, guardamos quem denunciou, o motivo, o texto escrito e uma cópia do nome e
  da foto da pessoa denunciada naquele momento. Só a nossa equipe vê, e a denúncia é apagada **90 dias**
  depois de decidida.
- **Amigos** (só para quem tem conta): seu código de amigo, os pedidos de amizade, a lista de amigos, os jogadores que você bloqueou e se você quer aparecer para quem jogou com você.
- **Avisos no celular** (só para quem tem conta e ativa os avisos): um código do aparelho, criado pelo Firebase, serviço do
  Google que entrega as notificações, e quais avisos você quer receber.
- **Registros técnicos:** dados de conexão (como o endereço IP e o horário dos acessos), por segurança e para
  evitar fraudes e abusos, guardados por tempo limitado.

**Quem vê o quê:** seu nome e sua foto aparecem para os outros jogadores na lista de mesas e nas mesas em que
você joga; se você tem conta, seu nome fica no histórico de quem jogou com você; seus amigos veem também seu nível, suas estrelas de desempenho, os pontos da semana, o número de jogos e vitórias online e o resultado dos jogos entre vocês, e se você está online ou em partida. Se você tem conta, quem jogou com você vê seu nome e sua foto em "Jogou com você há pouco" por 7 dias e pode pedir sua amizade; dá para desligar isso em Amigos. Quem você bloqueia não é avisado. E-mail, senha, carteira e registros técnicos
nunca são mostrados a outros jogadores.

**Para que usamos:** para o modo online funcionar (entrar na conta, montar as mesas, guardar moedas e
progresso), para mantê-lo seguro e, só com o nome e o e-mail de quem tem conta por e-mail, para mandar avisos e
novidades do jogo (veja "E-mails que enviamos"). Não vendemos esses dados, não os usamos para propaganda de
terceiros e não os compartilhamos, a não ser com o provedor que entrega os nossos e-mails e, se você ativar, com o Google, que entrega os avisos no celular. A comunicação entre o app e o servidor é criptografada (HTTPS).

<a id="emails"></a>

## E-mails que enviamos

Podemos mandar e-mails para:

- **quem tem conta online por e-mail:** avisos e novidades do próprio Tranca-Bot, como versões novas, mudanças no
  jogo e manutenção do servidor;
- **quem se inscreveu como testador:** só mensagens sobre o teste (convite, versões novas para testar, pedidos de
  opinião e o encerramento do teste).

Conta de convidado não tem e-mail e não recebe nada; quem criou a conta com o Google não recebe avisos nem novidades. Não mandamos propaganda de outras empresas.

**Como parar de receber:** todo e-mail desses traz o link **Sair da lista de e-mails**. Abra o link e confirme no
botão: você não recebe mais nenhum desses envios, e sua conta, o jogo e o teste continuam normalmente. Se
preferir, peça pelo contato no fim desta página. Ainda podemos responder às mensagens que você nos mandar.

**Códigos da conta:** quando alguém pede no app para confirmar o e-mail ou criar uma senha nova, mandamos um código
para o e-mail da conta. É uma mensagem de serviço: não traz o link de saída, chega mesmo para quem saiu da lista e
não entra no histórico de envios. O código vale 15 minutos, e guardamos só uma versão embaralhada dele.

**Dados usados:** só o seu **nome** e o seu **e-mail**. Eles passam pelo provedor de e-mail que contratamos para
entregar as mensagens, que pode ter servidores fora do Brasil e guardar registros da entrega pelo prazo dele. Não
colocamos nos e-mails nenhum recurso para saber se você abriu a mensagem ou clicou em algo.

**Por quanto tempo:** o histórico de quem recebeu cada envio, com nome e e-mail, é apagado **30 dias** depois que
o envio termina. Para o link de saída funcionar e a sua escolha continuar valendo, guardamos sem prazo um código
gerado a partir do e-mail, que não mostra o endereço, e a data em que você saiu da lista.

<a id="avisos"></a>

## Avisos no celular

Se você tem conta e toca em **Ativar avisos**, o app pode avisar, mesmo fechado, que um amigo chamou para uma mesa, que alguém
pediu sua amizade e, no máximo uma vez por dia, que há uma missão esperando. Nada disso funciona antes de você ativar.

Os avisos passam pelo **Firebase Cloud Messaging**, do Google, que pode ter servidores fora do Brasil. Enviamos a ele o código do
aparelho, o identificador da sua conta no jogo, o tipo do aviso e, no convite e no pedido, o **nome** do jogador que chamou. Não
usamos o Google Analytics nem nenhum recurso para saber se você abriu o aviso.

Para parar, desligue em **Jogar online › Minha conta › Avisos no celular**, tudo ou só um tipo. O código do aparelho é apagado quando
você desliga os avisos, sai da conta ou a exclui, e depois de **60 dias** sem usar o modo online.

<a id="excluir-conta"></a>

## Excluir sua conta online

**Pelo app, na hora:** quem tem conta (com o Google ou por e-mail) abre Jogar online, toca em **Excluir minha conta** e
confirma com a senha ou com o Google. A exclusão é imediata e não pode ser desfeita.

**Sem o app, ou com conta de convidado:** você pode pedir a exclusão da conta e de todos os dados dela a qualquer momento:

1. Envie um e-mail para **contato@funnyandplay.com.br** ou **contato@trancabot.funnyandplay.com.br** com o assunto **"Excluir minha conta do Tranca-Bot"**.
2. Informe o **e-mail da conta** ou o **ID da conta**, que aparece na tela Jogar online, logo abaixo do link
   **Excluir minha conta** (para conta de convidado, que não tem e-mail, o ID é o único jeito de achá-la).
3. Respondemos confirmando o pedido e excluímos a conta em até **30 dias**.

O que é excluído: a conta, o e-mail e a senha, o nome e a foto no servidor, a carteira, o inventário, o
histórico de moedas e de partidas, o XP online e as amizades. No histórico de quem jogou com você, seu nome é
trocado por "Jogador removido". O que pode ficar por mais tempo: os registros
técnicos de acesso, pelo prazo limitado descrito acima, por segurança e prevenção de fraudes; e, se você recebeu
e-mails nossos, o histórico do envio e o código da lista de saída, como explicado em "E-mails que enviamos". Também fica o
registro das ações da nossa equipe sobre a conta (por exemplo, uma senha redefinida a seu pedido), e a inscrição de testador,
feita à parte, só sai se você pedir. Os dados do jogo offline ficam no seu celular e não são afetados (para apagá-los, veja "Como apagar seus dados").

Para a conta de convidado, o link **Excluir minha conta**, na tela Jogar online, abre esta seção.

## Como apagar seus dados

Os dados do jogo offline ficam no celular: você pode zerar as estatísticas no próprio app, ou apagar tudo em
*Configurações do Android › Apps › Tranca-Bot › Armazenamento › Limpar dados*. Desinstalar o app também apaga
esses dados. Os dados do modo online ficam no servidor: para apagá-los, peça a exclusão da conta (seção acima).

## Inscrição de testadores (site)

Antes do lançamento, quem quiser testar o Tranca-Bot pode se inscrever na página
**www.funnyandplay.com.br/testadores**. Ali pedimos só o **nome completo** e o **e-mail da conta Google** usada
na Play Store. Usamos esses dados apenas para incluir o e-mail na lista de testadores da Google Play (a Google
precisa dele para liberar o teste), mandar o convite do teste e falar com você sobre ele (veja "E-mails que
enviamos"). Eles ficam no nosso servidor, não são vendidos nem usados para propaganda, e só a equipe do jogo tem
acesso; além da Google, só o provedor que entrega os nossos e-mails os recebe. Para parar só os e-mails, use o
link **Sair da lista de e-mails**. Para sair do teste e
apagar a inscrição, mande um e-mail para **contato@funnyandplay.com.br** ou **contato@trancabot.funnyandplay.com.br**; apagamos em até **30 dias**. Os
registros técnicos de acesso da página seguem o mesmo prazo limitado do modo online.

## Crianças

O Tranca-Bot não é direcionado a crianças menores de 13 anos. Se você souber de uma conta online criada por uma
criança, escreva para o contato abaixo que nós a excluímos.

## Seus direitos (LGPD)

Pela Lei Geral de Proteção de Dados (LGPD), você pode pedir para saber quais dados temos sobre você (do
modo online, da inscrição de testador e dos e-mails enviados), corrigi-los ou excluí-los, e pode recusar os nossos
e-mails. Quem só joga offline ou no multijogador local, sem inscrição de testador, não tem dados guardados com a
gente. Para qualquer pedido ou dúvida sobre privacidade, fale com a gente pelo contato abaixo.

## Alterações

Quando lançarmos novos recursos que usem dados de outra forma (por exemplo, anúncios ou compras no app), esta
política será atualizada **antes** do recurso chegar ao app, neste mesmo endereço e com a data nova.

## Contato

Funny and Play — contato@funnyandplay.com.br · contato@trancabot.funnyandplay.com.br
