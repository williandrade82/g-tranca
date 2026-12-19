package com.gtranca.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.engine.BoosterDef
import com.gtranca.engine.Inventory
import com.gtranca.engine.Loadout
import com.gtranca.online.client.EconomyApi
import com.gtranca.ui.inventory.InventoryItem
import com.gtranca.ui.inventory.InventoryNotice
import com.gtranca.ui.inventory.InventoryUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class OnlineInventoryStatus { LOADING, READY, ERROR }

/**
 * Estado do grupo online do armário único do Inventário (docs/telas-app.md 3.18, §17.2/§18.5, 06/12/2026).
 * [inventory] reaproveita o mesmo [InventoryUi] do grupo local (saldo, caixa de descrição, aviso de 4ª
 * marcação/sem estoque) — só a fonte dos dados muda (a conta, nunca o aparelho). [locked] trava os nichos
 * online enquanto uma marcação está sendo gravada no servidor (§18.5: "evita duas marcações divergentes na
 * mesma conta").
 */
data class OnlineInventoryUi(
    val status: OnlineInventoryStatus = OnlineInventoryStatus.LOADING,
    val problem: OnlineProblem? = null,
    val inventory: InventoryUi = InventoryUi(),
    val locked: Boolean = false,
)

/**
 * §17.2/§18.5 (06/12/2026) grupo online do armário único do Inventário: lê o saldo/inventário e a marcação ATUAIS
 * da CONTA (nunca do aparelho) pela [economy], e grava cada marca/desmarca de volta nela (até 3 boosters distintos,
 * como [com.gtranca.ui.inventory.InventoryViewModel] faz localmente, mas aqui a fonte da verdade é o servidor).
 * Essa marcação é a que [OnlineBoosterSource] usa para pré-preencher o seletor (3.19 "Online") ao entrar numa mesa
 * online.
 *
 * Uma falha ao abrir mostra o aviso com *Tentar de novo* (sem travar o grupo local, docs/telas-app.md 3.18). Uma
 * falha ao marcar/desmarcar também avisa e **desfaz** a troca na tela (volta à última marcação confirmada pelo
 * servidor) — nunca deixa a tela mostrando uma marcação que o servidor não confirmou.
 */
class OnlineInventoryViewModel(
    private val account: OnlineAccount,
    private val economy: EconomyApi,
    private val catalog: List<BoosterDef>,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineInventoryUi(inventory = InventoryUi(items = catalog.map { InventoryItem(it, 0, false) })))
    val uiState: StateFlow<OnlineInventoryUi> = _uiState.asStateFlow()

    /** A última marcação que o servidor confirmou (para desfazer uma troca que falhou). */
    private var confirmedSelection: List<String> = emptyList()

    /** O estoque/saldo da última leitura (para validar uma marca/desmarca sem esperar o servidor responder). */
    private var lastQuantities: Map<String, Int> = emptyMap()

    init { load() }

    /** *Tentar de novo*: relê o saldo, o inventário e a marcação. */
    fun retry() = load()

    private fun load() {
        _uiState.update { it.copy(status = OnlineInventoryStatus.LOADING, problem = null) }
        viewModelScope.launch {
            runCatching {
                val state = account.callWith(economy) { api, guest -> api.economyState(guest.token, guest.id) }
                val loadout = account.callWith(economy) { api, guest -> api.boosterLoadout(guest.token, guest.id) }
                state to loadout
            }.fold(
                onSuccess = { (state, loadout) ->
                    lastQuantities = state.inventory
                    confirmedSelection = loadout.boosterIds
                    _uiState.update {
                        it.copy(
                            status = OnlineInventoryStatus.READY,
                            locked = false,
                            inventory = buildInventoryUi(state.inventory, state.balance, loadout.boosterIds, it.inventory.info),
                        )
                    }
                },
                onFailure = { e -> _uiState.update { it.copy(status = OnlineInventoryStatus.ERROR, problem = e.toEconomyProblemOrUnexpected()) } },
            )
        }
    }

    private fun buildInventoryUi(quantities: Map<String, Int>, balance: Long, selection: List<String>, info: String?, notice: InventoryNotice? = null) = InventoryUi(
        items = catalog.map { InventoryItem(it, quantities[it.id] ?: 0, it.id in selection) },
        balance = balance.toInventoryBalance(),
        notice = notice,
        info = info,
    )

    /**
     * Toque no CORPO de um nicho (docs/telas-app.md 3.18, 06/12/2026): só mostra a descrição, nunca marca — a
     * marcação é exclusividade do checkbox ([onToggle]). Ver a descrição das moedas continua valendo mesmo travado
     * ([OnlineInventoryUi.locked] só trava a MARCAÇÃO, nunca a descrição).
     */
    fun onItem(id: String) {
        if (_uiState.value.status != OnlineInventoryStatus.READY) return
        _uiState.update { it.copy(inventory = it.inventory.copy(info = id)) }
    }

    /** Toque no CHECKBOX de um nicho de booster: marca ou desmarca [id] na conta; a marca que não cabe (quarta, sem
     * estoque) só mostra o aviso, sem chamar o servidor. Enquanto a troca está em voo ([OnlineInventoryUi.locked]),
     * nenhuma outra chega a ser tentada. */
    fun onToggle(id: String) {
        val ui = _uiState.value
        if (ui.status != OnlineInventoryStatus.READY || ui.locked) return
        val inventory = Inventory(lastQuantities)
        val current = ui.inventory.items.filter { it.selected }.map { it.def.id }
        val next = Loadout.toggle(current, id, inventory, catalog)
        if (next == current) {
            val notice = if (Loadout.isSelectable(id, inventory, catalog)) InventoryNotice.MAX_SELECTED else InventoryNotice.NO_STOCK
            _uiState.update { it.copy(inventory = it.inventory.copy(notice = notice)) }
            return
        }
        _uiState.update {
            it.copy(
                locked = true,
                problem = null,
                inventory = it.inventory.copy(notice = null, items = selectItems(it.inventory.items, next)),
            )
        }
        viewModelScope.launch {
            runCatching { account.callWith(economy) { api, guest -> api.setBoosterLoadout(guest.token, guest.id, next) } }.fold(
                onSuccess = { dto ->
                    confirmedSelection = dto.boosterIds
                    _uiState.update { it.copy(locked = false, inventory = it.inventory.copy(items = selectItems(it.inventory.items, dto.boosterIds))) }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(
                            locked = false,
                            problem = e.toEconomyProblemOrUnexpected(),
                            inventory = it.inventory.copy(items = selectItems(it.inventory.items, confirmedSelection)),
                        )
                    }
                },
            )
        }
    }

    private fun selectItems(items: List<InventoryItem>, selection: List<String>) = items.map { it.copy(selected = it.def.id in selection) }
}

/** [com.gtranca.online.contracts.EconomyStateDto.balance] é `Long`; o armário usa `Int` (como a carteira local). */
private fun Long.toInventoryBalance(): Int = coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

private fun Throwable.toEconomyProblemOrUnexpected(): OnlineProblem =
    (this as? com.gtranca.online.client.OnlineException)?.toEconomyProblem() ?: OnlineProblem.UNEXPECTED
