package com.faire.pdp.producers.suggested_orders

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.times
import com.faire.core.protos.formatWindow
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat.SHORT_DATE_WITH_YEAR
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.pdp.PdpSetting.PDP_VARIANT_ON_PDP_UPSELLS_261020
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrder
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductView.Listing
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput.VariantUpsellEligibility
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.IDENTICAL_OPTION_SET
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.NOTHING_ORDERABLE
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.NOTHING_RESOLVED
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.PRODUCT_CUSTOMIZABLE
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSuppression.TOO_FEW_FOR_SALE
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSectionMetric
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrdersSuppressionMetric
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.PosInventory
import com.faire.proto.data.SuggestedOrder
import com.faire.proto.data.SuggestedOrderOption
import com.faire.proto.data.SuggestedOrderOptionGroup
import com.faire.proto.data.SuggestedOrdersSection
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType.PREVIOUSLY_ORDERED
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType.VARIANT_UPSELL
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Assembles the suggested orders section shared by the monolith and the Layout PDP graphs: one
 * [SuggestedOrder] per previous order of the product, newest first, or for a retailer who has not
 * ordered it, one variant upsell card from its ranked options.
 *
 * Each section's experiment is recorded via `settingsToAssignOnPageView` only when its module
 * would be shown (non-empty suggestions after reconciliation). Control still loads and records but
 * does not return the section; treatment returns it. This producer is also gated on the data-loading toggle rolled out
 * ahead of the experiment, as are the history, product-view, and POS loads, so a retailer outside
 * that ramp, without history or a product view, or whose past orders all fail to resolve or cannot
 * be added, gets neither assignment nor a section.
 *
 * A card carries no customization answers, so a product with customizations gets no section rather
 * than cards that would quietly re-order it without them.
 *
 * Each order is resolved into the rows the client would add to cart, so a previously ordered
 * prepack becomes one row rather than a row per member, and the rows are split into groups by the
 * minimum each has to meet. An order whose lines all fail to resolve, or whose every remaining row
 * is unorderable, is dropped rather than priced as a card that cannot be added. A card that still
 * has one addable row keeps the others so the client can grey them out from the availability it
 * already reads off `PdpProduct.options`.
 *
 * The summary describes the order as placed, so only the groups the sheet prefills from, and the
 * totals pricing them, are reconciled against today's stock and minimums. Totals omit unorderable
 * rows so they match what add-to-cart would charge.
 *
 * Every string on the section is written here rather than left for each client to word, down to the
 * order date, which carries its year the whole time so that two cards of the same product are never
 * told apart by a year only one of them shows.
 *
 * Totals are built to match what the cart charges: converted into the retailer's currency, then
 * discounted by the product's own promos over each cart line. Promos the brand or Faire funds
 * across a whole order are left out, since they turn on a total this card does not know.
 *
 * `disabledReason` is deliberately left unset: clients fall back to the availability they already
 * read from `PdpProduct.options`. Identical option-sets collapse to the most recent order before
 * the cap is applied, so two indistinguishable cards do not take two slots. The rest of the
 * eligibility matrix follows in its own changes.
 */
