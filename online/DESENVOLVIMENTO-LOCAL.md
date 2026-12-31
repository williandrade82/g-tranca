# Desenvolvimento local do jogo online (Docker Compose)

Decisao de 02/11/2026: o dia a dia de desenvolvimento do backend online passa a usar **Docker Compose**
em vez do Kubernetes local (Docker Desktop). Motivo: a maquina de desenvolvimento tem recursos limitados
e o cluster (control-plane kind, Traefik, NetworkPolicy, Helm) consome mais do que o necessario so para
iterar no codigo. O Kubernetes local continua existindo e vira o ambiente de **homologacao**, mais perto
da producao (ver `deploy/README.md`, que descreve o cluster — Helm, NetworkPolicy, Postgres com backup,
hardening dos pods). Nada no `deploy/` muda com isto.

## Subir tudo

```bash
cd online
cp .env.example .env   # uma vez; edite os segredos (gere com openssl rand, ver comentarios no arquivo)
docker compose up --build
```

(Para iterar no codigo com recompilacao automatica e sem build de imagem, veja
"Ambiente de desenvolvimento" abaixo.)

Sobe Postgres + `lobby-service` + `game-service` + `economy-service` + `admin-api` + `admin-web`, cada um
numa porta do host (sem Traefik/ingress; sem NetworkPolicy — tudo na mesma rede do Compose):

| Servico | Porta no host | Endereco interno (entre servicos) |
|---|---|---|
| postgres | 5432 | `postgres:5432` |
| edge (proxy) | 8080 | *(porta que o app usa: `<IP do PC>:8080` no campo "Servidor online")* |
| edge (tunel da Cloudflare) | 8087 (só localhost) | *(endereço da API no túnel: `http://localhost:8087`; repassa o IP real de cada jogador, para o limite de taxa)* |
| lobby-service | 8081 (só localhost) | `http://lobby-service:8080` |
| game-service | 8082 (só localhost) | `http://game-service:8080` |
| economy-service | 8083 | `http://economy-service:8080` |
| admin-api | 8084 | `http://admin-api:8080` (admin-web faz proxy pra ca) |
| admin-web | 8085 | *(nao chamado pelos outros)* |
| site | 8086 | *(nao chamado pelos outros; site publico, paginas estaticas)* |

```bash
curl http://localhost:8081/health   # lobby
curl http://localhost:8082/health   # game
curl http://localhost:8083/health   # economy
curl http://localhost:8084/health   # admin-api
curl http://localhost:8085         # admin-web (tela Entrar); http://localhost:8085/admin/login e o proxy pro admin-api
curl http://localhost:8086         # site publico (Inicio); http://localhost:8086/politica-de-privacidade
```

`site` (`online/site/`) e o site publico do jogo (dominio definitivo `www.funnyandplay.com.br`), com a
pagina inicial e a Politica de privacidade exigida pelo Google Play (espelha
`../docs/loja/politica-de-privacidade.md` — ao mudar o conteudo, atualize os dois). Paginas estaticas, sem
build (nginx servindo `public/` direto); o hostname/Ingress para o dominio real no cluster fica com
k8s-ops (fora do escopo deste Compose de desenvolvimento).

Console de gerenciamento: abra `http://localhost:8085` no navegador. Preencha `ADMIN_SEED_EMAIL` e
`ADMIN_SEED_PASSWORD` no `.env` **antes** do primeiro `docker compose up` (o admin-api so semeia o
primeiro administrador se a equipe estiver vazia); sem isso ninguem consegue entrar. O Painel mostra a
saude de lobby/game/economy-service porque o admin-api ja vem configurado, neste Compose, com
`LOBBY_SERVICE_HEALTH_URL`/`GAME_SERVICE_HEALTH_URL`/`ECONOMY_SERVICE_HEALTH_URL` apontando para o
`/health` de cada um pela rede interna.

