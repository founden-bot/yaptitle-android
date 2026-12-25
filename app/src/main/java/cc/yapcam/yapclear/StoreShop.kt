package cc.yapcam.yapclear

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/** Pro from Google Play: a subscription with a yearly and monthly plan, or one payment for good. */
class StoreShop(context: Context) : Shop(context) {
    private class Ticket(val product: ProductDetails, val offer: String?)

    private var found = HashMap<String, ProductDetails>()
    private var answered = 0
    private val main = Handler(Looper.getMainLooper())

    private val client = BillingClient.newBuilder(context)
        .setListener { result, purchases ->
            main.post {
                when (result.responseCode) {
                    BillingResponseCode.OK -> purchases.orEmpty().forEach { take(it, said = true) }
                    BillingResponseCode.ITEM_ALREADY_OWNED -> owned(ask = true)
                    BillingResponseCode.USER_CANCELED -> Unit
                    else -> news = News.FAILED
                }
            }
        }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    override fun open() {
        if (client.isReady) { ask(); return }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                main.post { if (result.responseCode == BillingResponseCode.OK) ask() else unreachable = true }
            }
            override fun onBillingServiceDisconnected() = Unit
        })
    }

    private fun ask() {
        owned(ask = false)
        if (plans.isNotEmpty()) return
        answered = 0
        query(ProductType.SUBS, PRO)
        query(ProductType.INAPP, LIFETIME)
    }

    private fun query(type: String, id: String) {
        val one = QueryProductDetailsParams.Product.newBuilder().setProductId(id).setProductType(type).build()
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(one)).build()) { _, answer ->
            main.post {
                answer.productDetailsList.forEach { found[it.productId] = it }
                answered++
                plansOf(found[PRO], found[LIFETIME]).let { if (it.isNotEmpty()) plans = it }
                unreachable = answered >= 2 && plans.isEmpty()
            }
        }
    }

    private fun plansOf(sub: ProductDetails?, once: ProductDetails?): List<Plan> {
        val out = ArrayList<Plan>()
        for ((base, period) in listOf("yearly" to Period.YEAR, "monthly" to Period.MONTH)) {
            val offers = sub?.subscriptionOfferDetails.orEmpty().filter { it.basePlanId == base }
            val offer = offers.maxByOrNull { o ->
                o.pricingPhases.pricingPhaseList.filter { it.priceAmountMicros == 0L }.sumOf { days(it.billingPeriod) }
            } ?: continue
            val phases = offer.pricingPhases.pricingPhaseList
            val full = phases.last()
            out += Plan(
                period, full.formattedPrice, full.priceAmountMicros, full.priceCurrencyCode,
                phases.filter { it.priceAmountMicros == 0L }.sumOf { days(it.billingPeriod) },
                Ticket(sub!!, offer.offerToken),
            )
        }
        once?.oneTimePurchaseOfferDetailsList?.firstOrNull()?.let {
            out += Plan(Period.ONCE, it.formattedPrice, it.priceAmountMicros, it.priceCurrencyCode, 0, Ticket(once, it.offerToken))
        }
        return out
    }

    private fun days(period: String): Int = Regex("(\\d+)([DWMY])").findAll(period).sumOf {
        it.groupValues[1].toInt() * when (it.groupValues[2]) { "D" -> 1; "W" -> 7; "M" -> 30; else -> 365 }
    }

    override fun owned(ask: Boolean) {
        val all = ArrayList<Purchase>()
        var answers = 0
        var good = true
        for (type in listOf(ProductType.SUBS, ProductType.INAPP)) {
            client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { result, purchases ->
                main.post {
                    all += purchases
                    good = good && result.responseCode == BillingResponseCode.OK
                    if (++answers < 2) return@post
                    if (!good) { if (ask) news = News.FAILED; return@post }
                    val mine = all.filter { p -> p.products.any { it == PRO || it == LIFETIME } }
                    if (mine.none { it.purchaseState == Purchase.PurchaseState.PURCHASED }) {
                        library.own(false)
                        if (ask) news = if (mine.isEmpty()) News.NOTHING_FOUND else News.PENDING
                    } else mine.forEach { take(it, said = ask) }
                }
            }
        }
    }

    private fun take(p: Purchase, said: Boolean) {
        if (p.products.none { it == PRO || it == LIFETIME }) return
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED) { if (said) news = News.PENDING; return }
        library.own(true)
        if (said) news = News.BOUGHT
        if (!p.isAcknowledged) client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { }
    }

    override fun buy(activity: Activity, plan: Plan) {
        val ticket = plan.ticket as? Ticket ?: return
        val line = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(ticket.product)
            .apply { ticket.offer?.let { setOfferToken(it) } }.build()
        val result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(line)).build())
        if (result.responseCode != BillingResponseCode.OK && result.responseCode != BillingResponseCode.USER_CANCELED && result.responseCode != BillingResponseCode.ITEM_ALREADY_OWNED) {
            news = News.FAILED
        }
    }

    private companion object {
        const val PRO = "yapclear_pro"
        const val LIFETIME = "yapclear_pro_lifetime"
    }
}
