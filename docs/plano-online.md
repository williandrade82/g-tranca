# Plano: jogar online (pela internet), em microserviços

Status: **versão 4, atualizado em 18/11/2026**. Fases 0 a 3 **concluídas e em produção** (esqueleto e jogo, contas e economia, console de gerenciamento); **fase 4 (amigos e presença) retomada em 18/11/2026**, dividida em 4.1 (a fazer) e 4.2/push (bloqueada, depende de projeto Firebase do usuário); fases 5 e 6 continuam **adiadas sem data** (decisão do usuário de 09/11/2026; ver tabela "Fases" abaixo e a memória do projeto). A decisão de identidade mudou no caminho: deixou de ser "Google primeiro" e passou a ser **e-mail/senha**, implementado dentro do próprio `lobby-service` (sem `identity-service` separado) — ver "Identidade (revisão de 02/11/2026)". Fluxo de sempre: `definition.md` e `docs/telas-app.md` primeiro, depois testes, código, `rules-auditor`, um commit por etapa, APK com hash. Agentes: `online-backend-dev` (serviços do jogo) e `admin-console-dev` (interface de gerenciamento, backend e frontend).

> **"Ficar online" = jogar com outras pessoas pela internet.** Publicar na Play Store é outra frente (lista em `docs/loja/` e na memória do projeto) e entra só como fase final.

## Princípio inegociável: o online é um adicional
Tudo o que existe para **jogadores próximos** (multijogador local por Nearby, §16, e o jogo contra robôs) **continua exatamente como está**. Por isso:
1. **Não se reescrevem rotinas existentes.** Antes de reaproveitar uma peça (`:net`, `GameController`, `HostSession`...), a gente a **lê e entende**; se não servir sem mudança, **cria-se uma nova** ao lado. Nada de "refatorar para servir aos dois".
2. **Código novo em lugares novos:** `online/` (serviços, build Gradle próprio, fora do `settings.gradle.kts` do app) e um módulo Android novo `:online-client` (só ele conhece a rede online). `:core-engine`, `:ai`, `:net`, `:sim` e `:data` **só são lidos**; mudar algum deles exige pedir ao usuário, com o motivo.
3. **Pontos de contato com o app, pequenos e aditivos:** o botão **Jogar online** no Início, a rota das telas online, o campo temporário do servidor no Perfil e as strings novas. O resto do app não muda.
4. **Documentação:** o online ganha a **§18** no `definition.md` e as telas novas em `docs/telas-app.md`; §14 a §17 não são reescritas (no máximo uma linha de remissão).
5. **Testes de não regressão:** toda fase termina com `./gradlew.bat test` do app verde, sem tocar nos testes existentes.

## Decisões do usuário (28/10/2026)
| # | Decisão |
|---|---|
| 1 | **Servidor dedicado** para o online; o **celular anfitrião** (Nearby) continua para amigos próximos. |
| 2 | Mesa **só por convite** no começo: a **chave da mesa** é distribuída pelo anfitrião por **QR Code** na tela dele ou por **link** para enviar por mensagem. O radar público fica para depois (ver "Mesas públicas"). |
| 3 | **Login só com Google** no começo; e-mail e senha entram depois, **se a arquitetura permitir sem retrabalho** (ver "Identidade"). *(Revisto em 02/11/2026: trocado por e-mail/senha como método principal; Google foi para o backlog — ver "Identidade (revisão de 02/11/2026)".)* |
| 4 | A **carteira local migra** para o online (ver dúvida sobre as regras da migração). *(Revertida em 06/12/2026 — ver "Carteiras separadas (sem migração)", abaixo: a migração foi removida; carteira local é para jogo contra robôs/amigos próximos, carteira online é para jogo contra amigos ou desconhecidos pela internet, permanentemente separadas.)* |
| 5 | **Critérios da mesa:** tempo de jogada **indeterminado, 1 min ou 5 min**; punição de abandono: **perde a aposta**, com **devolução se sair nos primeiros 60 s**. |
| 6 | Por ora roda numa **rede local, em Kubernetes**; depois migra para uma **nuvem a definir**. O Perfil ganha um **campo temporário** (gravado só no aparelho) com o **IP ou hostname** do serviço online. Preferência por **software que se possa rodar localmente** (auto-hospedável), para depois contratar o serviço profissional equivalente no data center. |
| 7 | Quer **explicação** das opções de mesas públicas (abaixo). |