**Comunicacao por e-mail (Sec18.7):** o servidor SMTP se configura pela tela **Comunicacao > Configuracao** (nada no
`.env`); o envio nasce desligado. A senha SMTP fica cifrada no banco com uma chave derivada do `ADMIN_INTERNAL_SECRET`:
sem ele nao da para gravar a senha e, se ele mudar, e preciso digita-la de novo na tela. O link "Sair da lista"
(`/sair`) e a unica pagina do admin-api publicada pelo `edge` (porta 8080).

**`ADMIN_INTERNAL_SECRET` (Sec18.7, Painel e tela Contas): preencha no `.env` com um valor PROPRIO,
diferente do `INTERNAL_SECRET`.** Sem ele (ou se for igual ao `INTERNAL_SECRET`), o lobby-service e o
economy-service desligam as rotas `/internal/admin/...` (aviso no log deles) e o admin-api fica sem numeros
no Painel ("indisponivel" em tudo) e com a tela Contas respondendo 503 — sem nenhum aviso na tela, so no
log. Gere com `openssl rand -hex 32`, como os outros segredos deste arquivo.

Reconstruir so um servico depois de mudar o codigo: `docker compose up --build lobby-service` (ou
`admin-web`, `admin-api`...). O cache do Gradle (`--mount=type=cache,target=/root/.gradle` nos
Dockerfiles dos servicos Kotlin) e do npm (`--mount=type=cache,target=/root/.npm` no Dockerfile do
admin-web) continuam valendo — o `docker compose build` usa o BuildKit do Docker Desktop normalmente,
mesmo ganho de velocidade medido em `deploy/README.md` (build limpo ~9 min, build incremental de uma
linha ~1 min para os servicos Kotlin; o admin-web e bem mais rapido, so npm + Vite).

Apagar os containers (mantem os dados): `docker compose down`. **O Postgres usa bind mount** (pasta
`${GTRANCA_STORAGE:-C:/Projetos/g-tranca-storage}/postgres-data`, nao um volume nomeado do Docker) —
`docker compose down -v` **nao apaga esses dados** (confirmado: `docker volume ls` nao lista nada deste
projeto). Para zerar o banco de verdade: `docker compose down` e depois apagar essa pasta a mao.

**Equipe do console ja tem gente e o seu `ADMIN_SEED_EMAIL`/`ADMIN_SEED_PASSWORD` nao fizeram efeito?**
O log do admin-api avisa "ADMIN_SEED_EMAIL/ADMIN_SEED_PASSWORD ignorados: a equipe ja tem gente" quando
`admin.membro` nao esta vazia (por exemplo, depois de alguem testar com uma conta propria). Duas saidas,
voce escolhe (as duas apagam algo, por isso nenhum script faz isso sozinho):
- **Preserva tudo:** entre com a conta que ja existe, cadastre a sua pelo `admin-api` (o admin-web ainda
  nao tem tela de Equipe) e remova a antiga:
  ```bash
  TOKEN=$(curl -s -X POST http://localhost:8085/admin/login -H "Content-Type: application/json" \
    -d '{"email":"<email-que-ja-existe>","password":"<senha-que-ja-existe>"}' | grep -o '"token":"[^"]*' | cut -d'"' -f4)
  curl -s -X POST http://localhost:8085/admin/team -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
    -d '{"email":"<seu-email>","password":"<sua-senha>","role":"ADMINISTRADOR","reason":"assumindo a equipe"}'
  # depois, com o id devolvido pelo cadastro da conta antiga (GET /admin/team lista):
  curl -s -X DELETE http://localhost:8085/admin/team/<id-da-conta-antiga> -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" -d '{"reason":"conta de teste, nao precisa mais"}'
  ```
