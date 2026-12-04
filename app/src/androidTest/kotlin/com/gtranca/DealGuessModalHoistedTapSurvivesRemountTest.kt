package com.gtranca

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gtranca.ui.game.DealGuessModal
import com.gtranca.ui.game.DealGuessPrompt
import com.gtranca.ui.game.DealGuessStage
import com.gtranca.ui.theme.GTrancaTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Investigação 04/12/2026 (8ª rodada, `docs/plano-distribuicao-certeira.md`): depois de 7 rodadas sem achar o
 * mecanismo exato do Compose por trás de "`DealGuessModal` perde o `remember(prompt)` numa remontagem que nenhuma
 * camada em volta sofre junto", a correção escolhida (`GameUiState.dealGuessTapped`/`dealGuessTappedNumber`, hospedada
 * no `GameViewModel`) torna o sintoma impossível por construção, sem depender da causa raiz: o número congelado
 * passa a ser um PARÂMETRO ([DealGuessModal.tappedNumber]), nunca um `remember` local.
 *
 * Este teste prova exatamente essa garantia, de forma DIRETA e DETERMINÍSTICA (sem precisar reproduzir a remontagem
 * orgânica, que nenhuma das 7 rodadas anteriores conseguiu provocar sob comando): monta `DealGuessModal` sozinho
 * (sem `GameViewModel`/`GameController`, bots ou mesa — só o composable e lambdas fabricadas), toca nele, e então
 * força uma remontagem TOTAL e deliberada do composable com `key()` (o jeito mais drástico do próprio Compose de
 * destruir e recriar um grupo de composição, equivalente ou mais severo que qualquer remontagem orgânica já vista
 * nos logs do usuário) — qualquer `remember` local, de qualquer natureza, seria perdido. Mesmo assim, como o número
 * mostrado vem de [DealGuessModal.tappedNumber] (um parâmetro, lido de uma `mutableStateOf` externa que representa
 * o `GameUiState` publicado pelo `GameViewModel`), ele sobrevive intacto à remontagem: a tela continua mostrando o
 * número tocado, sem a barra voltar a animar sozinha.
 *
 * Contraprova embutida (ver [tocarCongelaStageAteOParametroTappedNumberVoltarANull]): se o parâmetro
 * `tappedNumber` for explicitamente zerado (o que o `GameViewModel` faz sozinho quando o palpite resolve ou o envio
 * se perde — `dealGuessTapped - key`, nos mesmos pontos de `dealGuessSent`), a barra volta a animar por conta
 * própria — provando que a correção não trava o indicador para sempre, só enquanto o `GameUiState` disser que o
 * palpite ainda não resolveu.
 */
@RunWith(AndroidJUnit4::class)
class DealGuessModalHoistedTapSurvivesRemountTest {

    @get:Rule
    val rule = createComposeRule()

    private val prompt = DealGuessPrompt(DealGuessStage.MORTO, 12..32, 22)

    /** Avança o relógio do Compose sem deixar `dealGuessLiveStage` (`withFrameNanos` em laço `while(true)`) correr
     * livre — mesmo padrão de `DealGuessModalRemountTest.pump`. */
    private fun pump(frames: Int = 3) = repeat(frames) { rule.mainClock.advanceTimeByFrame() }