### 2ª rodada de respostas (28/10/2026)
| # | Decisão |
|---|---|
| 1 | Confirmado: servidor dedicado para o online; celular anfitrião (Nearby) segue só para amigos próximos, sem se misturarem. |
| 2 | Migração da carteira **sem teto**, cópia única por conta; poucos usuários, a revisão fica para a interface de gerenciamento. |
| 3 | Tempo esgotado = **abandono** (nunca se joga pelo jogador). |
| 4 | Punição tem as opções **sem punição** e **perde a aposta** (devolvida se sair nos primeiros 60 s). |
| 5 | **O app não lê QR Code.** O QR e o link abrem o app pela **câmera/mensageiro padrão** (ver "Link e QR"). Sem usar link, o jogador configura o servidor e **digita o id** da mesa (6 caracteres). |
| 6 | TLS na rede local: explicado ao usuário; recomendação adotada provisoriamente (texto puro só em build de teste; TLS no uso real). |
| 7 | Chave de assinatura (keystore): fica para quando for preciso. |
| 8 | Console de gerenciamento em **React + TypeScript**. |
| 9 | Login do console com **lista de e-mails** e papéis **leitor, operador e administrador**. |

Fase 0 escrita: `definition.md` §18, `docs/telas-app.md` (3.21 a 3.24, campo no Perfil e mapa) e `docs/telas-admin-web.md`.

### Link e QR (como abrir o app pela câmera padrão)
- O QR e o link são **endereços https** do próprio serviço: `https://<servidor>/m/<id>`. A câmera do celular (ou o toque no link numa mensagem) abre o navegador nessa página, **servida pelo `lobby-service`** atrás do ingress.
- A página tenta abrir o app (`tranca://mesa/<id>?s=<servidor>`) e mostra um botão **Abrir no Tranca-Bot**, o **id da mesa** para digitar e, se o app não estiver instalado, o aviso para instalar.
- O app declara o esquema `tranca://` (e só ele) e trata o `id` e o `servidor` recebidos; **nenhum** filtro genérico de https, para o app não aparecer em links de outros sites.
- **Depois, com domínio próprio e HTTPS na nuvem:** passa a valer **App Links verificados** (arquivo `assetlinks.json`), e o link abre o app direto, sem página intermediária. Isso **não** funciona em rede local sem domínio, por isso a página intermediária agora.
- Se o jogador **não** tiver o servidor configurado, o `s=` do link preenche o campo temporário (com a confirmação dele).

## Arquitetura em microserviços
Cada serviço tem **um dono de dados** (banco/esquema próprio), fala com os outros por **HTTP/gRPC** (consulta) e por **eventos** (fatos), e empacota-se em **imagem de contêiner** com *health checks* e configuração por variáveis de ambiente (12-factor): é isso que torna a mudança de "cluster local" para "nuvem" só uma troca de configuração.