- **Volta ao seed do zero (so a equipe do console; lobby/economy continuam intactos, e a auditoria
  dessas acoes some com o schema):**
  ```bash
  docker compose up -d postgres
  docker compose exec postgres psql -U gtranca -d gtranca -c "DROP SCHEMA admin CASCADE"
  # preencha ADMIN_SEED_EMAIL/ADMIN_SEED_PASSWORD no .env agora, se ainda nao preencheu
  docker compose up -d admin-api
  ```

## Ambiente de desenvolvimento (hot reload, sem build de imagem)

`docker-compose.devenv.yml` (projeto `gtranca-devenv`) roda o backend **direto do codigo**, sem construir
nenhuma imagem do projeto: so imagens oficiais (`eclipse-temurin:17-jdk`, `postgres`, `nginx`, `node`). O
repositorio entra por bind mount em `/src`. Os `build/`, `.gradle/` e `.kotlin/` do container ficam em
volumes nomeados (nao brigam com o build feito no Windows) e o cache do Gradle no volume `gradle-home`.

> **Rode so um por vez:** ele usa as mesmas portas (8080 e 8087 edge, 8081-8086, 5432) e o mesmo diretorio de
> dados do Postgres (`GTRANCA_STORAGE`) que o `docker-compose.yml`. Pare um antes de subir o outro.
>
> **Com ele no ar, nao faca build de imagens** (`docker compose up --build`, `docker build`): as mudancas no
> codigo entram sozinhas.

```bash
cd online
docker compose -f docker-compose.devenv.yml up -d          # sobe (le o mesmo .env)
docker compose -f docker-compose.devenv.yml logs -f backend  # acompanha compilacao e servicos
docker compose -f docker-compose.devenv.yml restart backend  # recompila tudo (mudou game/economy/admin)
docker compose -f docker-compose.devenv.yml down           # para (volumes e dados ficam)
docker compose -f docker-compose.devenv.yml down -v        # para e apaga os volumes (cache do Gradle e builds; os dados do Postgres ficam, sao diretorio do host)
```

Como funciona:

- Os 4 servicos Kotlin (`lobby-service` 8081, `game-service` 8082, `economy-service` 8083, `admin-api`
  8084) rodam num container so, `backend`, com um daemon Gradle so. Motivo: o lock do cache do Gradle entre
  processos nao funciona entre containers (com um container por servico, os builds paralelos davam
  "Timeout waiting to lock journal cache"). O edge (8080) usa `devenv/edge.conf`, igual ao
  `edge/nginx.conf` mas apontando para as portas do `backend`. O app aponta para `<IP do PC>:8080`, como
  no outro Compose.
- **Hot reload (piloto: so `lobby-service`)**: `devenv/run-service.sh` confere a cada segundo (polling) se
  algum arquivo de `lobby-service/src/main`, `contracts/src/main`, `core-engine`/`ai` ou do catalogo de
  versoes ficou mais novo que a ultima compilacao. Achando, roda `:lobby-service:installDist` no daemon
  quente e, se compilou, reinicia so o processo do lobby. **Erro de compilacao: a versao anterior continua
  no ar** e o erro aparece no log. Para estender a outro servico, inclua-o em `RELOAD_SERVICES` no compose.
- Por que polling, e nao `gradle -t` nem o auto-reload do Ktor: o Docker Desktop no Windows (WSL2) **nao
  propaga eventos inotify** de edicoes feitas no NTFS para bind mounts, e os dois dependem deles. O polling
  le so datas de arquivo, funciona sempre e nao exige `docker compose watch` nem mudanca no codigo dos
  servicos. Reiniciar o processo (em vez de recarregar classes no mesmo JVM) tambem evita classe velha
  presa no pool do banco e nos clientes HTTP.
- Tempos medidos (notebook de desenvolvimento): primeira subida, com download do Gradle e dependencias,
  alguns minutos; depois de salvar um `.kt` do lobby, ver a secao abaixo do log
  (`[devenv] compilado em Ns`) — tipicamente TEMPO_RELOAD.