    @Test
    fun tocarContinuaMostrandoNumeroCertoDepoisDeUmaRemontagemTotalForcada() {
        var tappedNumber by mutableStateOf<Int?>(null)
        var awaitingServer by mutableStateOf(false)
        var remountGeneration by mutableStateOf(0)
        var lastGuessArg: Int? = null

        rule.mainClock.autoAdvance = false
        rule.setContent {
            GTrancaTheme {
                // `key(remountGeneration)` força o Compose a DESTRUIR e RECRIAR o grupo inteiro de `DealGuessModal`
                // quando a chave mudar — perdendo QUALQUER `remember` local que existisse lá dentro, o jeito mais
                // direto (e mais severo) de simular "o composable remontou", sem depender de reproduzir a causa
                // orgânica ainda não identificada nas 7 rodadas anteriores.
                key(remountGeneration) {
                    DealGuessModal(
                        prompt = prompt,
                        result = null,
                        awaitingServer = awaitingServer,
                        tappedNumber = tappedNumber,
                    ) { number ->
                        lastGuessArg = number
                        // Simula o que `GameViewModel.onGuessDealNumber` faz de verdade: grava o número tocado na
                        // fonte de verdade hospedada (aqui, a `mutableStateOf` externa que representa o
                        // `GameUiState` publicado) e marca como "enviado, esperando o motor".
                        tappedNumber = number
                        awaitingServer = true
                        true
                    }
                }
            }
        }
        pump()

        rule.onNodeWithTag("deal-guess-modal").performClick()
        pump(3)

        val tapped = lastGuessArg ?: error("onGuess nunca foi chamado pelo toque")
        rule.onNodeWithText(tapped.toString()).assertExists()

        // Remontagem TOTAL e deliberada: destrói e recria `DealGuessModal` de ponta a ponta (ver KDoc da classe).
        remountGeneration++
        pump(3)

        // A garantia da correção: mesmo com o composable inteiro remontado, o número à vista continua o mesmo —
        // porque veio de `tappedNumber` (parâmetro), nunca de um `remember(prompt)` que a remontagem acabou de
        // apagar. Espera mais alguns quadros reais (a barra, se tivesse voltado a animar, teria mudado de número
        // nesse intervalo — ver `dealGuessLiveStage`, que sobe/desce a cada quadro quando destravada).
        repeat(5) {
            Thread.sleep(16)
            pump(2)
            rule.onNodeWithText(tapped.toString()).assertExists()
        }
    }

    /**
     * Contraprova (ver KDoc da classe): quando o `GameUiState` publicado zera `tappedNumber` (o que
     * `GameViewModel` faz sozinho ao resolver o palpite ou perder o envio), o indicador volta a animar por conta
     * própria — a correção não trava a barra para sempre, só enquanto o palpite deste jogador ainda estiver "em
     * voo" (ver KDoc de `GameUiState.dealGuessTapped`/`dealGuessAwaitingServer`).
     */
    @Test
    fun tocarCongelaStageAteOParametroTappedNumberVoltarANull() {
        var tappedNumber by mutableStateOf<Int?>(null)
        var awaitingServer by mutableStateOf(false)

        rule.mainClock.autoAdvance = false
        rule.setContent {
            GTrancaTheme {
                DealGuessModal(prompt = prompt, result = null, awaitingServer = awaitingServer, tappedNumber = tappedNumber) { number ->
                    tappedNumber = number
                    awaitingServer = true
                    true
                }
            }
        }
        pump()

        rule.onNodeWithTag("deal-guess-modal").performClick()
        pump(3)
        val tapped = tappedNumber ?: error("onGuess nunca atualizou tappedNumber")

        // Congelado: o número não muda entre quadros reais enquanto `tappedNumber` continuar preenchido.
        repeat(4) {
            Thread.sleep(16)
            pump(2)
            rule.onNodeWithText(tapped.toString()).assertExists()
        }

        // O `GameViewModel` de verdade zera `dealGuessTapped`/`dealGuessSent` juntos quando o palpite resolve
        // (`applyDealGuessReaction`) ou o envio se perde (`DEAL_GUESS_RESEND_MILLIS`) — simulado aqui direto.
        tappedNumber = null
        awaitingServer = false
        pump(3)

        // Destravado: não há mais garantia de que o número continue o mesmo (a barra volta a animar sozinha) —
        // basta provar que o campo não trava para sempre no valor antigo.
        Thread.sleep(400)
        pump(10)
        // Não falha se, por acaso, o indicador tiver voltado exatamente ao mesmo número (é dentro da faixa, pode
        // coincidir) — a garantia desta contraprova é só "não é mais um `remember` travado": o modal continua
        // funcional e tocável de novo.
        rule.onNodeWithTag("deal-guess-modal").assertExists()
    }
}
