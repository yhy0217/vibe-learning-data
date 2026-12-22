package com.faire.carts.cart_markdown

import com.faire.carts.CartSetting.ENABLE_CART_ITEM_PRICE_DROP_BRAZE_EVENT_261209
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.compareTo
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.money.MoneyChanger
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

private const val SCAN_LOOKBACK_HOURS = 1
private const val ENQUEUE_CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class CartMarkdownSignalService @Inject constructor(
    private val cartMarkdownSignalsProvider: CartMarkdownSignalsDynamoProvider,
    private val cartReader: CartMarkdownCartReader,
    private val cartItemPriceDropBrazeEventSender: CartItemPriceDropBrazeEventSender,
    private val moneyChanger: MoneyChanger,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val clock: Clock,
) {
    fun enqueueBrazeEvents() {
        val now = clock.currentDateTime().withZone(DateTimeZone.UTC)
        val detectedAtRange = DateTimeRange(now.minusHours(SCAN_LOOKBACK_HOURS), now)
        cartMarkdownSignalsProvider.getRetailersWithSignals(detectedAtRange)
            .chunked(ENQUEUE_CHUNK_SIZE)
            .forEach { retailerTokens ->
                val enabledByRetailer = settings.batchRead(
                    retailerTokens.toSet(),
                    ENABLE_CART_ITEM_PRICE_DROP_BRAZE_EVENT_261209,
                )
                val jobs = retailerTokens
                    .filter { enabledByRetailer[it] == true }
                    .map { SendCartMarkdownBrazeEventsJob(it, detectedAtRange.startDate, detectedAtRange.endDate) }
                if (jobs.isNotEmpty()) {
                    jobPublisher.publishInBatch(jobs)
                }
            }
    }

    fun sendBrazeEventsForRetailer(retailerToken: Token<RETAILER>, detectedAtRange: DateTimeRange) {
        if (!settings.get(retailerToken, ENABLE_CART_ITEM_PRICE_DROP_BRAZE_EVENT_261209)) return
        val signals = cartMarkdownSignalsProvider.getSignalsForRetailer(retailerToken, detectedAtRange)
        if (signals.isEmpty()) return
        val liveCart = cartReader.getLiveCart(retailerToken, signals.map { it.value.cartItemToken }) ?: return

        val drops = signals.mapNotNull { signal ->
            liveCart.itemsByToken[signal.value.cartItemToken]
                ?.takeIf { isStillAtDetectedDrop(signal, it) }
                ?.let { signal to it }
        }
        if (drops.isEmpty()) return

        val brandTokens = drops.mapToSet { (_, liveItem) -> liveItem.brandToken }
        check(brandTokens.size == 1) {
            "Cart markdown signals for retailer $retailerToken span brands $brandTokens; " +
                "the cart_markdown_signals DAG must keep only the top brand per retailer"
        }

        val items = drops.map { (signal, liveItem) ->
            CartItemPriceDropEventItem(
                productToken = liveItem.productToken,
                productOptionToken = signal.productOptionToken,
                cartAddPrice = moneyOf(signal.value.cartAddPriceCents, signal.value.priceCurrency),
                savings = moneyChanger.convert(
                    moneyOf(signal.value.savingsCents, signal.value.priceCurrency),
                    liveCart.retailerCurrency,
                ),
            )
        }.sortedByDescending { it.savings.amountCents }

        cartItemPriceDropBrazeEventSender.compileAndSendForRetailer(
            retailerToken = retailerToken,
            eventParameters = CartItemPriceDropEventParameters(
                retailerToken = retailerToken,
                brandName = drops.first().second.brandName,
                items = items,
            ),
        )
    }

    private fun isStillAtDetectedDrop(signal: CartMarkdownSignal, liveItem: CartMarkdownLiveCartItem): Boolean {
        val livePrice = liveItem.liveWholesalePrice
        return liveItem.productOptionToken == signal.productOptionToken &&
            liveItem.addedToCartAt.toDynamoPrecision().isEqual(signal.value.cartAddedAt.toDynamoPrecision()) &&
            livePrice.currencyUnit() == signal.value.priceCurrency &&
            livePrice <= moneyOf(signal.value.currentPriceCents, signal.value.priceCurrency) &&
            livePrice < moneyOf(signal.value.cartAddPriceCents, signal.value.priceCurrency)
    }

    private fun DateTime.toDynamoPrecision(): DateTime = withMillisOfSecond(0)
}
