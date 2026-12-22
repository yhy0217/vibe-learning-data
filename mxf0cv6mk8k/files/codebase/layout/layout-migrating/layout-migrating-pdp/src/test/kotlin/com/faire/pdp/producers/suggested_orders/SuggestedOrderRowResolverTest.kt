package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrderItem
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.OPTION_NOT_FOUND
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.PREPACK_COMPOSITION_CHANGED
import com.faire.pdp.producers.suggested_orders.SuggestedOrderDrift.PREPACK_NOT_PUBLISHED
import com.faire.pdp.producers.suggested_orders.SuggestedOrderRowResolver.rowsFor
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric.Labels.DRIFT
import com.faire.pdp.producers.suggested_orders.metrics.SuggestedOrderDriftMetric.Labels.SECTION_TYPE
import com.faire.proto.data.SuggestedOrdersSectionTypeEnum.SuggestedOrdersSectionType.PREVIOUSLY_ORDERED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrderRowResolverTest {
    private val smallToken = Token.generate<PRODUCT_OPTION>()
    private val mediumToken = Token.generate<PRODUCT_OPTION>()
    private val largeToken = Token.generate<PRODUCT_OPTION>()
    private val prepackToken = Token.generate<PREPACK>()
    private val prepackOptionToken = prepackToken.id.toToken<PRODUCT_OPTION>()

    @BeforeEach
    fun clearRecordedMetrics() {
        RecordedMetrics.clear()
    }

    @Test
    fun `resolves a line to a row on its own option`() {
        val rows = rowsFor(listOf(item(smallToken, quantity = 3L)), view(option(smallToken)))

        with(rows.single()) {
            assertThat(listing.tokenId).isEqualTo(smallToken.id)
            assertThat(quantity).isEqualTo(3L)
        }
    }

    /**
     * Add-to-cart takes the pack's fake option and expands it back into members, so the members
     * must not reach the client as rows of their own.
     */
    @Test
    fun `collapses the lines of a prepack into one row on its fake option`() {
        val rows = rowsFor(
            listOf(
                packItem(smallToken, quantity = 2L),
                packItem(mediumToken, quantity = 4L),
                packItem(largeToken, quantity = 2L),
            ),
            view(option(prepackOptionToken), prepacks = mapOf(prepackToken to prepack(1L, 2L, 1L))),
        )

        with(rows.single()) {
            assertThat(listing.tokenId).isEqualTo(prepackOptionToken.id)
            assertThat(quantity).isEqualTo(2L)
        }
    }

    @Test
    fun `resolves a single pack to a quantity of one`() {
        val rows = rowsFor(
            listOf(packItem(smallToken, quantity = 1L), packItem(mediumToken, quantity = 2L)),
            view(option(prepackOptionToken), prepacks = mapOf(prepackToken to prepack(1L, 2L))),
        )

        assertThat(rows.single().quantity).isEqualTo(1L)
    }

    @Test
    fun `sums repeated lines for the same member of a pack`() {
        val rows = rowsFor(
            listOf(
                packItem(smallToken, quantity = 1L),
                packItem(smallToken, quantity = 1L),
                packItem(mediumToken, quantity = 4L),
            ),
            view(option(prepackOptionToken), prepacks = mapOf(prepackToken to prepack(1L, 2L))),
        )

        assertThat(rows.single().quantity).isEqualTo(2L)
    }

    @Test
    fun `drops a pack the brand no longer publishes`() {
        val rows = rowsFor(listOf(packItem(smallToken, quantity = 1L)), view(option(prepackOptionToken)))

        assertThat(rows).isEmpty()
        assertThatDriftRecorded(PREPACK_NOT_PUBLISHED)
    }

    /**
     * A rebuilt pack has no honest quantity: the ordered units no longer describe a whole number
     * of what the brand sells today, so there is nothing to suggest.
     */
    @Test
    fun `drops a pack that gained a member since the order`() {
        val rows = rowsFor(
            listOf(packItem(smallToken, quantity = 1L), packItem(mediumToken, quantity = 2L)),
            view(option(prepackOptionToken), prepacks = mapOf(prepackToken to prepack(1L, 2L, 1L))),
        )

        assertThat(rows).isEmpty()
        assertThatDriftRecorded(PREPACK_COMPOSITION_CHANGED)
    }

    @Test
    fun `drops a pack whose ratio changed since the order`() {
        val rows = rowsFor(
            listOf(packItem(smallToken, quantity = 1L), packItem(mediumToken, quantity = 2L)),
            view(option(prepackOptionToken), prepacks = mapOf(prepackToken to prepack(1L, 3L))),
        )

        assertThat(rows).isEmpty()
    }

    @Test
    fun `drops a pack whose ordered units are not a whole number of packs`() {
        val rows = rowsFor(
            listOf(packItem(smallToken, quantity = 3L), packItem(mediumToken, quantity = 6L)),
            view(option(prepackOptionToken), prepacks = mapOf(prepackToken to prepack(2L, 4L))),
        )

        assertThat(rows).isEmpty()
    }

    @Test
    fun `gives a pack the place of its first member among the rows`() {
        val looseToken = Token.generate<PRODUCT_OPTION>()
        val rows = rowsFor(
            listOf(
                item(looseToken),
                packItem(smallToken, quantity = 1L),
                item(largeToken),
                packItem(mediumToken, quantity = 2L),
            ),
            view(
                option(looseToken),
                option(largeToken),
                option(prepackOptionToken),
                prepacks = mapOf(prepackToken to prepack(1L, 2L)),
            ),
        )

        assertThat(rows.map { it.listing.tokenId })
            .containsExactly(looseToken.id, prepackToken.id, largeToken.id)
    }

    @Test
    fun `drops a line whose option is no longer on the product`() {
        val rows = rowsFor(listOf(item(smallToken)), view())

        assertThat(rows).isEmpty()
        assertThatDriftRecorded(OPTION_NOT_FOUND)
    }

    @Test
    fun `keeps only the lines the product still offers`() {
        val rows = rowsFor(
            listOf(item(smallToken), item(Token.generate()), item(largeToken)),
            view(option(smallToken), option(largeToken)),
        )

        assertThat(rows.map { it.listing.tokenId }).containsExactly(smallToken.id, largeToken.id)
    }

    private fun assertThatDriftRecorded(drift: SuggestedOrderDrift) {
        assertThatMetric(SuggestedOrderDriftMetric)
            .withLabels(DRIFT withValue drift, SECTION_TYPE withValue PREVIOUSLY_ORDERED)
            .hasCountOf(1)
    }

    private fun prepack(vararg memberQuantities: Long): SuggestedOrdersProductView.Listing.Prepack {
        val members = listOf(smallToken, mediumToken, largeToken)
            .take(memberQuantities.size)
            .zip(memberQuantities.toList())
            .toMap()
        return SuggestedOrdersProductView.Listing.Prepack(
            token = prepackToken,
            memberQuantities = members,
            displayName = prepackToken.id,
            variationsLabel = prepackToken.id,
            styleName = null,
            wholesalePrice = null,
            retailPrice = null,
            images = listOf(),
            availableUnits = null,
            minimumOrderQuantity = null,
            isPurchasable = true,
            preorderShippingWindow = null,
        )
    }

    private fun view(
        vararg options: SuggestedOrdersProductView.Listing.Option,
        prepacks: Map<Token<PREPACK>, SuggestedOrdersProductView.Listing.Prepack> = mapOf(),
    ): SuggestedOrdersProductView = SuggestedOrdersProductView(
        optionsByToken = options.associateBy { it.token },
        prepacksByToken = prepacks,
        productName = "Product",
        productImages = listOf(),
        openSizingMinimumOrderQuantity = null,
        productMinimumOrderQuantity = null,
        allowsSalesWhenOutOfStock = false,
        hasCustomizations = false,
    )

    private fun option(token: Token<PRODUCT_OPTION>): SuggestedOrdersProductView.Listing.Option =
        SuggestedOrdersProductView.Listing.Option(
            token = token,
            displayName = token.id,
            variationsLabel = token.id,
            styleName = null,
            sizeSortIndex = 0,
            sellingMethod = null,
            wholesalePrice = null,
            retailPrice = null,
            images = listOf(),
            availableUnits = null,
            minimumOrderQuantity = null,
            caseSize = null,
            isPurchasable = true,
            isNotForIndividualSale = false,
            preorderShippingWindow = null,
        )

    private fun item(optionToken: Token<PRODUCT_OPTION>, quantity: Long = 1L): PreviousOrderItem =
        PreviousOrderItem(productOptionToken = optionToken, quantity = quantity, prepackToken = null)

    private fun packItem(optionToken: Token<PRODUCT_OPTION>, quantity: Long): PreviousOrderItem =
        PreviousOrderItem(productOptionToken = optionToken, quantity = quantity, prepackToken = prepackToken)
}
