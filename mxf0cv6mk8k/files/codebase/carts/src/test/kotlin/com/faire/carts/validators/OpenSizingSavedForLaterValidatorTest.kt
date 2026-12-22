package com.faire.carts.validators

import com.faire.carts.CartItemGroupKey
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.validators.OpenSizingSavedForLaterValidator.ExistingOpenSizingRow
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class OpenSizingSavedForLaterValidatorTest {
    private val productToken = Token.generate<PRODUCT>()
    private val groupKey = CartItemGroupKey(
        productToken = productToken,
        styleKey = "",
        cartItemCustomizationKeys = listOf(),
    )
    private val optionS = Token.generate<PRODUCT_OPTION>()
    private val optionM = Token.generate<PRODUCT_OPTION>()
    private val optionL = Token.generate<PRODUCT_OPTION>()

    private fun requestItem(option: Token<PRODUCT_OPTION>, savedForLater: Boolean?, quantity: Long = 1L) =
        UpdateRequestCartItem(productOptionToken = option, quantity = quantity, savedForLater = savedForLater)

    private fun existingRow(option: Token<PRODUCT_OPTION>, savedForLater: Boolean) =
        ExistingOpenSizingRow(productOptionToken = option, savedForLater = savedForLater)

    @Test
    fun `no violation for a pure quantity update that does not touch savedForLater`() {
        val violations = OpenSizingSavedForLaterValidator.findViolations(
            openSizingRequestItemsByGroupKey = mapOf(groupKey to listOf(requestItem(optionS, null, quantity = 2L))),
            existingRowsByGroupKey = mapOf(groupKey to listOf(existingRow(optionS, false), existingRow(optionM, false))),
        )

        assertThat(violations).isEmpty()
    }

    @Test
    fun `violation when options disagree on savedForLater in the request`() {
        val violations = OpenSizingSavedForLaterValidator.findViolations(
            openSizingRequestItemsByGroupKey = mapOf(
                groupKey to listOf(requestItem(optionS, true), requestItem(optionM, false)),
            ),
            existingRowsByGroupKey = mapOf(),
        )

        assertThat(violations).hasSize(1)
        assertThat(violations.single().resultingSavedForLaterValues).containsExactlyInAnyOrder(true, false)
    }

    @Test
    fun `violation when saving one option leaves an existing active sibling stale`() {
        val violations = OpenSizingSavedForLaterValidator.findViolations(
            openSizingRequestItemsByGroupKey = mapOf(groupKey to listOf(requestItem(optionS, true))),
            existingRowsByGroupKey = mapOf(groupKey to listOf(existingRow(optionS, false), existingRow(optionM, false))),
        )

        assertThat(violations).hasSize(1)
        assertThat(violations.single().resultingSavedForLaterValues).containsExactlyInAnyOrder(true, false)
    }

    @Test
    fun `no violation when echoing savedForLater=false on a subset of an active item`() {
        val violations = OpenSizingSavedForLaterValidator.findViolations(
            openSizingRequestItemsByGroupKey = mapOf(groupKey to listOf(requestItem(optionS, false))),
            existingRowsByGroupKey = mapOf(groupKey to listOf(existingRow(optionS, false), existingRow(optionM, false))),
        )

        assertThat(violations).isEmpty()
    }

    @Test
    fun `violation when a new option defaulting to active is added to a saved item`() {
        val violations = OpenSizingSavedForLaterValidator.findViolations(
            openSizingRequestItemsByGroupKey = mapOf(groupKey to listOf(requestItem(optionL, savedForLater = null))),
            existingRowsByGroupKey = mapOf(groupKey to listOf(existingRow(optionS, true), existingRow(optionM, true))),
        )

        assertThat(violations).hasSize(1)
        assertThat(violations.single().resultingSavedForLaterValues).containsExactlyInAnyOrder(true, false)
    }

    @Test
    fun `no violation when a new option inherits savedForLater from a saved item`() {
        val newItem = requestItem(optionL, savedForLater = null)
        val violations = OpenSizingSavedForLaterValidator.findViolations(
            openSizingRequestItemsByGroupKey = mapOf(groupKey to listOf(newItem)),
            existingRowsByGroupKey = mapOf(groupKey to listOf(existingRow(optionS, true), existingRow(optionM, true))),
            inheritedSavedForLaterItems = setOf(newItem),
        )

        assertThat(violations).isEmpty()
    }

    @Test
    fun `no violation when editing an item that was already mixed before the update`() {
        val violations = OpenSizingSavedForLaterValidator.findViolations(
            openSizingRequestItemsByGroupKey = mapOf(
                groupKey to listOf(requestItem(optionS, savedForLater = true, quantity = 2L)),
            ),
            // Already-mixed legacy state: S saved, M active. A quantity edit must not be trapped.
            existingRowsByGroupKey = mapOf(groupKey to listOf(existingRow(optionS, true), existingRow(optionM, false))),
        )

        assertThat(violations).isEmpty()
    }
}
