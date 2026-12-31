# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

# G-Tranca

Nome público do app: **Tranca-Bot** (`app_name`; no logotipo e nos modais, "TRANCA-BOT" em caixa alta), descrição **Um jogo de tranca robotizado pra jogar entre família** (`home_title_tagline`). `applicationId` = `br.com.funnyandplay.trancabot` (o APK debug é o **Tranca-Bot Dev**, `….trancabot.dev`, instalável ao lado); o código continua no pacote `com.gtranca` e "G-Tranca" é o nome interno. Identidade visual: paleta do robô (azul royal, azul-pele, ouro, creme) e a coroa dourada como símbolo; feltro verde só na mesa.

Jogo de Tranca (família Canastra) para Android. Contra os robôs é 100% offline: humano contra a máquina (individual) ou humano + parceiro virtual contra dupla virtual (duplas). Também há multijogador local (até 4 celulares próximos, sem internet, §16) e jogo online em construção (§18), aditivo: não altera o offline nem o local.

## Fonte da verdade

- **[definition.md](definition.md)** é a especificação das regras. Nunca invente regra: se algo não estiver lá, pare e pergunte ao usuário.
- Toda regra implementada tem teste que cita a seção, ex.: `// §5.3 3 preto no topo trava o lixo`.
- Se uma regra mudar, atualize `definition.md` **antes** do código.
- **[docs/telas-app.md](docs/telas-app.md)** descreve as telas, os modais e o glossário de componentes (pílula do assento, modal de detalhe do jogador...). Use os nomes dele nos pedidos e, se uma tela mudar, atualize-o **antes** do código.
- **[docs/seguranca-pendencias.md](docs/seguranca-pendencias.md)** registra falhas de segurança encontradas e **não corrigidas na hora** (aceitas como risco, ou que dependem de decisão do usuário fora do código, como rotacionar uma credencial). Toda vez que uma revisão (própria, de um agente ou do `rules-auditor`) achar uma falha de segurança que não vai ser corrigida já, registre-a lá antes de seguir; um achado corrigido no mesmo commit não precisa de registro.

## Stack

- Kotlin, Jetpack Compose, Coroutines/Flow, kotlinx.serialization
- Testes: JUnit 5 + Kotest (assertions e property-based testing)
- Build: Gradle (Kotlin DSL) com version catalog (`gradle/libs.versions.toml`)
- JDK: o Gradle roda com o **JDK 21** (`JAVA_HOME`); o código é compilado para **Java 17** via `jvmToolchain(17)` (o Gradle detecta o `jdk-17` instalado). No Windows use `.\gradlew.bat`.
- Android: SDK em `%LOCALAPPDATA%\Android\Sdk` (`ANDROID_HOME`), `compileSdk`/`targetSdk` 36+, build-tools 36.

## Módulos

| Módulo | Tipo | Responsabilidade |
|---|---|---|
| `:core-engine` | Kotlin/JVM puro | Modelos, `RuleSet`, máquina de estados, validação, pontuação. **Sem dependência de Android.** |
| `:ai` | Kotlin/JVM puro | Jogadores virtuais (`BotPlayer`) por dificuldade. Depende só de `:core-engine`. |
| `:sim` | Kotlin/JVM (CLI) | Simulação headless bot × bot para achar estados ilegais e medir força dos bots. |
| `:net` | Kotlin/JVM puro | Multijogador local: protocolo versionado, sessão (anfitrião/convidado), interface `LocalTransport` e transporte em memória. Depende só de `:core-engine`. |
| `:data` | Android library | DataStore (configurações), persistência da partida salva e estatísticas. |
| `:app` | Android app | Telas Compose, ViewModels, `GameController`. |
| `:online-contracts` | Kotlin/JVM | Contratos do online; mora em `online/contracts`, incluído por caminho no build raiz. |
| `:online-client` | Kotlin/JVM | Cliente do online (lobby HTTP + partida WebSocket), `api` de `:online-contracts`. |
| `online/` | build Gradle próprio | Backend Ktor (`lobby-service`, `game-service`, `probe`, `deploy/` Helm, k8s local). Ver `online/deploy/README.md`. |
| `online/site` | páginas estáticas (nginx) | Site público do jogo (domínio definitivo `www.funnyandplay.com.br`): página inicial e a Política de privacidade exigida pela loja (espelha `docs/loja/politica-de-privacidade.md`). Sem código Kotlin, não entra no `settings.gradle.kts`. |

Regra de dependência: `app → data, ai, net, online-client, core-engine`; `online-client → online-contracts`; `ai → core-engine`; `net → core-engine`; `sim → ai, core-engine`. O `core-engine` não depende de nada do projeto.

## Princípios do motor

- Estado imutável; transição pura: `fun apply(state: GameState, action: Action): GameState`.
- `legalActions(state, seat)` é a **única** fonte de jogadas válidas. UI e bots nunca validam por conta própria.
- Aleatoriedade só via RNG com semente injetada (partidas reproduzíveis).
- Bots recebem um `PlayerView` (informação visível ao jogador: própria mão, lixo aberto, mesa, tamanhos de mãos/monte/mortos). **Nunca** o `GameState` completo.

## Glossário (PT → código)

| Regra (PT) | Código |
|---|---|
| Jogo (até a pontuação-alvo) | `Match` |
| Partida | `Round` |
| Lado (jogador ou dupla) | `Side` |
| Assento/jogador | `Seat` |
| Monte | `Stock` |
| Lixo | `DiscardPile` |
| Morto | `Morto` |
| Conjunto | `Meld` |
| Sequência / Grupo | `Sequence` / `Group` |
| Canastra limpa / suja | `Canasta` (`isClean`) |
| Coringa | `Wild` (o 2) |
| 3 vermelho / 3 preto | `RedThree` / `BlackThree` |
| Batida | `GoOut` |
| Pontuação-alvo | `targetScore` |

Identificadores em inglês; textos da interface em português (pt-BR) em `strings.xml`.

## Comandos

```bash
./gradlew.bat :core-engine:test        # testes do motor (rápidos, rodar sempre)
./gradlew.bat test                     # todos os testes JVM
./gradlew.bat :app:assembleDebug       # APK debug
./gradlew.bat :sim:run --args="--games 1000 --seed 42"
./gradlew.bat :core-engine:test --tests "*NomeDaClasseTest*"   # um teste só
```

O backend `online/` compila com o próprio wrapper (`online\gradlew.bat`); os módulos dele não mudam quando se mexe no app.

## Agentes do projeto (`.claude/agents/`)

- `rules-engine-dev`: implementa o `:core-engine` com TDD.
- `bot-ai-dev`: implementa os jogadores virtuais no `:ai`.
- `android-ui-dev`: telas Compose, ViewModels e `:data`.
- `net-comm-dev`: comunicação entre dispositivos (multijogador local): protocolo, transporte, sessão e reconexão.
- `rules-auditor`: revisão somente leitura do código contra `definition.md`.
- `online-backend-dev`: backend do jogo online (microserviços em `online/` e o módulo `:online-client`); aditivo, nunca altera o multijogador local. Plano: `docs/plano-online.md`.
- `admin-console-dev`: interface de gerenciamento do online (`online/admin-api` e `online/admin-web`).
- `k8s-ops`: dono do ambiente Kubernetes; **único** que cria e edita `online/deploy/` (charts Helm, manifestos, NetworkPolicy, backup e o README de implantação), com revisão de segurança e disponibilidade. Os demais pedem as mudanças a ele; Secrets são sempre criados pelo usuário.
