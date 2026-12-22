package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.BELOW_MINIMUM_ORDER_QUANTITY
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.COERCED_TO_AVAILABLE_UNITS
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.OPTION_NOT_INDIVIDUALLY_ORDERABLE
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.OPTION_NOT_PURCHASABLE
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.RAISED_TO_MINIMUM_ORDER_QUANTITY
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.RAISED_TO_WHOLE_CASE
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.STYLE_BELOW_MINIMUM_ORDER_QUANTITY
import com.faire.pdp.producers.suggested_orders.SuggestedOrderReconciler.reconcile
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric.Labels.DRIFT
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric.Labels.SECTION_TYPE
import com.faire.proto.data.Product.SellingMethod
import com.faire.proto.data.Product.SellingMethod.PER_STYLE_MOQ
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType.PREVIOUSLY_ORDERED
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType.VARIANT_UPSELL
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrderReconcilerTest {
    @BeforeEach
    fun clearRecordedMetrics() {
        RecordedMetrics.clear()
    }

    @Test
    fun `keeps the ordered quantity when the option can still be ordered in full`() {
        val quantity = reconcileQuantity(orderedQuantity = 4L, availableUnits = 10L, minimumOrderQuantity = 2L)

        assertThat(quantity).isEqualTo(4L)
        assertThatNoDriftRecorded()
    }

    @Test
    fun `keeps the ordered quantity when the option is not inventory tracked`() {
        val quantity = reconcileQuantity(orderedQuantity = 500L, availableUnits = null, minimumOrderQuantity = 2L)

        assertThat(quantity).isEqualTo(500L)
        assertThatNoDriftRecorded()
    }

    @Test
    fun `coerces the quantity down to the units left when stock still covers the minimum`() {
        val quantity = reconcileQuantity(orderedQuantity = 8L, availableUnits = 5L, minimumOrderQuantity = 2L)

        assertThat(quantity).isEqualTo(5L)
        assertThatDriftRecorded(COERCED_TO_AVAILABLE_UNITS)
    }

    /**
     * The coerced quantity is what the retailer adds to cart, so it has to clear the minimum
     * itself; coercing exactly to the minimum is the smallest orderable suggestion.
     */
    @Test
    fun `coerces down to the minimum order quantity when that is all the stock left`() {
        val quantity = reconcileQuantity(orderedQuantity = 8L, availableUnits = 2L, minimumOrderQuantity = 2L)

        assertThat(quantity).isEqualTo(2L)
        assertThatDriftRecorded(COERCED_TO_AVAILABLE_UNITS)
    }

    @Test
    fun `treats an option with no minimum as orderable down to a single unit`() {
        val quantity = reconcileQuantity(orderedQuantity = 8L, availableUnits = 1L, minimumOrderQuantity = null)

        assertThat(quantity).isEqualTo(1L)
        assertThatDriftRecorded(COERCED_TO_AVAILABLE_UNITS)
    }

    /**
     * A pack's stock is counted in whole packs, so coercing it leaves the ratio the retailer
     * ordered intact rather than trimming one member.
     */
    @Test
    fun `coerces a prepack row down to the packs left`() {
        val reconciled = reconcile(
            rows = listOf(prepackRow(orderedPacks = 5L, availablePacks = 2L)),
            groupMinimumOrderQuantity = null,
            productView = productView(),
            sectionType = PREVIOUSLY_ORDERED,
            retailerCartQuantities = null,
        )

        assertThat(reconciled.single().row.quantity).isEqualTo(2L)
        assertThatDriftRecorded(COERCED_TO_AVAILABLE_UNITS)
    }

    /**
     * Below the minimum nothing we could suggest is orderable, so the quantity is left for the
     * client to mark unavailable from the availability it already has.
     */
    @Test
    fun `leaves the quantity alone when too little stock is left to meet the minimum`() {
        val quantity = reconcileQuantity(orderedQuantity = 8L, availableUnits = 1L, minimumOrderQuantity = 2L)

        assertThat(quantity).isEqualTo(8L)
        assertThatDriftRecorded(BELOW_MINIMUM_ORDER_QUANTITY)
    }

    @Test
    fun `leaves the quantity alone when the option is out of stock`() {
        val quantity = reconcileQuantity(orderedQuantity = 8L, availableUnits = 0L, minimumOrderQuantity = null)

        assertThat(quantity).isEqualTo(8L)
        assertThatDriftRecorded(BELOW_MINIMUM_ORDER_QUANTITY)
    }

    @Test
    fun `leaves the quantity alone when the option is no longer for sale`() {
        val quantity = reconcileQuantity(
            orderedQuantity = 8L,
            availableUnits = 10L,
            minimumOrderQuantity = 2L,
            isPurchasable = false,
        )

        assertThat(quantity).isEqualTo(8L)
        assertThatDriftRecorded(OPTION_NOT_PURCHASABLE)
    }

    @Test
    fun `counts an option that is neither purchasable nor in stock only as not purchasable`() {
        reconcileQuantity(
            orderedQuantity = 8L,
            availableUnits = 0L,
            minimumOrderQuantity = 2L,
            isPurchasable = false,
        )

        assertThat(recordedDrifts()).containsExactly(OPTION_NOT_PURCHASABLE)
    }

    /**
     * The option is published and in stock, so nothing else here would stop it, but its style has
     * moved to prepacks and the cart would reject it on its own.
     */
    @Test
    fun `leaves the quantity alone when the option can only be bought inside a prepack`() {
        val quantity = reconcileQuantity(
            orderedQuantity = 8L,
            availableUnits = 10L,
            minimumOrderQuantity = 2L,
            isNotForIndividualSale = true,
        )

        assertThat(quantity).isEqualTo(8L)
        assertThatDriftRecorded(OPTION_NOT_INDIVIDUALLY_ORDERABLE)
    }

    @Test
    fun `returns an unorderable reason only when the row cannot be added`() {
        assertThat(
            reconcileRow(orderedQuantity = 4L, availableUnits = 10L, minimumOrderQuantity = 2L).unorderableReason,
        ).isNull()
        assertThat(
            reconcileRow(
                orderedQuantity = 8L,
                availableUnits = 10L,
                minimumOrderQuantity = 2L,
                isPurchasable = false,
            ).unorderableReason,
        ).isEqualTo(OPTION_NOT_PURCHASABLE)
        assertThat(
            reconcileRow(
                orderedQuantity = 8L,
                availableUnits = 10L,
                minimumOrderQuantity = 2L,
                isNotForIndividualSale = true,
            ).unorderableReason,
        ).isEqualTo(OPTION_NOT_INDIVIDUALLY_ORDERABLE)
        assertThat(
            reconcileRow(orderedQuantity = 8L, availableUnits = 1L, minimumOrderQuantity = 2L).unorderableReason,
        ).isEqualTo(BELOW_MINIMUM_ORDER_QUANTITY)
    }

    @Test
    fun `raises the quantity to a minimum the brand has raised since the order`() {
        val quantity = reconcileQuantity(orderedQuantity = 3L, availableUnits = 100L, minimumOrderQuantity = 6L)

        assertThat(quantity).isEqualTo(6L)
        assertThatDriftRecorded(RAISED_TO_MINIMUM_ORDER_QUANTITY)
    }

    /** Raising to the minimum only to come back down under it would suggest an unorderable row. */
    @Test
    fun `leaves the quantity alone when the raised minimum is more than the stock left`() {
        val quantity = reconcileQuantity(orderedQuantity = 3L, availableUnits = 4L, minimumOrderQuantity = 6L)

        assertThat(quantity).isEqualTo(3L)
        assertThatDriftRecorded(BELOW_MINIMUM_ORDER_QUANTITY)
    }

    /**
     * The style's sizes meet the minimum between them, so raising one size to it would multiply
     * the order. The group the row lands in carries that number for the client instead.
     */
    @Test
    fun `does not raise an open-sizing row to a minimum its style meets together`() {
        val small = openSizingRow(orderedQuantity = 3L, availableUnits = 100L, minimumOrderQuantity = 6L)
        val large = openSizingRow(orderedQuantity = 3L, availableUnits = 100L, minimumOrderQuantity = 6L)

        val reconciled = reconcile(
            rows = listOf(small, large),
            groupMinimumOrderQuantity = 6L,
            productView = openSizingView(),
            sectionType = PREVIOUSLY_ORDERED,
            retailerCartQuantities = null,
        )

        assertThat(reconciled.map { it.row.quantity }).containsExactly(3L, 3L)
        assertThatNoDriftRecorded()
    }

    /**
     * Two units is under the style's six, but a size is only ever held to a single unit of its
     * own, so it coerces to what is left instead of being called unorderable. Its style still
     * clears six between them, so the group leaves that coercion standing.
     */
    @Test
    fun `holds an open-sizing row to a single unit of stock rather than its style minimum`() {
        val small = openSizingRow(orderedQuantity = 3L, availableUnits = 2L, minimumOrderQuantity = 6L)
        val large = openSizingRow(orderedQuantity = 6L, availableUnits = 100L, minimumOrderQuantity = 6L)

        val reconciled = reconcile(
            rows = listOf(small, large),
            groupMinimumOrderQuantity = 6L,
            productView = openSizingView(),
            sectionType = PREVIOUSLY_ORDERED,
            retailerCartQuantities = null,
        )

        assertThat(reconciled.map { it.row.quantity }).containsExactly(2L, 6L)
        assertThatDriftRecorded(COERCED_TO_AVAILABLE_UNITS)
    }

    @Test
    fun `rounds the quantity up to a whole case when the brand has changed the case size`() {
        val quantity = reconcileQuantity(
            orderedQuantity = 6L,
            availableUnits = 100L,
            minimumOrderQuantity = null,
            caseSize = 4L,
        )

        assertThat(quantity).isEqualTo(8L)
        assertThatDriftRecorded(RAISED_TO_WHOLE_CASE)
    }

    @Test
    fun `leaves a quantity that is already a whole number of cases alone`() {
        val quantity = reconcileQuantity(
            orderedQuantity = 8L,
            availableUnits = 100L,
            minimumOrderQuantity = null,
            caseSize = 4L,
        )

        assertThat(quantity).isEqualTo(8L)
        assertThatNoDriftRecorded()
    }

    /** Rounding after the minimum keeps a minimum that is not itself a whole case on one. */
    @Test
    fun `rounds up past a raised minimum that does not land on a case`() {
        val quantity = reconcileQuantity(
            orderedQuantity = 3L,
            availableUnits = 100L,
            minimumOrderQuantity = 6L,
            caseSize = 4L,
        )

        assertThat(quantity).isEqualTo(8L)
        assertThatDriftRecorded(RAISED_TO_MINIMUM_ORDER_QUANTITY)
        assertThatDriftRecorded(RAISED_TO_WHOLE_CASE)
    }

    /** The part case at the end of the stock cannot be bought, so it is not suggested either. */
    @Test
    fun `coerces down to the whole cases the stock covers`() {
        val quantity = reconcileQuantity(
            orderedQuantity = 12L,
            availableUnits = 10L,
            minimumOrderQuantity = null,
            caseSize = 4L,
        )

        assertThat(quantity).isEqualTo(8L)
        assertThatDriftRecorded(COERCED_TO_AVAILABLE_UNITS)
    }

    @Test
    fun `leaves the quantity alone when the stock cannot cover a single case`() {
        val quantity = reconcileQuantity(
            orderedQuantity = 8L,
            availableUnits = 3L,
            minimumOrderQuantity = null,
            caseSize = 4L,
        )

        assertThat(quantity).isEqualTo(8L)
        assertThatDriftRecorded(BELOW_MINIMUM_ORDER_QUANTITY)
    }

    /** An option carries the product's minimum unless the catalog gave it one of its own. */
    @Test
    fun `raises the quantity to the product's minimum when the option carries none`() {
        val quantity = reconcileQuantity(
            orderedQuantity = 3L,
            availableUnits = 100L,
            minimumOrderQuantity = null,
            productMinimumOrderQuantity = 8L,
        )

        assertThat(quantity).isEqualTo(8L)
        assertThatDriftRecorded(RAISED_TO_MINIMUM_ORDER_QUANTITY)
    }

    /**
     * The cart skips its stock check outright for a brand selling past its stock, so available
     * units hold nothing back and a suggestion must not be trimmed to them.
     */
    @Test
    fun `leaves the quantity alone when the brand sells the product out of stock`() {
        val quantity = reconcileQuantity(
            orderedQuantity = 8L,
            availableUnits = 0L,
            minimumOrderQuantity = 2L,
            allowsSalesWhenOutOfStock = true,
        )

        assertThat(quantity).isEqualTo(8L)
        assertThatNoDriftRecorded()
    }

    /**
     * Open sizing's minimum is met by the sizes of a style together, and the cart rejects the
     * whole style when their total falls short, so trimming one size to its stock would leave a
     * group nothing could add.
     */
    @Test
    fun `leaves an open-sizing group as ordered when coercing would take it under its minimum`() {
        val small = openSizingRow(orderedQuantity = 3L, availableUnits = 2L)
        val large = openSizingRow(orderedQuantity = 3L, availableUnits = 100L)

        val reconciled = reconcile(
            rows = listOf(small, large),
            groupMinimumOrderQuantity = 6L,
            productView = openSizingView(),
            sectionType = PREVIOUSLY_ORDERED,
            retailerCartQuantities = null,
        )

        assertThat(reconciled.map { it.row.quantity }).containsExactly(3L, 3L)
        assertThat(reconciled.map { it.isOrderable }).containsExactly(false, false)
        assertThat(reconciled.orderableRows()).isEmpty()
        assertThatDriftRecorded(STYLE_BELOW_MINIMUM_ORDER_QUANTITY)
    }

    @Test
    fun `leaves an open-sizing group below its minimum once the retailer's cart is taken out of stock`() {
        val small = openSizingRow(orderedQuantity = 3L, availableUnits = 3L)
        val large = openSizingRow(orderedQuantity = 3L, availableUnits = 3L)

        val reconciled = reconcile(
            rows = listOf(small, large),
            groupMinimumOrderQuantity = 6L,
            productView = openSizingView(),
            sectionType = VARIANT_UPSELL,
            retailerCartQuantities = cartQuantities(small to 2L),
        )

        assertThat(reconciled.map { it.isOrderable }).containsExactly(false, false)
        assertThatDriftRecorded(STYLE_BELOW_MINIMUM_ORDER_QUANTITY, VARIANT_UPSELL)
    }

    /** Counting a coercion that the group then throws away would overstate how often it happens. */
    @Test
    fun `counts no coercion for an open-sizing group it leaves as ordered`() {
        val small = openSizingRow(orderedQuantity = 3L, availableUnits = 2L)
        val large = openSizingRow(orderedQuantity = 3L, availableUnits = 100L)

        reconcile(
            rows = listOf(small, large),
            groupMinimumOrderQuantity = 6L,
            productView = openSizingView(),
            sectionType = PREVIOUSLY_ORDERED,
            retailerCartQuantities = null,
        )

        assertThatDriftRecorded(STYLE_BELOW_MINIMUM_ORDER_QUANTITY)
        assertThat(recordedDrifts()).containsExactly(STYLE_BELOW_MINIMUM_ORDER_QUANTITY)
    }

    /**
     * A size nothing can add contributes none of the style's total, so the sizes beside it have to
     * meet the minimum between them. Here they cannot either, so the cart would reject the whole
     * style: `large` is unorderable too, even though its own stock and minimum are fine on their
     * own.
     */
    @Test
    fun `counts an unorderable size as none of its style's total`() {
        val paused = openSizingRow(orderedQuantity = 3L, availableUnits = 100L, isPurchasable = false)
        val large = openSizingRow(orderedQuantity = 5L, availableUnits = 100L)

        val reconciled = reconcile(
            rows = listOf(paused, large),
            groupMinimumOrderQuantity = 6L,
            productView = openSizingView(),
            sectionType = PREVIOUSLY_ORDERED,
            retailerCartQuantities = null,
        )

        assertThat(reconciled.map { it.row.quantity }).containsExactly(3L, 5L)
        assertThat(reconciled.map { it.isOrderable }).containsExactly(false, false)
        assertThat(reconciled.map { it.unorderableReason })
            .containsExactly(OPTION_NOT_PURCHASABLE, STYLE_BELOW_MINIMUM_ORDER_QUANTITY)
        assertThat(reconciled.orderableRows()).isEmpty()
        assertThatDriftRecorded(STYLE_BELOW_MINIMUM_ORDER_QUANTITY)
    }

    /**
     * The two sizes as ordered clear the style's seven between them, but the unorderable one counts
     * for none of it. Rounding its sibling up anyway would price an order the cart still rejects.
     */
    @Test
    fun `drops a size's case rounding when an unorderable size leaves its style short`() {
        val outOfStock = openSizingRow(orderedQuantity = 4L, availableUnits = 0L)
        val large = openSizingRow(orderedQuantity = 5L, availableUnits = 100L, caseSize = 3L)

        val reconciled = reconcile(
            rows = listOf(outOfStock, large),
            groupMinimumOrderQuantity = 7L,
            productView = openSizingView(),
            sectionType = PREVIOUSLY_ORDERED,
            retailerCartQuantities = null,
        )

        assertThat(reconciled.map { it.row.quantity }).containsExactly(4L, 5L)
        assertThat(reconciled.map { it.isOrderable }).containsExactly(false, false)
        assertThat(reconciled.map { it.unorderableReason })
            .containsExactly(BELOW_MINIMUM_ORDER_QUANTITY, STYLE_BELOW_MINIMUM_ORDER_QUANTITY)
        assertThat(recordedDrifts())
            .containsExactlyInAnyOrder(BELOW_MINIMUM_ORDER_QUANTITY, STYLE_BELOW_MINIMUM_ORDER_QUANTITY)
    }

    /** The rounding never reached the card either, so it is not counted against the card. */
    @Test
    fun `counts no rounding for an open-sizing group it leaves as ordered`() {
        val small = openSizingRow(orderedQuantity = 3L, availableUnits = 100L, caseSize = 4L)
        val large = openSizingRow(orderedQuantity = 3L, availableUnits = 100L, caseSize = 4L)

        val reconciled = reconcile(
            rows = listOf(small, large),
            groupMinimumOrderQuantity = 20L,
            productView = openSizingView(),
            sectionType = PREVIOUSLY_ORDERED,
            retailerCartQuantities = null,
        )

        assertThat(reconciled.map { it.row.quantity }).containsExactly(3L, 3L)
        assertThat(reconciled.map { it.unorderableReason })
            .containsExactly(STYLE_BELOW_MINIMUM_ORDER_QUANTITY, STYLE_BELOW_MINIMUM_ORDER_QUANTITY)
        assertThat(reconciled.orderableRows()).isEmpty()
        assertThat(recordedDrifts()).containsExactly(STYLE_BELOW_MINIMUM_ORDER_QUANTITY)
    }

    @Test
    fun `still coerces an open-sizing group that meets its minimum on the stock left`() {
        val small = openSizingRow(orderedQuantity = 5L, availableUnits = 4L)
        val large = openSizingRow(orderedQuantity = 3L, availableUnits = 100L)

        val reconciled = reconcile(
            rows = listOf(small, large),
            groupMinimumOrderQuantity = 6L,
            productView = openSizingView(),
            sectionType = PREVIOUSLY_ORDERED,
            retailerCartQuantities = null,
        )

        assertThat(reconciled.map { it.row.quantity }).containsExactly(4L, 3L)
        assertThatDriftRecorded(COERCED_TO_AVAILABLE_UNITS)
    }

    private fun openSizingView(): SuggestedOrdersProductView =
        productView(openSizingMinimumOrderQuantity = 6L)

    private fun openSizingRow(
        orderedQuantity: Long,
        availableUnits: Long,
        minimumOrderQuantity: Long? = null,
        caseSize: Long? = null,
        isPurchasable: Boolean = true,
    ): SuggestedOrderRow = row(
        orderedQuantity = orderedQuantity,
        availableUnits = availableUnits,
        minimumOrderQuantity = minimumOrderQuantity,
        caseSize = caseSize,
        sellingMethod = PER_STYLE_MOQ,
        isPurchasable = isPurchasable,
    )

    private fun reconcileQuantity(
        orderedQuantity: Long,
        availableUnits: Long?,
        minimumOrderQuantity: Long?,
        caseSize: Long? = null,
        sellingMethod: SellingMethod? = null,
        isPurchasable: Boolean = true,
        isNotForIndividualSale: Boolean = false,
        productMinimumOrderQuantity: Long? = null,
        allowsSalesWhenOutOfStock: Boolean = false,
    ): Long = reconcileRow(
        orderedQuantity = orderedQuantity,
        availableUnits = availableUnits,
        minimumOrderQuantity = minimumOrderQuantity,
        caseSize = caseSize,
        sellingMethod = sellingMethod,
        isPurchasable = isPurchasable,
        isNotForIndividualSale = isNotForIndividualSale,
        productMinimumOrderQuantity = productMinimumOrderQuantity,
        allowsSalesWhenOutOfStock = allowsSalesWhenOutOfStock,
    ).row.quantity

    private fun reconcileRow(
        orderedQuantity: Long,
        availableUnits: Long?,
        minimumOrderQuantity: Long?,
        caseSize: Long? = null,
        sellingMethod: SellingMethod? = null,
        isPurchasable: Boolean = true,
        isNotForIndividualSale: Boolean = false,
        productMinimumOrderQuantity: Long? = null,
        allowsSalesWhenOutOfStock: Boolean = false,
    ): ReconciledSuggestedOrderRow = reconcile(
        listOf(
            row(
                orderedQuantity = orderedQuantity,
                availableUnits = availableUnits,
                minimumOrderQuantity = minimumOrderQuantity,
                caseSize = caseSize,
                sellingMethod = sellingMethod,
                isPurchasable = isPurchasable,
                isNotForIndividualSale = isNotForIndividualSale,
            ),
        ),
        null,
        productView(
            productMinimumOrderQuantity = productMinimumOrderQuantity,
            allowsSalesWhenOutOfStock = allowsSalesWhenOutOfStock,
        ),
        PREVIOUSLY_ORDERED,
        null,
    ).single()

    private fun productView(
        openSizingMinimumOrderQuantity: Long? = null,
        productMinimumOrderQuantity: Long? = null,
        allowsSalesWhenOutOfStock: Boolean = false,
    ): SuggestedOrdersProductView = SuggestedOrdersProductView(
        optionsByToken = mapOf(),
        prepacksByToken = mapOf(),
        productName = "Product",
        productImages = listOf(),
        openSizingMinimumOrderQuantity = openSizingMinimumOrderQuantity,
        productMinimumOrderQuantity = productMinimumOrderQuantity,
        allowsSalesWhenOutOfStock = allowsSalesWhenOutOfStock,
        hasCustomizations = false,
    )

    private fun prepackRow(orderedPacks: Long, availablePacks: Long): SuggestedOrderRow = SuggestedOrderRow(
        listing = SuggestedOrdersProductView.Listing.Prepack(
            token = Token.generate(),
            memberQuantities = mapOf(Token.generate<PRODUCT_OPTION>() to 2L),
            displayName = "3-2-1; S-L",
            variationsLabel = "3-2-1; S-L",
            styleName = null,
            wholesalePrice = null,
            retailPrice = null,
            images = listOf(),
            availableUnits = availablePacks,
            minimumOrderQuantity = 1L,
            isPurchasable = true,
            preorderShippingWindow = null,
        ),
        quantity = orderedPacks,
    )

    private fun cartQuantities(vararg quantities: Pair<SuggestedOrderRow, Long>): RetailerCartQuantities {
        return RetailerCartQuantities(
            quantityByProductOptionToken = quantities.associate { (row, quantity) ->
                row.listing.tokenId.toToken<PRODUCT_OPTION>() to quantity
            },
        )
    }

    private fun row(
        orderedQuantity: Long,
        availableUnits: Long?,
        minimumOrderQuantity: Long?,
        caseSize: Long? = null,
        sellingMethod: SellingMethod? = null,
        isPurchasable: Boolean = true,
        isNotForIndividualSale: Boolean = false,
    ): SuggestedOrderRow {
        val token = Token.generate<PRODUCT_OPTION>()
        return SuggestedOrderRow(
            listing = SuggestedOrdersProductView.Listing.Option(
                token = token,
                displayName = "Red",
                variationsLabel = "Red",
                styleName = null,
                sizeSortIndex = 0,
                sellingMethod = sellingMethod,
                wholesalePrice = null,
                retailPrice = null,
                images = listOf(),
                availableUnits = availableUnits,
                minimumOrderQuantity = minimumOrderQuantity,
                caseSize = caseSize,
                isPurchasable = isPurchasable,
                isNotForIndividualSale = isNotForIndividualSale,
                preorderShippingWindow = null,
            ),
            quantity = orderedQuantity,
        )
    }

    private fun assertThatDriftRecorded(
        drift: SuggestedOrderDrift,
        sectionType: SuggestedOrdersSectionType = PREVIOUSLY_ORDERED,
    ) {
        assertThatMetric(SuggestedOrderDriftMetric)
            .withLabels(DRIFT withValue drift, SECTION_TYPE withValue sectionType)
            .hasCountOf(1)
    }

    /** Every drift recorded, so a test can hold the reconciler to counting one reason and no more. */
    private fun recordedDrifts(): List<SuggestedOrderDrift> =
        RecordedMetrics[SuggestedOrderDriftMetric.name].orEmpty().keys
            .flatMap { labels -> labels.entries.filter { it.key.key == DRIFT.name } }
            .mapNotNull { entry -> SuggestedOrderDrift.entries.firstOrNull { it.name.lowercase() == entry.value } }

    private fun assertThatNoDriftRecorded() {
        assertThat(RecordedMetrics[SuggestedOrderDriftMetric.name]).isNullOrEmpty()
    }
}