@Singleton
class SuggestedOrdersSectionProducer @Inject internal constructor(
    private val dateFormatter: DateFormatter,
    private val moneyChanger: MoneyChanger,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val suggestedOrderSummaryFormatter: SuggestedOrderSummaryFormatter,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        productToken: Token<PRODUCT>,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
        productOrderHistory: ProductOrderHistory?,
        promoProductData: Set<ProductData>,
        retailerCartQuantities: Result<RetailerCartQuantities?>,
        retailerPosOnHand: RetailerPosOnHand?,
        suggestedOrdersProductView: SuggestedOrdersProductView?,
        variantUpsellRanking: Result<VariantUpsellRanking?>,
    ): SuggestedOrdersSectionOutput {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return SuggestedOrdersSectionOutput.NONE
        if (!settings.get(retailerSessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727)) {
            return SuggestedOrdersSectionOutput.NONE
        }

        val productView = suggestedOrdersProductView ?: return SuggestedOrdersSectionOutput.NONE
        val previousOrders = productOrderHistory?.orders
        val ranking = variantUpsellRanking.getOrNull()
        if (previousOrders.isNullOrEmpty() && ranking == null) return SuggestedOrdersSectionOutput.NONE

        val cardInputs = CardInputs(
            productView = productView,
            retailerCartQuantities = retailerCartQuantities.getOrNull(),
            retailerPosOnHand = retailerPosOnHand,
            currency = userSessionCurrencyProvider.get(),
            promo = brandProductPromoPriceCalculator?.let { calculator ->
                promoProductData.singleOrNull()?.let { product -> ProductPromo(calculator, product) }
            },
        )
        if (previousOrders.isNullOrEmpty()) {
            return variantUpsellSection(
                retailerSessionData = retailerSessionData,
                productToken = productToken,
                ranking = ranking,
                cardInputs = cardInputs,
            )
        }

        val distinctOrders = SuggestedOrdersDeduper.mostRecentDistinct(previousOrders)
        repeat(previousOrders.size - distinctOrders.size) {
            SuggestedOrdersSuppressionMetric.record(IDENTICAL_OPTION_SET, PREVIOUSLY_ORDERED)
        }

        val sectionSpec = SectionSpec(
            type = PREVIOUSLY_ORDERED,
            title = stringTranslator.get("pdp.suggested_orders.section_title"),
            hasEnoughOrderable = { it.isNotEmpty() },
        )
        val suggestedOrders = distinctOrders
            .asSequence()
            .take(settings.get(QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP))
            .mapNotNull { previousOrder -> toSuggestedOrder(previousOrder, sectionSpec, cardInputs) }
            .toList()
        if (suggestedOrders.isEmpty()) return SuggestedOrdersSectionOutput.NONE
        if (productView.hasCustomizations) {
            SuggestedOrdersSuppressionMetric.record(PRODUCT_CUSTOMIZABLE, PREVIOUSLY_ORDERED)
            return SuggestedOrdersSectionOutput.NONE
        }

        val inTreatment = settings.get(retailerSessionData, QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715)
        return SuggestedOrdersSectionOutput(
            section = if (inTreatment) section(sectionSpec, suggestedOrders, cardInputs) else null,
            settingToAssign = QUICK_ADD_PREVIOUS_QUANTITIES_VARIANTS_260715,
        )
    }

    private fun variantUpsellSection(
        retailerSessionData: RetailerSessionData,
        productToken: Token<PRODUCT>,
        ranking: VariantUpsellRanking?,
        cardInputs: CardInputs,
    ): SuggestedOrdersSectionOutput {
        val productView = cardInputs.productView
        val rankedOptions = ranking ?: return SuggestedOrdersSectionOutput.NONE
        val suggestedRows = VariantUpsellRowResolver.rowsFor(rankedOptions, productView, cardInputs.retailerCartQuantities)
        if (suggestedRows == null) {
            SuggestedOrdersSuppressionMetric.record(TOO_FEW_FOR_SALE, VARIANT_UPSELL)
            return SuggestedOrdersSectionOutput.NONE
        }
        if (productView.hasCustomizations) {
            SuggestedOrdersSuppressionMetric.record(PRODUCT_CUSTOMIZABLE, VARIANT_UPSELL)
            return SuggestedOrdersSectionOutput.NONE
        }

        val sectionSpec = SectionSpec(
            type = VARIANT_UPSELL,
            title = stringTranslator.get("pdp.suggested_orders.variant_upsell.section_title"),
            hasEnoughOrderable = { VariantUpsellRowResolver.hasEnoughSuggested(it) },
        )
        val suggestedOrder = toSuggestedOrder(
            title = null,
            orderedRows = suggestedRows,
            section = sectionSpec,
            cardInputs = cardInputs,
        ) ?: return SuggestedOrdersSectionOutput.NONE

        val inTreatment = settings.get(retailerSessionData, PDP_VARIANT_ON_PDP_UPSELLS_261020)
        return SuggestedOrdersSectionOutput(
            section = if (inTreatment) section(sectionSpec, listOf(suggestedOrder), cardInputs) else null,
            settingToAssign = PDP_VARIANT_ON_PDP_UPSELLS_261020,
            variantUpsellEligibility = VariantUpsellEligibility(productToken = productToken, isShown = inTreatment),
        )
    }

    private fun section(
        sectionSpec: SectionSpec,
        suggestedOrders: List<SuggestedOrder>,
        cardInputs: CardInputs,
    ): SuggestedOrdersSection {
        SuggestedOrdersSectionMetric.record(sectionSpec.type)

        return SuggestedOrdersSection(
            title = sectionSpec.title,
            suggestedOrders = suggestedOrders,
            pos = cardInputs.retailerPosOnHand?.productOnHand(),
            sectionType = sectionSpec.type,
        )
    }

    private fun toSuggestedOrder(
        previousOrder: PreviousOrder,
        sectionSpec: SectionSpec,
        cardInputs: CardInputs,
    ): SuggestedOrder? {
        val orderedRows = SuggestedOrderRowResolver.rowsFor(previousOrder.items, cardInputs.productView)
        if (orderedRows.isEmpty()) {
            SuggestedOrdersSuppressionMetric.record(NOTHING_RESOLVED, PREVIOUSLY_ORDERED)
            return null
        }

        return toSuggestedOrder(
            title = dateFormatter.format(previousOrder.orderedAt, SHORT_DATE_WITH_YEAR),
            orderedRows = orderedRows,
            section = sectionSpec,
            cardInputs = cardInputs,
        )
    }

    private fun toSuggestedOrder(
        title: String?,
        orderedRows: List<SuggestedOrderRow>,
        section: SectionSpec,
        cardInputs: CardInputs,
    ): SuggestedOrder? {
        val productView = cardInputs.productView
        val orderedGroups = SuggestedOrderOptionGroupsResolver.resolve(orderedRows, productView, section.title)
        val reconciledGroups = orderedGroups.map { group ->
            val reconciled = reconcileSuggested(group, cardInputs, section.type)
            group.copy(rows = reconciled.map { it.row }) to reconciled
        }
        val orderableRows = reconciledGroups.flatMap { it.second }.orderableRows().suggested()
        if (!section.hasEnoughOrderable(orderableRows)) {
            SuggestedOrdersSuppressionMetric.record(NOTHING_ORDERABLE, section.type)
            return null
        }

        val groups = reconciledGroups.map { it.first }
        val lines = SuggestedOrderLineResolver.linesFor(orderableRows, productView)
        val currency = cardInputs.currency
        val suggestedGroups = orderedGroups.map { it.copy(rows = it.rows.suggested()) }

        return SuggestedOrder(
            images = LastOrderImageResolver.resolve(
                orderedOptionImages = suggestedGroups.flatMap { it.rows }.map { it.listing.images },
                productImages = productView.productImages,
            ),
            title = title,
            orderSummary = suggestedOrderSummaryFormatter.format(suggestedGroups),
            orderTotal = total(lines, currency) { line -> wholesaleLineTotal(line, currency, cardInputs.promo) },
            msrpTotal = total(lines, currency) { line ->
                line.listing.retailPrice?.let { moneyChanger.convert(it, currency) * line.quantity }
            },
            optionGroups = groups.map { group ->
                SuggestedOrderOptionGroup(
                    title = group.title,
                    minimumOrderQuantity = minimumOrderQuantityLabel(group.minimumOrderQuantity),
                    options = group.rows.map {
                        toSuggestedOrderOption(it, cardInputs.retailerPosOnHand, productView.productName)
                    },
                )
            },
        )
    }

    private fun reconcileSuggested(
        group: SuggestedOrderOptionGroupSpec,
        cardInputs: CardInputs,
        sectionType: SuggestedOrdersSectionType,
    ): List<ReconciledSuggestedOrderRow> {
        val reconciled = SuggestedOrderReconciler.reconcile(
            rows = group.rows.suggested(),
            groupMinimumOrderQuantity = group.minimumOrderQuantity,
            productView = cardInputs.productView,
            sectionType = sectionType,
            retailerCartQuantities = cardInputs.retailerCartQuantities.takeIf { sectionType == VARIANT_UPSELL },
        ).iterator()

        return group.rows.map { row ->
            if (row.isSuggested) reconciled.next() else ReconciledSuggestedOrderRow(row = row, unorderableReason = null)
        }
    }

    private val SuggestedOrderRow.isSuggested: Boolean get() = quantity > 0L

    private fun List<SuggestedOrderRow>.suggested(): List<SuggestedOrderRow> = filter { it.isSuggested }

    /**
     * Clients render the minimum as it arrives, so the number a group was reconciled against is
     * spelled out here rather than left for each of them to word.
     */
    private fun minimumOrderQuantityLabel(count: Long?): String? = count?.let {
        stringTranslator.get("pdp.suggested_orders.minimum_order_quantity", mapOf("count" to it))
    }

    private fun toSuggestedOrderOption(
        row: SuggestedOrderRow,
        retailerPosOnHand: RetailerPosOnHand?,
        productName: String,
    ): SuggestedOrderOption = SuggestedOrderOption(
        optionToken = row.listing.tokenId,
        title = row.listing.displayName.takeIf { it.isNotBlank() } ?: productName,
        quantity = row.quantity.toInt(),
        pos = row.posOnHand(retailerPosOnHand),
        preorderText = row.listing.preorderShippingWindow?.let { window ->
            stringTranslator.get(
                "pdp.suggested_orders.preorder_ships",
                mapOf("date" to dateFormatter.formatWindow(window)),
            )
        },
    )

    /** The header sits above every card, so it counts variants no card happens to suggest. */
    private fun RetailerPosOnHand.productOnHand(): PosInventory = PosInventory(
        type = posType,
        quantity = onHandByProductOptionToken.values.sumOf { it.coerceAtLeast(0L) }.toPosQuantity(),
    )

    /** Absent rather than zero for an unmatched row, so it shows no count rather than none held. */
    private fun SuggestedOrderRow.posOnHand(retailerPosOnHand: RetailerPosOnHand?): PosInventory? {
        val onHandByProductOptionToken = retailerPosOnHand?.onHandByProductOptionToken ?: return null
        val onHand = listing.posVariantTokens().mapNotNull { onHandByProductOptionToken[it] }
        if (onHand.isEmpty()) return null

        return PosInventory(
            type = retailerPosOnHand.posType,
            quantity = onHand.sumOf { it.coerceAtLeast(0L) }.toPosQuantity(),
        )
    }

    /**
     * A pack's own token is in no POS inventory, and what the retailer holds of one is its units
     * loose in their shop, so a pack counts its members unweighted by its ratio: a 1-2-1 S-M-L
     * pack against four small, no medium and two large reads as six.
     */
    private fun Listing.posVariantTokens(): Set<Token<PRODUCT_OPTION>> = when (this) {
        is Listing.Option -> setOf(token)
        is Listing.Prepack -> memberQuantities.keys
    }

    private fun Long.toPosQuantity(): Int = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    /** Null rather than zero when nothing on the order is priced, so the card shows no total. */
    private fun total(
        lines: List<SuggestedOrderLine>,
        currency: CurrencyUnit,
        lineTotal: (SuggestedOrderLine) -> FaireMoney?,
    ): FaireMoney? {
        val pricedLines = lines.mapNotNull(lineTotal)
        if (pricedLines.isEmpty()) return null

        return pricedLines.sumByFaireMoney(currency) { it }
    }

    private fun wholesaleLineTotal(
        line: SuggestedOrderLine,
        currency: CurrencyUnit,
        promo: ProductPromo?,
    ): FaireMoney? {
        val unitPrice = moneyChanger.convert(line.listing.wholesalePrice ?: return null, currency)
        val discounted = promo?.calculator
            ?.calculateProductOptionPromoPrice(
                product = promo.product,
                price = unitPrice,
                targetCurrency = currency,
                quantity = line.quantity,
            )
            ?.discountedItemPrice

        return discounted ?: unitPrice * line.quantity
    }

    /**
     * The product's own promos, ready to price any of its listings. Absent when the retailer
     * qualifies for none, which is also what a logged-out session resolves to.
     */
    private class ProductPromo(
        val calculator: BrandProductPromoPriceCalculator,
        val product: ProductData,
    )

    private class CardInputs(
        val productView: SuggestedOrdersProductView,
        val retailerCartQuantities: RetailerCartQuantities?,
        val retailerPosOnHand: RetailerPosOnHand?,
        val currency: CurrencyUnit,
        val promo: ProductPromo?,
    )

    private class SectionSpec(
        val type: SuggestedOrdersSectionType,
        val title: String,
        val hasEnoughOrderable: (List<SuggestedOrderRow>) -> Boolean,
    )
}