- **admin-web (8085)**: servico `admin-web` com a imagem oficial `node:22-alpine` rodando o Vite dev
  server (hot reload/HMR no navegador). Codigo por bind mount; `node_modules` em volume nomeado
  (`admin-web-node-modules`, nao usa o do Windows); `npm ci` so roda quando o `package-lock.json` muda.
  Watcher por polling (`VITE_USE_POLLING=true`, lido em `vite.config.ts`; nao afeta o `vite build`). O proxy
  `/admin` do Vite aponta para `backend:8084` (`ADMIN_API_URL`), preservando o `Host` e mandando
  `X-Forwarded-For/-Proto`, como o `nginx.conf`; cookies passam sem reescrita. Cabecalhos nosniff,
  X-Frame-Options e Referrer-Policy iguais aos de producao; **sem CSP no dev** (o HMR injeta script inline),
  a CSP so vale na imagem. Medido: salvar um `.tsx` no Windows -> modulo atualizado em ~0,3 s.
  Logs: `docker compose -f docker-compose.devenv.yml logs -f admin-web`.
- **site (8086)**: servico `site` com a imagem oficial `nginx:1.27-alpine`; monta `online/site/public`
  direto (bind mount), sem build nenhum — editar um `.html`/`.css` e so dar F5 no navegador.
- Pendencias: game/economy/admin-api sem hot reload (refletem mudanca com `restart backend`).

## Rodar sem Docker (servico a servico, decisao de 17/11/2026)

Para iterar no codigo mais rapido que o `docker compose up --build`, rode cada servico Kotlin direto na
JVM (plugin `application` do Gradle, ja configurado nos quatro: `lobby-service`, `game-service`,
`economy-service`, `admin-api`) contra o seu Postgres local, sem build de imagem nenhum. Decisao do
usuario: durante o desenvolvimento, so construir a imagem e implantar (Compose ou cluster) quando ele
pedir explicitamente — ver `.claude/agents/online-backend-dev.md` e `admin-console-dev.md`.

**Atalho (18/11/2026):** `.\start-local.ps1` (nesta pasta) faz os passos abaixo sozinho — le o `online\.env`
que voce ja tem para o Compose, sobe so o container do Postgres se nao achar um em `localhost:5432`, e abre
os quatro servicos (mais o `admin-web`) cada um na sua janela. `-SkipPostgres` pula a parte do banco (se ja
tiver um rodando por fora); `-SkipAdminWeb` deixa o `admin-web` de fora. Os passos manuais abaixo continuam
valendo para quem preferir terminal por terminal, ou tiver um Postgres de verdade (nao o do Compose).

Pre-requisito (se nao usar o `.\start-local.ps1`): um Postgres seu rodando em `localhost:5432` (fora do
Docker), com um banco e um usuario. O exemplo abaixo usa `gtranca`/`gtranca`/`mude-isto` — **troque pelos
valores do seu Postgres real**. Cada servico migra o proprio esquema sozinho ao subir (Flyway), no mesmo
banco.

Abra um terminal PowerShell por servico (suba `economy-service` e `lobby-service` primeiro; os outros
dependem deles para `GAME_SERVICE_URL`/`ECONOMY_URL`/`LOBBY_URL`):

```powershell
# economy-service (porta 8083)
$env:PORT = "8083"
$env:DB_URL = "jdbc:postgresql://localhost:5432/gtranca"
$env:DB_USER = "gtranca"
$env:DB_PASSWORD = "mude-isto"
$env:INTERNAL_SECRET = "dev-local-internal-secret"
$env:ADMIN_INTERNAL_SECRET = "dev-local-admin-secret"
$env:LOBBY_URL = "http://localhost:8081"
.\gradlew.bat :economy-service:run
```

