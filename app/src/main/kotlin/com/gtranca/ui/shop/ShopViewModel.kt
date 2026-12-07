package com.gtranca.ui.shop

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.data.ShopRepository
import com.gtranca.data.WalletRepository
import com.gtranca.engine.BoosterDef
import com.gtranca.engine.Shop
import com.gtranca.engine.ShopOffer
import com.gtranca.game.WriteQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Uma oferta da loja com o booster do catálogo que ela vende (§17.10). [offerIndex] é o índice que
 * `EconomyStore.buy`/`Shop.OFFERS.getOrNull(offerIndex)` usam de verdade; a Loja offline não compra pelo índice
 * (usa [offer] direto), então aqui fica `-1` (nunca lido). A Loja online ([com.gtranca.ui.online.OnlineShopViewModel])
 * preenche com o índice do servidor (`ShopOfferDto.index`, §18.7): nunca `List.indexOf(offer)`, que colidiria se um
 * administrador alterasse preço/quantidade a ponto de duas ofertas ficarem iguais.
 */
data class ShopItem(val offer: ShopOffer, val def: BoosterDef, val offerIndex: Int = -1) {
    /** Saldo depois da compra; negativo = não cobre. */
    fun balanceAfter(balance: Int): Int = Shop.balanceAfter(balance, offer)
}

/** Aviso da loja: a compra não passou (saldo) ou falhou (disco). */
enum class ShopNotice { INSUFFICIENT, FAILED }

data class ShopUi(
    /** Saldo de moedas; `null` enquanto lê. */
    val balance: Int? = null,
    val items: List<ShopItem> = emptyList(),
    /** A oferta do modal *Comprar booster* (docs/telas.md 4); `null` = modal fechado. */
    val selected: ShopItem? = null,
    val buying: Boolean = false,
    val notice: ShopNotice? = null,
) {
    /** §17.10 a compra só vale com saldo que cobre o valor (pode zerar, nunca negativar). */
    val canBuy: Boolean get() = selected != null && balance != null && selected.balanceAfter(balance) >= 0 && !buying
}

/** §17.10 Loja: lista as ofertas, abre o modal de compra e compra pelo [ShopRepository] (na fila de gravações). */
class ShopViewModel(
    wallet: WalletRepository,
    private val shop: ShopRepository,
    catalog: List<BoosterDef>,
    private val writes: WriteQueue,
    offers: List<ShopOffer> = Shop.OFFERS,
) : ViewModel() {
    private val items = offers.mapNotNull { offer -> catalog.firstOrNull { it.id == offer.boosterId }?.let { ShopItem(offer, it) } }
    private val selected = MutableStateFlow<ShopItem?>(null)
    private val buying = MutableStateFlow(false)
    private val notice = MutableStateFlow<ShopNotice?>(null)
    private val balance: StateFlow<Int?> = wallet.wallet.map<com.gtranca.engine.Wallet, Int?> { it.balance }.catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val state: StateFlow<ShopUi> = combine(
        balance,
        selected,
        buying,
        notice,
    ) { balance, selected, buying, notice ->
        ShopUi(balance, items, selected, buying, notice)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ShopUi(items = items))

    init {
        // Uma compra interrompida (o app caiu depois do débito) termina ao abrir a loja.
        viewModelScope.launch { writes.run { shop.recoverPending() } }
    }

    /** Toque numa oferta: abre o modal *Comprar booster*. */
    fun onOffer(item: ShopItem) {
        notice.value = null
        selected.value = item
    }

    /**
     * §17.10 (docs/telas-app.md 3.18, 06/12/2026): abre o modal *Comprar booster* para [boosterId], já no menor
     * pacote (×1) — chamado pelo botão **Comprar +** do Inventário com o booster em vista, nunca mais por uma
     * grade de ofertas própria.
     */
    fun openBooster(boosterId: String) {
        items.filter { it.def.id == boosterId }.minByOrNull { it.offer.quantity }?.let { onOffer(it) }
    }

    fun onCancel() {
        if (!buying.value) selected.value = null
    }

    /** Confirma a compra aberta no modal; sem saldo, ou com uma compra em andamento, não faz nada. */
    fun onBuy() {
        val item = selected.value ?: return
        val current = balance.value ?: return
        if (buying.value || item.balanceAfter(current) < 0) return
        buying.value = true
        viewModelScope.launch {
            var done = false
            val ok = writes.run { done = shop.purchase(item.offer) }
            buying.value = false
            when {
                !ok -> notice.value = ShopNotice.FAILED
                !done -> notice.value = ShopNotice.INSUFFICIENT
                else -> {
                    notice.value = null
                    selected.value = null
                }
            }
        }
    }
}
