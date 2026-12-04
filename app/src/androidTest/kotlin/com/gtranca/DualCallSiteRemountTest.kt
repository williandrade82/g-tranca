package com.gtranca

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Investigação 03/12/2026 (5ª rodada, `docs/plano-distribuicao-certeira.md`): a pilha de chamadas da remontagem
 * enviada pelo usuário (`DealGuessMountCounter`, `DealGuessOverlay.kt`) aponta `TableScreenContent` (via o
 * `content` de `TourHost`) como o composable que recompôs — mas essa pilha, por si só, só prova ONDE a
 * recomposição aconteceu, não QUAL grupo foi destruído e recriado (ver relatório da investigação). Vasculhando a
 * cadeia completa de quem invoca `TableScreen` (não só `TableScreen.kt`, já lido 2x nas rodadas anteriores), achou-
 * se `GameDestination` (`app/src/main/kotlin/com/gtranca/ui/AppNavHost.kt`) chamando `GameScreen(...)` — que por
 * sua vez chama `TableScreen(...)` — de **dois pontos de código diferentes** dentro da MESMA função:
 *
 * ```
 * if (session.started) {
 *     val existing = viewModel<GameViewModel> { ... }
 *     GameScreen(existing, wifi = rememberLocalWifi(existing, data, navController)) { goHome() }  // ponto A
 *     return
 * }
 * ...
 * when (val ready = load) {
 *     ...
 *     is GameLoad.Ready -> {
 *         ...
 *         } else {
 *             ...
 *             session.started = true
 *             ...
 *             GameScreen(viewModel, wifi = rememberLocalWifi(viewModel, data, navController)) { goHome() }  // ponto B
 *         }
 *     }
 * }
 * ```
 *
 * `session.started` é um `var` comum (`GameSession : ViewModel() { var started = false }`), **fora** do sistema de
 * snapshot do Compose — ler/escrevê-lo não participa da invalidação normal. Isso, por si só, não prova nada (o
 * ponto B só é alcançado quando `session.started` ainda é `false`; a partir da PRIMEIRA vez que ele vira `true`, o
 * ponto A sempre que a função reexecutar). O que FALTA provar (e este teste prova, de forma genérica e isolada,
 * sem precisar reconstruir `GameDestination`/`AppNavHost` inteiros): o **mecanismo geral** pelo qual, se essa
 * função REEXECUTAR do zero (por qualquer motivo — ex. um parâmetro de tipo "instável" para o compilador do
 * Compose, como `GameData`/`NavHostController`, que tornaria a função não-"skippable" e forçaria reexecução total
 * sempre que o grupo pai dela recompuser, por qualquer razão alheia ao jogo em si), o composable INTERNO que ela
 * chama (`content()`, equivalente a `GameScreen`/`TableScreen`) perde todo o `remember` acumulado — porque os dois
 * pontos de chamada (A e B) são posições de código DIFERENTES, e o Compose identifica grupos de composição
 * primariamente pela posição de origem da chamada, não pelo valor dos parâmetros.
 *
 * **Isto não prova que esta é a causa do relato do usuário** (nenhum teste, aqui ou nas 4 rodadas anteriores,
 * reproduziu a remontagem de ponta a ponta) — mas é a PRIMEIRA vez que a cadeia completa (`GameDestination` →
 * `GameScreen` → `TableScreen` → `TourHost` → `DealGuessModal`) é examinada: as 4 rodadas anteriores e os 8+54+18
 * cenários automatizados SEMPRE montaram `TableScreen`/`DealGuessModal` DIRETO (`DealGuessModalRemountTest.kt`,
 * `rule.setContent { ... TableScreen(state, vm) }`), pulando `GameDestination` por completo — por construção,
 * NENHUM deles poderia ter pego um bug nesta camada.
 */
@RunWith(AndroidJUnit4::class)
class DualCallSiteRemountTest {

    @get:Rule
    val rule = createComposeRule()

    /** Equivalente a `GameSession` (`AppNavHost.kt`): um `var` comum, fora do snapshot do Compose. */
    private class FlagHolder {
        var started = false
    }