| Serviço | Responsabilidade | Dono dos dados |
|---|---|---|
| **ingress** (Traefik ou NGINX, pronto) | entrada única, TLS, roteamento, WebSocket, limite de taxa | — |
| **identity-service** *(não construído como serviço separado — ver "Identidade (revisão de 02/11/2026)")* | login (hoje e-mail/senha; Google validado no servidor mas sem tela no app, backlog), contas, perfil público (nome, foto), emissão e renovação de tokens | contas, credenciais — hoje dentro do `lobby-service` |
| **economy-service** | **carteira, inventário, loja, ganho diário, presente diário**; livro-razão idempotente (a mesma ideia do `ShopRepository`, agora no servidor) | saldo, boosters, lançamentos |
| **lobby-service** | mesas: criar, **chave/QR/link**, regras e critérios da mesa, assentos, chamada de amigos, estado "aberta/em jogo/encerrada" | mesas, convites |
| **game-service** | **a partida autoritativa**: roda o `:core-engine`, bots do `:ai`, WebSocket com os celulares, relógio de jogada, abandono, reconexão; ao fim publica o resultado | só memória (e o resultado ao terminar) |
| **admin-api** + **admin-web** | gerenciamento (agente `admin-console-dev`) | auditoria, configurações |

**Infra compartilhada (toda auto-hospedável):** PostgreSQL (um esquema por serviço), **NATS** (mensageria de eventos; leve, roda em qualquer lugar), Prometheus + Grafana + Loki (métricas, painéis, logs), **Helm** (um *chart* por serviço), registro de imagens do cluster. Na nuvem cada peça tem um equivalente gerenciado (Postgres gerenciado, NATS/Pub-Sub, etc.).

**Código compartilhado:** uma biblioteca `online/contracts` (Kotlin, `@Serializable`) com os DTOs e o protocolo do online, **versionada**; depende de `:core-engine` só para tipos (`Card`, `Action`, `PlayerView`...), sem alterá-lo. O app usa o mesmo `contracts` pelo `:online-client`.

### Fluxo de uma partida
1. O anfitrião cria a mesa no **lobby-service** (regras, aposta, critérios) e recebe a **chave**; o app mostra o **QR** e o **link** (`tranca://mesa/<chave>?s=<servidor>`).
2. Cada amigo abre o link ou lê o QR, entra com a conta, ocupa um assento; o lobby confere o **saldo** no **economy-service**.
3. O anfitrião inicia: o lobby pede ao **game-service** uma partida; o economy **retém as apostas**.
4. Os celulares conectam ao game-service por WebSocket; só trafega `Action` para cima e `PlayerView` para baixo (nunca `GameState`).
5. Fim do jogo: o game-service publica `partida.encerrada`; o economy **liquida** (rateio de `Coins`, §14.6) de forma idempotente.

### Identidade (decisão 3)
- **Google primeiro:** o app obtém o *ID token* pelo Credential Manager (Android) e o **identity-service o valida** (assinatura e `aud`) e emite os tokens do jogo. Funciona numa rede local, só precisa de saída para a internet (para as chaves públicas do Google).
- **E-mail/senha depois, sem retrabalho:** o identity-service guarda **contas** separadas de **métodos de login** (Google, senha); acrescentar senha é um método novo (hash Argon2, verificação de e-mail, recuperação). Não precisa implementar os dois já no começo.
- Alternativa avaliada e **não** escolhida: Keycloak. Ele resolve os dois métodos, mas o fluxo de redirecionamento do Google não aceita IP/hostname de rede local como endereço de retorno; o ID token direto do Android evita o problema.

