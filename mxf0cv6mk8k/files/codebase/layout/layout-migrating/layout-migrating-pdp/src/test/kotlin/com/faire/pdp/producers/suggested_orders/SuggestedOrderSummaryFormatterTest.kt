package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.NoopStringTranslator
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** [NoopStringTranslator] echoes each key and its named arguments back, so entries read as keys. */
private const val ENTRY = "pdp.suggested_orders.order_summary.entry"

private const val ITEM_COUNT = "pdp.suggested_orders.order_summary.item_count"

private const val SECTION_TITLE = "Previously ordered"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrderSummaryFormatterTest {
    private val formatter = SuggestedOrderSummaryFormatter(NoopStringTranslator())

    @Test
    fun `names each thing ordered by its variations and how many of it`() {
        val summary = formatter.format(
            listOf(
                group(
                    SECTION_TITLE,
                    optionRow(variationsLabel = "Yellow", quantity = 3L),
                    optionRow(variationsLabel = "Green", quantity = 2L),
                ),
            ),
        )

        assertThat(summary).isEqualTo("$ENTRY:label=Yellow:quantity=3, $ENTRY:label=Green:quantity=2")
    }

    /** The summary runs its entries together, so a row's own values are not comma-separated too. */
    @Test
    fun `runs the variation values of one row together`() {
        val summary = formatter.format(
            listOf(
                group(
                    "Red",
                    optionRow(variationsLabel = "Red Front chest XS", quantity = 2L),
                    optionRow(variationsLabel = "Red Front chest S", quantity = 3L),
                ),
            ),
        )

        assertThat(summary).isEqualTo(
            "$ENTRY:label=Red Front chest XS:quantity=2, $ENTRY:label=Red Front chest S:quantity=3",
        )
    }

    /** A pack is bought as one thing, so it is named as one rather than as the sizes it holds. */
    @Test
    fun `names a previously ordered prepack once`() {
        val summary = formatter.format(
            listOf(group(SECTION_TITLE, prepackRow(variationsLabel = "Red 3-2-1; S-L", quantity = 2L))),
        )

        assertThat(summary).isEqualTo("$ENTRY:label=Red 3-2-1; S-L:quantity=2")
    }

    @Test
    fun `summarizes a product without variants as an item count`() {
        val summary = formatter.format(listOf(group(SECTION_TITLE, optionRow(variationsLabel = "", quantity = 4L))))

        assertThat(summary).isEqualTo("$ITEM_COUNT:count=4")
    }

    /**
     * An open-sizing style's sizes each get an entry, the same as any other row, so the line reads
     * the way the sheet's rows do rather than summarizing the style.
     */
    @Test
    fun `names every size of an open-sizing style`() {
        val summary = formatter.format(
            listOf(
                group(
                    "Red",
                    optionRow(variationsLabel = "2T", quantity = 3L),
                    optionRow(variationsLabel = "3T", quantity = 3L),
                    optionRow(variationsLabel = "6-12 Months", quantity = 5L),
                ),
            ),
        )

        assertThat(summary).isEqualTo(
            "$ENTRY:label=2T:quantity=3, $ENTRY:label=3T:quantity=3, $ENTRY:label=6-12 Months:quantity=5",
        )
    }

    @Test
    fun `runs the entries of every group into one line, in the order the sheet lists them`() {
        val summary = formatter.format(
            listOf(
                group("Red", optionRow(variationsLabel = "Red S", quantity = 6L)),
                group("Blue", optionRow(variationsLabel = "Blue M", quantity = 2L)),
            ),
        )

        assertThat(summary).isEqualTo("$ENTRY:label=Red S:quantity=6, $ENTRY:label=Blue M:quantity=2")
    }

    private fun group(
        title: String,
        vararg rows: SuggestedOrderRow,
    ): SuggestedOrderOptionGroupSpec = SuggestedOrderOptionGroupSpec(title = title, minimumOrderQuantity = null, rows = rows.toList())

    private fun optionRow(
        variationsLabel: String,
        quantity: Long,
    ): SuggestedOrderRow = SuggestedOrderRow(
        listing = SuggestedOrdersProductView.Listing.Option(
            token = Token.generate(),
            displayName = variationsLabel.replace(" ", " / "),
            variationsLabel = variationsLabel,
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
        ),
        quantity = quantity,
    )

    private fun prepackRow(
        variationsLabel: String,
        quantity: Long,
    ): SuggestedOrderRow = SuggestedOrderRow(
        listing = SuggestedOrdersProductView.Listing.Prepack(
            token = Token.generate<PREPACK>(),
            memberQuantities = mapOf(Token.generate<PRODUCT_OPTION>() to 1L),
            displayName = variationsLabel.substringAfter(" "),
            variationsLabel = variationsLabel,
            styleName = variationsLabel.substringBefore(" "),
            wholesalePrice = null,
            retailPrice = null,
            images = listOf(),
            availableUnits = null,
            minimumOrderQuantity = 1L,
            isPurchasable = true,
            preorderShippingWindow = null,
        ),
        quantity = quantity,
    )
}