    /**
     * Reproduz, isolado, o formato exato de `GameDestination`: antes de [session] ficar `true`, chama [content] no
     * PONTO B (depois de marcar `started = true`); a partir da primeira vez que [session] já está `true` ao
     * ENTRAR na função, chama [content] no PONTO A (mais raso, com `return` logo depois) — nunca os dois no mesmo
     * disparo. [trigger] simula a leitura de um parâmetro "instável" (como `GameData`/`NavHostController` em
     * `GameDestination`): qualquer mudança nele força esta função a reexecutar do zero, mesmo que [session] não
     * tenha mudado por si só — exatamente o que a falta de `@Stable` nesses tipos causaria na produção.
     */
    @Composable
    private fun HostWithTwoCallSites(session: FlagHolder, trigger: Int, content: @Composable () -> Unit) {
        @Suppress("UNUSED_EXPRESSION") trigger // leitura "instável": qualquer mudança força reexecução total.
        if (session.started) {
            content() // ponto A
            return
        }
        session.started = true
        content() // ponto B
    }

    @Test
    fun trocarDePontoDeChamadaDentroDaMesmaFuncaoRemontaOConteudoInterno() {
        val session = FlagHolder()
        var trigger by mutableStateOf(0)
        var mountCount = 0
        lateinit var lastMountId: () -> Int

        rule.setContent {
            HostWithTwoCallSites(session, trigger) {
                // Equivalente ao `remember(prompt) { ... }` de `DealGuessModal`: um estado que só nasce de novo se
                // o GRUPO deste composable for destruído e recriado (nunca numa recomposição normal do mesmo grupo).
                val mountId = remember {
                    mountCount++
                    mountCount
                }
                lastMountId = { mountId }
            }
        }
        rule.waitForIdle()
        assertEquals("1ª composição: deve montar uma vez (pelo ponto B)", 1, lastMountId())
        assertEquals(1, mountCount)

        // Nada mudou de verdade no jogo (não é uma ação do usuário) — só o parâmetro "instável" force a função a
        // reexecutar do zero, como aconteceria se `GameDestination` recompusesse por qualquer razão alheia ao
        // palpite (ex.: `GameData`/`NavHostController` não anotados como `@Stable`).
        trigger += 1
        rule.waitForIdle()

        // Com `session.started` já `true` desde a 1ª composição, esta 2ª execução da função passa pelo PONTO A —
        // uma posição de código diferente da 1ª (ponto B) — mesmo sem nenhuma mudança de estado do jogo.
        assertEquals(
            "2ª composição (mesmo `session`, só o gatilho instável mudou): o conteúdo interno remontou " +
                "(perdeu o `remember`) por ter sido chamado de um PONTO DE CÓDIGO diferente da 1ª vez — o mesmo " +
                "mecanismo que `GameDestination` tem hoje com `GameScreen`/`TableScreen` (dois `GameScreen(...)` " +
                "em pontos diferentes, ver KDoc da classe)",
            2,
            lastMountId(),
        )
        assertEquals(2, mountCount)
    }

    /**
     * Controle: com uma função que chama [content] de um ÚNICO ponto (como `GameDestination` deveria ser, ver
     * recomendação no plano), o mesmo gatilho "instável" NÃO remonta nada — só prova que a causa acima é mesmo o
     * ponto de chamada duplicado, não qualquer recomposição.
     */
    @Composable
    private fun HostWithOneCallSite(session: FlagHolder, trigger: Int, content: @Composable () -> Unit) {
        @Suppress("UNUSED_EXPRESSION") trigger
        if (!session.started) session.started = true
        content() // um único ponto, sempre
    }

    @Test
    fun umUnicoPontoDeChamadaNaoRemontaAoReexecutarPorumGatilhoInstavel() {
        val session = FlagHolder()
        var trigger by mutableStateOf(0)
        var mountCount = 0
        lateinit var lastMountId: () -> Int

        rule.setContent {
            HostWithOneCallSite(session, trigger) {
                val mountId = remember {
                    mountCount++
                    mountCount
                }
                lastMountId = { mountId }
            }
        }
        rule.waitForIdle()
        assertEquals(1, lastMountId())

        trigger += 1
        rule.waitForIdle()

        assertEquals("um único ponto de chamada nunca remonta por si só", 1, lastMountId())
        assertEquals(1, mountCount)
    }
}