### Identidade (revisão de 02/11/2026): e-mail/senha no lugar de Google
- O usuário pediu para trocar o login Google (que exige um client OAuth Android novo no Google Cloud, insumo fora do código) por **e-mail/senha**, de implementação mais rápida. Decisão tomada: login Google fica **no backlog**; e-mail/senha é o método principal desde esta data (`definition.md` §18.1 reescrito).
- **Não existe `identity-service` separado.** Contas por e-mail (`AccountKind.EMAIL`, prefixo `E_`) vivem dentro do **`lobby-service`**: cadastro sem confirmação de e-mail, senha mínima de 6 caracteres, hash com bcrypt (custo 12, pré-hash SHA-512), limitador de tentativas erradas por e-mail, rota interna sem tela para o suporte gerar senha temporária (console de gerenciamento ainda não existia quando isso foi feito).
- **Login Google não foi abandonado, só não tem UI:** o servidor já sabe validar o *ID token* (`GoogleLoginRequest` em `online/contracts`, verificação por JWKS), usado pela migração do convidado; falta só a tela no app (Credential Manager) e o client OAuth Android no Google Cloud.
- Riscos aceitos dessa escolha (limitadores em memória por pod, bloqueio por e-mail em vez de IP, sem forçar troca de senha no reset) estão em `docs/seguranca-pendencias.md` (2026-11-02, `EmailAccounts.kt`/`Support.kt`): o `lobby-service` precisa continuar com **1 réplica só** até os limitadores saírem da memória.
- **Redefinir senha pelo console (01/12/2026, etapa 1 de 2):** a rota interna de reset (parágrafo acima) ganhou a irmã administrativa `POST /internal/admin/accounts/{id}/reset-password` (`lobby-service`, segredo próprio `ADMIN_SECRET_HEADER`, nunca o segredo serviço a serviço), por id em vez de e-mail, como as demais ações `/internal/admin/accounts/{id}/...` (bloquear, encerrar sessões). Resolve de vez o risco "reset não revoga sessões" registrado em 02/11/2026: ao gerar a senha temporária nova, a rota também revoga as sessões vivas da conta na mesma chamada (reaproveita `GuestRegistry.revokeSessions`, o mesmo mecanismo da ação "Encerrar sessões"). Contrato novo: `AdminResetPasswordResponse(temporaryPassword, sessionsRevoked)`, em `online/contracts`. Falta a etapa 2 (`admin-api`/`admin-web`, outro agente) ligar um botão "Redefinir senha" na ficha da conta a essa rota.

### Mesa: critérios (decisão 5)
- **Tempo de jogada:** `INDETERMINADO`, `1 MINUTO` ou `5 MINUTOS`, escolhido pelo anfitrião ao criar a mesa; imutável depois (como as regras, §14.4); aparece no convite, como a aposta.
- **Punição de abandono:** quem **sai** perde a aposta; se sai **nos primeiros 60 s** do jogo, a aposta é **devolvida**. Um robô assume o assento (§16.9). *Pontos em aberto abaixo.*

### Carteiras separadas (sem migração) (decisão 4, revertida em 06/12/2026)
A carteira local é adulterável e "aceita". A proteção original era migrar **uma vez por conta** (cópia do saldo local para o online). Na prática essa migração abriu uma brecha pior do que resolveu (contas-fantasma repetindo a mesma carteira local adulterada, `docs/seguranca-pendencias.md` 2026-11-02) e nunca foi ativada em uso real (decisão de 09/11/2026, carteiras coexistindo sem migrar). **Decisão de 06/12/2026: a migração foi removida** (código, botão, rota do servidor) em vez de endurecida — carteira local (jogo contra robôs e multijogador local entre amigos próximos) e carteira online (jogo contra amigos ou desconhecidos pela internet) são **permanentemente separadas**, sem nenhuma operação que some uma na outra. O saldo das contas que já migraram antes da remoção **não é desfeito** (fica como está); o operador continua consultando esse histórico pelo console (§18.7). Ver `definition.md` §18.6.

### Mesas públicas (decisão 7, ver explicação)
Desenhar já o campo `visibilidade` da mesa (`PRIVADA` | `PUBLICA`) mas **implementar só `PRIVADA`**; o radar público entra depois sem refazer nada.

