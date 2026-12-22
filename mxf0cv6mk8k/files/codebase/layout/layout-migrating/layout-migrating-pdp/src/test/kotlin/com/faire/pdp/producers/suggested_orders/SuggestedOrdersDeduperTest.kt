package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrder
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory.PreviousOrderItem
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersDeduper.mostRecentDistinct
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrdersDeduperTest {
    private val redOptionToken = Token.generate<PRODUCT_OPTION>()
    private val blueOptionToken = Token.generate<PRODUCT_OPTION>()
    private val packToken = Token.generate<PREPACK>()
    private val orderedAt = DateTime(2026, 6, 15, 0, 0, 0)

    @Test
    fun `keeps the most recent of identical option-sets`() {
        val newest = order(items = listOf(item(redOptionToken, quantity = 3L)))
        val oldest = order(items = listOf(item(redOptionToken, quantity = 3L)))

        assertThat(mostRecentDistinct(listOf(newest, oldest))).containsExactly(newest)
    }

    @Test
    fun `keeps orders of the same options at different quantities`() {
        val three = order(items = listOf(item(redOptionToken, quantity = 3L)))
        val four = order(items = listOf(item(redOptionToken, quantity = 4L)))

        assertThat(mostRecentDistinct(listOf(three, four))).containsExactly(three, four)
    }

    @Test
    fun `keeps a pack distinct from the same members bought loose`() {
        val packed = order(
            items = listOf(
                item(redOptionToken, quantity = 2L, prepackToken = packToken),
                item(blueOptionToken, quantity = 1L, prepackToken = packToken),
            ),
        )
        val loose = order(
            items = listOf(
                item(redOptionToken, quantity = 2L),
                item(blueOptionToken, quantity = 1L),
            ),
        )

        assertThat(mostRecentDistinct(listOf(packed, loose))).containsExactly(packed, loose)
    }

    @Test
    fun `keeps the same options in a different line order as distinct`() {
        val redThenBlue = order(
            items = listOf(
                item(redOptionToken, quantity = 3L),
                item(blueOptionToken, quantity = 2L),
            ),
        )
        val blueThenRed = order(
            items = listOf(
                item(blueOptionToken, quantity = 2L),
                item(redOptionToken, quantity = 3L),
            ),
        )

        assertThat(mostRecentDistinct(listOf(redThenBlue, blueThenRed)))
            .containsExactly(redThenBlue, blueThenRed)
    }

    @Test
    fun `keeps the same split lines in a different order as distinct`() {
        val oneThenTwo = order(
            items = listOf(
                item(redOptionToken, quantity = 1L),
                item(redOptionToken, quantity = 2L),
            ),
        )
        val twoThenOne = order(
            items = listOf(
                item(redOptionToken, quantity = 2L),
                item(redOptionToken, quantity = 1L),
            ),
        )

        assertThat(mostRecentDistinct(listOf(oneThenTwo, twoThenOne)))
            .containsExactly(oneThenTwo, twoThenOne)
    }

    @Test
    fun `treats split pack member lines as the same as a consolidated pack with the same member totals`() {
        val splitMembers = order(
            items = listOf(
                item(redOptionToken, quantity = 2L, prepackToken = packToken),
                item(redOptionToken, quantity = 1L, prepackToken = packToken),
            ),
        )
        val consolidated = order(
            items = listOf(item(redOptionToken, quantity = 3L, prepackToken = packToken)),
        )

        assertThat(mostRecentDistinct(listOf(splitMembers, consolidated))).containsExactly(splitMembers)
    }

    @Test
    fun `keeps a pack and a loose line in different encounter order as distinct`() {
        val packThenLoose = order(
            items = listOf(
                item(redOptionToken, quantity = 2L, prepackToken = packToken),
                item(blueOptionToken, quantity = 1L),
            ),
        )
        val looseThenPack = order(
            items = listOf(
                item(blueOptionToken, quantity = 1L),
                item(redOptionToken, quantity = 2L, prepackToken = packToken),
            ),
        )

        assertThat(mostRecentDistinct(listOf(packThenLoose, looseThenPack)))
            .containsExactly(packThenLoose, looseThenPack)
    }

    @Test
    fun `keeps split lines of the same option distinct from a combined line`() {
        val split = order(
            items = listOf(
                item(redOptionToken, quantity = 1L),
                item(redOptionToken, quantity = 2L),
            ),
        )
        val combined = order(items = listOf(item(redOptionToken, quantity = 3L)))

        assertThat(mostRecentDistinct(listOf(split, combined))).containsExactly(split, combined)
    }

    @Test
    fun `leaves a list of unique option-sets unchanged`() {
        val red = order(items = listOf(item(redOptionToken, quantity = 3L)))
        val blue = order(items = listOf(item(blueOptionToken, quantity = 2L)))

        assertThat(mostRecentDistinct(listOf(red, blue))).containsExactly(red, blue)
    }

    @Test
    fun `collapses a list of identical option-sets to the most recent`() {
        val newest = order(items = listOf(item(redOptionToken, quantity = 3L)))
        val middle = order(items = listOf(item(redOptionToken, quantity = 3L)))
        val oldest = order(items = listOf(item(redOptionToken, quantity = 3L)))

        assertThat(mostRecentDistinct(listOf(newest, middle, oldest))).containsExactly(newest)
    }

    private fun order(items: List<PreviousOrderItem>): PreviousOrder = PreviousOrder(
        brandOrderToken = Token.generate<BRAND_ORDER>(),
        orderedAt = orderedAt,
        items = items,
    )

    private fun item(
        productOptionToken: Token<PRODUCT_OPTION>,
        quantity: Long,
        prepackToken: Token<PREPACK>? = null,
    ): PreviousOrderItem = PreviousOrderItem(
        productOptionToken = productOptionToken,
        quantity = quantity,
        prepackToken = prepackToken,
    )
}