```powershell
# lobby-service (porta 8081)
$env:PORT = "8081"
$env:DB_URL = "jdbc:postgresql://localhost:5432/gtranca"
$env:DB_USER = "gtranca"
$env:DB_PASSWORD = "mude-isto"
$env:INTERNAL_SECRET = "dev-local-internal-secret"
$env:ADMIN_INTERNAL_SECRET = "dev-local-admin-secret"
$env:GAME_SERVICE_URL = "http://localhost:8082"
$env:ECONOMY_URL = "http://localhost:8083"
.\gradlew.bat :lobby-service:run
```

```powershell
# game-service (porta 8082, sem banco - so memoria)
$env:PORT = "8082"
.\gradlew.bat :game-service:run
```

```powershell
# admin-api (porta 8084)
$env:PORT = "8084"
$env:DB_URL = "jdbc:postgresql://localhost:5432/gtranca"
$env:DB_USER = "gtranca"
$env:DB_PASSWORD = "mude-isto"
$env:ADMIN_INTERNAL_SECRET = "dev-local-admin-secret"
$env:LOBBY_SERVICE_URL = "http://localhost:8081"
$env:ECONOMY_SERVICE_URL = "http://localhost:8083"
$env:LOBBY_SERVICE_HEALTH_URL = "http://localhost:8081/health"
$env:GAME_SERVICE_HEALTH_URL = "http://localhost:8082/health"
$env:ECONOMY_SERVICE_HEALTH_URL = "http://localhost:8083/health"
$env:ADMIN_SEED_EMAIL = "admin@local.invalid"
$env:ADMIN_SEED_PASSWORD = "mude-isto-tambem"
.\gradlew.bat :admin-api:run
```

```powershell
# admin-web (porta 5173 por padrao do Vite)
cd admin-web
npm run dev
```

Observacoes:
- `INTERNAL_SECRET` e `ADMIN_INTERNAL_SECRET` precisam ser **iguais entre os servicos que rodam juntos**
  nesta sessao local; podem ser qualquer valor de teste, diferente do `.env` do Compose/cluster.
- `APP_SIGNING_KEY` e `GOOGLE_CLIENT_ID` ficam de fora (opcionais): sem eles os servicos sobem do mesmo
  jeito, sem verificar assinatura do app nem oferecer login Google — igual ao Compose.
- `gradlew.bat :servico:run` recompila so o que mudou (bem mais rapido que `docker compose build`); o
  processo fica no terminal (Ctrl+C para parar). Sem orquestracao automatica: se um servico cair, suba-o
  de novo a mao.
- Isto substitui o Compose **so para iterar no codigo**. Testar pelo celular, validar Helm/NetworkPolicy,
  ou qualquer coisa que dependa do proxy `edge`/ingress continua precisando do Compose ou do cluster (ver
  secoes abaixo e `deploy/README.md`).

## O que fica de fora (por enquanto)

- **Ingress/roteamento por caminho**: no cluster, Traefik expoe um unico host com `/api/lobby`, `/economy`
  etc. no mesmo endereco. Aqui cada servico tem sua propria porta. Testar pelo **celular** apontando para
  este ambiente (em vez do cluster) exigiria decidir um proxy local ou reconfigurar o app por servico —
  nao fiz isso agora; decisao do usuario se/quando precisar.
- **NetworkPolicy, hardening dos pods, backup do Postgres**: continuam so no cluster (fazem sentido para
  homologacao/produção, nao para iterar localmente).
- **Chave do app (`APP_SIGNING_KEY`) e `GOOGLE_CLIENT_ID`**: opcionais no `.env`; sem eles os servicos
  sobem do mesmo jeito que no cluster sem o Secret (aviso no log, sem verificar).

## Quando usar o cluster Kubernetes local

Continua em `deploy/README.md`, sem mudanca. Use o cluster quando precisar validar algo que so existe
la: NetworkPolicy, Helm (`values.yaml`, probes, hardening), Postgres com backup/restauracao, ou testar
pelo celular via Traefik/ingress.