## Rede local e nuvem (decisão 6)
- **Hoje:** cluster Kubernetes na rede local (k3s/kind/minikube ou o que você já tem), acesso por IP ou hostname. O app lê o **servidor** de um campo temporário do Perfil (`online_server`, só no aparelho, não vai para a nuvem de ninguém).
- **Transporte seguro:** o Android bloqueia tráfego sem TLS por padrão. Para o laboratório, permitir `ws://`/`http://` **só** para o host configurado (configuração de segurança de rede em *build* de desenvolvimento); para uso real, TLS (`wss`) com certificado (cert-manager, com autoridade local agora e Let's Encrypt/da nuvem depois).
- **Depois (nuvem):** a mesma `Helm chart` com outros valores; o campo temporário do Perfil vira o endereço fixo do app e some da interface.
- **Regra de escolha de software:** quando houver um serviço que existe como produto remoto **e** pode rodar local (Postgres, NATS, Grafana, Traefik, MinIO...), usar a versão local agora; na migração, trocar pelo equivalente profissional.

## Fases (cada uma termina jogável e com um critério de saída)
| Fase | Entrega | Critério de saída | Status |
|---|---|---|---|
| **0. Docs e decisões** | `definition.md` §18, telas novas, respostas às dúvidas | usuário aprova | **Concluída** |
| **1. Esqueleto e jogo** | `online/` (build, contracts, Helm, Postgres, NATS), **game-service** e **lobby-service** com conta anônima, mesa por chave/QR/link, 1×1 e duplas, robôs, reconexão, critérios da mesa; `:online-client` e telas mínimas | 2 e depois 4 celulares jogam um jogo inteiro por Wi-Fi do cluster, sem moedas; `:sim` joga 1000 partidas pelo servidor sem estado ilegal | **Concluída** (revisada em 30/10/2026: mesa deixou de ser criada pelo jogador e passou a ser mantida pelo servidor, §18.2; mesa por chave/QR/link saiu desta fase) |
| **2. Contas e economia** | ~~identity-service (Google)~~ → e-mail/senha no `lobby-service` (ver "Identidade"), **economy-service** (carteira, apostas, loja, presente), migração da carteira, punição de abandono | compra e aposta sobrevivem a reinstalar o app; saldo nunca negativo sob concorrência | **Concluída** (02/11/2026), **exceto login Google**, que ficou no backlog por escolha do usuário (etapa 2.6, servidor pronto, falta só a tela) |
| **3. Console de gerenciamento** | **admin-api** e **admin-web** (contas, mesas, economia, configurações, auditoria) | operador bloqueia uma conta e ajusta um saldo, com registro | **Concluída** (entre 02/11 e 09/11/2026, 8 telas) |
| **4. Amigos e presença** | lista de amigos, "online agora", convite direto, push (FCM) | convidar um amigo com o app fechado | **4.1 concluída em 30/11/2026**; 4.2 (push) bloqueada, depende de projeto Firebase do usuário — ver "Fase 4" abaixo |
| **5. Endurecimento e nuvem** | observabilidade, backup, LGPD (exportar/apagar), migração para a nuvem, Play Store | beta fechado por 2 semanas | **Adiada sem data** (decisão do usuário, 09/11/2026) |
| **6. (futuro) Mesas públicas** | radar, denúncia, bloqueio, moderação | decidir depois do beta | **Adiada sem data** (decisão do usuário, 09/11/2026) |

Não propor trabalho nas fases 5 e 6 até o usuário pedir.

## Fase 4 (retomada em 18/11/2026): amigos e presença
Decisões do usuário (18/11/2026, `definition.md` §18.9): lista de amigos só para conta por e-mail (convidado não tem amigos); adicionar por **código de amigo** (não por e-mail, para não vazar quem tem conta); convite direto **puxa o amigo para a mesa em que o remetente já está** (não reserva assento futuro); **push fica para depois** — o critério original ("convidar com o app fechado") só vale na etapa 4.2, que depende de o usuário criar um projeto Firebase (insumo externo, como o client OAuth do login Google que ficou no backlog, §18.1).

| Etapa | Entrega | Verificação | Status |
|---|---|---|---|
| **4.1 Amigos e presença** | `lobby-service`: código de amigo por conta, pedido/aceite/recusa/remoção, presença ("online agora" = sessão ativa), convite direto para o lugar livre da mesa atual do remetente (mesma regra de corrida do §18.2); `:online-client` e telas 3.21a/3.6f/3.23 (`online-table-invite`) | dois celulares com conta por e-mail se adicionam, um vê o outro online, convida para a própria mesa e o convidado entra pelo lugar certo | **Concluída em 30/11/2026** (`online-backend-dev`, commit `79b6ace`; `android-ui-dev`, commit `ac6a23d`). `.\gradlew.bat test` e `:app:assembleDebug` verdes. **Gap fechado em 02/12/2026:** o teste ao vivo com 2 celulares (que esta linha ainda não tinha) mostrou que o convite só aparecia para quem estava especificamente na tela Amigos; `android-ui-dev` acrescentou um **banner dentro do app** (3.21c `docs/telas-app.md`, `OnlineInviteWatcherViewModel`) visível em qualquer tela do online fora da partida e fora de Amigos, pelo mesmo poll de `friendsOverview`. A notificação push de verdade (4.2, com o app fechado) continua bloqueada, sem mudança. |
| **4.2 Push (FCM)** | notificação do convite com o app fechado | app fechado recebe o convite e abre na mesa certa | **Bloqueada**: depende do usuário criar um projeto Firebase e gerar `google-services.json`; sem data |

## Riscos
1. **Interferir no que já funciona.** Mitigação: o princípio acima, pontos de contato mínimos e `./gradlew.bat test` a cada etapa.
2. **Muitos serviços para uma pessoa operar.** Mitigação: começar com **três** (lobby, game, economy+identity juntos se preciso) e separar quando houver motivo; manter o contrato entre eles desde o início.
3. **Latência e queda de rede:** a mesa tem pausa e reconexão no §16; o tempo de jogada resolve mesa parada.
4. **Versões:** protocolo versionado; serviço aceita a versão atual e a anterior por um tempo.
5. **Carteira migrada:** abre caminho para criar moedas offline e levá-las ao online (ver dúvidas).
6. **Chave de assinatura (keystore):** o login Google do Android exige registrar a impressão digital (SHA-1) do app; o certificado de *debug* serve nos testes, mas a chave definitiva precisa existir antes de publicar.

Riscos de segurança aceitos por etapa (não bloqueantes, mas em aberto) ficam em `docs/seguranca-pendencias.md`, não duplicados aqui.

## Pontos confirmados em 28/10/2026 (`definition.md` §18)
- **Queda de conexão** (§18.4): com tempo de jogada, a vez continua contando; no indeterminado a mesa espera e o anfitrião pode trocar o jogador por robô.
- **Migração:** o inventário de boosters migra junto com a carteira?
- **Papéis do console** (§18.7): divisão leitor/operador/administrador proposta, a confirmar.
- **Início dos 60 s:** contados desde o início da 1ª partida do jogo.

## Revisão de 30/10/2026: mesas mantidas pelo servidor (`definition.md` §18.2)
O jogador **não cria mesa**; o servidor mantém mesas abertas (Duplas, Clássica, 1500, 15 min, perde a aposta, aposta 50, boosters de skill permitidos, robôs Fáceis), a tela *Jogar online* lista as abertas e o 1º a entrar é o anfitrião. Decisões B1–B8 escritas na §18.4 (B5 revisto: o anfitrião pode **passar o cargo** e, se cai, o próximo humano conectado assume, como §16.10; B2: 90 s sem humano conectado destroem a mesa).

### O que já existe e o que muda
| Parte | Situação | Mudança |
|---|---|---|
| game-service: partida autoritativa, relógio, abandono, §18.4 "nunca sem humano", reconexão, probe | **vale como está** | `disconnectGraceMs` 0 → **90 s** (B2); `TempoDeJogada.QUINZE_MINUTOS` (contrato, protocolo 3); B1 e B6 só registram até a fase 2 |
| lobby-service: convidado, mesa, lugares, robô, início, encerrar, `/internal/...` | **reaproveitado** | `POST /api/lobby/tables` sai do jogador → **pool de mesas** no servidor (sempre 1 aberta; +1 cinco minutos depois do 1º jogador, antecipada ao lotar sem outra livre; no máximo 1 vazia); **`GET /api/lobby/tables`** (todas as mesas, abertas e em jogo, posições Dupla 1 e Dupla 2 com nome e foto, mais o total de jogadores online); anfitrião = 1º a entrar, **passar o cargo** e sucessão automática (pela ordem de entrada, entre os conectados) **antes e durante o jogo** — o lobby guarda o anfitrião e o game-service avisa quedas; mesa que esvazia volta a ser "aberta vazia" (sem expirar); "pôr robô" sai (Iniciar completa com robôs); `DELETE` (encerrar) só em jogo |
| lobby: página de convite `/m/<id>` e id digitado | **sai desta fase** | rota desligada (o código fica para a mesa criada pelo jogador) |
| Autenticação do app | **novo** | chave do app (fora do repositório, injetada no build por `local.properties`/variável de CI) + cabeçalho com HMAC-SHA256 de método, caminho, carimbo de tempo e corpo; servidor recusa sem assinatura ou com carimbo fora de ±5 min (lobby e handshake do WebSocket); Play Integrity quando o app estiver na loja |
| Limite de taxa | ajustado em `c9c7c39` | Docker Desktop esconde o IP real; por token continua 120/min |
| App etapa A (3.21–3.24, `:online-client`) | ~~**parcial**~~ **retomada em 09/12/2026** | 3.21 vira a lista; 3.23 perde criar/QR/link/robô e ganha Iniciar sempre habilitado; 3.24 sai; o cliente assina os pedidos — ver "Revisão de 09/12/2026" abaixo: criar mesa volta ao backend, a tela 3.24 fica com o `android-ui-dev` |
| Aposta 50 / carteira | fase 2 | até lá só registrada |

### Tarefas desta revisão — todas concluídas
1. ~~**Backend (online-backend-dev):** pool de mesas + lista + anfitrião/sucessão + 90 s + 15 min + assinatura do app; testes citando §18.2/§18.4; reimplantar e provar com o probe (o probe passa a assinar e a usar a lista).~~ **Concluída.**
2. ~~**App (android-ui-dev):** lista de mesas (3.21), sala (3.23), assinatura no `:online-client`, mensagens de erro (429, app não reconhecido), retry de `STALE_STATE`, permissão de rede local do Android 17.~~ **Concluída.**
3. ~~**Teste com 2–4 celulares** na sala (APK com hash).~~ **Concluída.**
4. ~~**Etapa B:** mesa de jogo online (`OnlineTableDriver`).~~ **Concluída** (`d70d0a8`).
5. ~~Fase 2 (conta/carteira: aposta 50 e devoluções de B1/B6/B7), fase 3 (console).~~ **Concluídas** (ver tabelas "Fases" e "Fase 2" acima).

## Revisão de 09/12/2026: o jogador volta a criar a própria mesa (`definition.md` §18.2)
Decisão do usuário (fora deste agente): além das mesas mantidas pelo servidor (continuam existindo, sem mudança), o jogador ganha a opção de **criar a própria mesa**, com as próprias opções (modo, perfil de regras, pontuação-alvo, aposta, boosters de skill, tempo de jogada, punição de abandono, nível dos robôs) — aditivo, não substitui o pool do servidor.

- **Backend (`online-backend-dev`, este commit):** `LobbyService.createTable` deixou de recusar com `SEM_PERMISSAO` e passou a validar (`LobbyLimits`: pontuação-alvo, aposta, tamanho do `rulesJson`; só `Visibilidade.PRIVADA` aceita) e criar a mesa de verdade, com o anfitrião no lugar 0. Para a mesa criada pelo jogador nunca disputar o "no máximo uma mesa aberta vazia" do pool do servidor, `Table` ganhou `openedByServer: Boolean` (default `true`, compatível com toda mesa já gravada): a mesa do servidor continua voltando a ficar aberta e vazia (reciclável) quando esvazia; a mesa de um jogador se **encerra sozinha** (sem confirmação) quando o último humano sai dela antes do jogo — por isso nunca existe uma mesa de jogador aberta e vazia, e o cálculo do pool do servidor não precisou mudar.
- **Contratos:** `CreateTableRequest`/`TableRules`/`LobbyLimits` já existiam prontos de uma etapa anterior (pensados exatamente para isto); sem mudança de schema, só o comentário do `CreateTableRequest`.
- **App (`android-ui-dev`, em paralelo, não coordenado por este commit):** a tela 3.24 "Entrar numa mesa" (`docs/telas-app.md`) e a volta de criar/QR/link ficam a cargo dele; este commit não toca em `app/`.
- **Sem limite implementado** de quantas mesas abertas um mesmo jogador pode manter ao mesmo tempo — registrado como achado de segurança aceito em `docs/seguranca-pendencias.md` (09/12/2026), não bloqueante.

## Fase 2 (iniciada em 30/10/2026, concluída em 02/11/2026 exceto a 2.6): contas e economia
Decisões: o **convidado também tem carteira** (§18.5, migra para a conta no 1º login se a conta ainda não tem carteira); ordem **banco + carteira primeiro**, login depois. Em 02/11/2026 a 2.6 foi trocada de Google para e-mail/senha (ver "Identidade"); a 2.7 (migração da carteira local) foi **removida em 06/12/2026** (nunca chegou a ser usada em produção) — carteira local e online **coexistem permanentemente separadas**, sem nenhuma migração possível (ver "Carteiras separadas (sem migração)", abaixo).

| Etapa | Entrega | Verificação | Status |
|---|---|---|---|
| **2.1 Banco** | Postgres no cluster (Secret com senha nova); migrações (Flyway); testes com Postgres embutido (sem Docker) | serviço sobe e migra; testes passam | **Concluída** |
| **2.2 economy-service** | carteira, inventário e **livro-razão** (cada lançamento com motivo e chave de idempotência; saldo nunca negativo, sob concorrência); saldo inicial e boosters iniciais ao criar o convidado; ganho diário, presente diário e loja (§14.6, §17.5, §17.10) | testes de concorrência e idempotência citando §18.5 | **Concluída** |
| **2.3 Apostas na mesa** | lobby confere saldo ≥ 50 ao sentar (§18.2); retenção ao iniciar; liquidação no fim (§14.6 prêmio por assento, §16.13); abandonos (perde a aposta / 60 s / todos desconectados devolvem, B1/B6/B7) | probe com saldos antes/depois; testes por caso de §18.4 | **Concluída** |
| **2.4 Persistência do lobby** | convidados, fotos e mesas no banco (reiniciar o servidor não apaga ninguém) | reiniciar o pod e seguir jogando | **Concluída** |
| **2.5 App** | saldo online na tela Jogar online, seletor de boosters online no início do jogo (§18.3), loja online, ganho diário online | APK + teste com celulares | **Concluída** |
| **2.6 Login** | ~~identity: verificação do ID token no servidor~~ → e-mail/senha no `lobby-service`; convidado → conta; foto da conta | login por e-mail/senha testado ponta a ponta pelo ingress | **Concluída para e-mail/senha** (02/11/2026); **Google no backlog** — servidor já valida o ID token, falta a tela (Credential Manager) e um client OAuth Android novo no Google Cloud |
| **2.7 Migração da carteira local** | uma vez por conta (§18.6) | teste | **Removida em 06/12/2026** (decisão do usuário): o recurso nunca chegou a ser usado em produção (ficou opt-in e sem gatilho desde 09/11/2026) e a pendência de segurança registrada em 2026-11-02 (`docs/seguranca-pendencias.md`, contas-fantasma repetindo a mesma carteira local adulterada) foi resolvida removendo o recurso em vez de endurecê-lo. Carteira local e online agora são **permanentemente separadas**, sem nenhuma migração possível; o saldo já migrado antes da remoção não é desfeito. |
