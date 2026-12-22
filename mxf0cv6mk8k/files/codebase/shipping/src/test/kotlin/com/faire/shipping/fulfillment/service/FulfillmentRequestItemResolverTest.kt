package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentRequestItemResolverTest {
    private val product = Token.generate<PRODUCT>()
    private val option1 = Token.generate<PRODUCT_OPTION>()
    private val option2 = Token.generate<PRODUCT_OPTION>()
    private val option3 = Token.generate<PRODUCT_OPTION>()
    private val prepack = Token.generate<PREPACK>()
    private val syncedAt = DateTime(1_700_000_000_000L)

    @Test
    fun `resolves mixed loose and prepack items for the same option`() {
        val looseItem = ParsedFulfillmentItem(option1, 5)
        val testerItem = ParsedFulfillmentItem(option1, 1, FulfillmentRequestItemType.TESTER)
        val packMatch = match("fpvm_pack", mapOf(option1 to 2L, option2 to 4L))

        val result = FulfillmentRequestItemResolver.resolvePrepacks(
            fulfillmentItems = listOf(looseItem, testerItem, prepackItem(option1, 6), prepackItem(option2, 12)),
            prepackMatchesByProductToken = mapOf(product to listOf(packMatch)),
        )

        with(result) {
            assertThat(resolvedPrepackItems).containsExactly(
                ResolvedFulfillmentRequestItem(packMatch.vendorMatchToken, 3, FulfillmentRequestItemType.REGULAR),
            )
            assertThat(looseItems).containsExactly(looseItem, testerItem)
            assertThat(unmatchedPrepackItems).isEmpty()
        }
    }

    @Test
    fun `tie-breaks proportional matches by lastSyncedAt DESC then smallest k then token ASC`() {
        val older = match("fpvm_aaa", mapOf(option1 to 2L, option2 to 4L), syncedAt.minusDays(1))
        val newerLargerK = match("fpvm_bbb", mapOf(option1 to 1L, option2 to 2L), syncedAt)
        val newerHigherToken = match("fpvm_ddd", mapOf(option1 to 2L, option2 to 4L), syncedAt)
        val newerLowerToken = match("fpvm_ccc", mapOf(option1 to 2L, option2 to 4L), syncedAt)
        val items = listOf(prepackItem(option1, 4), prepackItem(option2, 8))

        assertResolved(items, listOf(older, newerLargerK), newerLargerK.vendorMatchToken, 4)
        assertResolved(items, listOf(newerLargerK, newerHigherToken), newerHigherToken.vendorMatchToken, 2)
        assertResolved(items, listOf(newerHigherToken, newerLowerToken), newerLowerToken.vendorMatchToken, 2)
    }

    @Test
    fun `uses active match and leaves prepack unmatched when only soft-deleted match exists`() {
        val active = match("fpvm_active", mapOf(option1 to 2L, option2 to 4L), syncedAt.minusDays(1), isDeleted = false)
        val deleted = match("fpvm_deleted", mapOf(option1 to 2L, option2 to 4L), syncedAt, isDeleted = true)
        val items = listOf(prepackItem(option1, 4), prepackItem(option2, 8))

        assertResolved(items, listOf(deleted, active), active.vendorMatchToken, 2)
        assertUnmatched(items, deleted)
    }

    @Test
    fun `marks prepack group unmatched when quantities or options do not match recipe`() {
        val packMatch = match("fpvm_pack", mapOf(option1 to 2L, option2 to 4L))
        assertUnmatched(listOf(prepackItem(option1, 3), prepackItem(option2, 4)), packMatch)
        assertUnmatched(listOf(prepackItem(option1, 2), prepackItem(option2, 8)), packMatch)
        assertUnmatched(listOf(prepackItem(option1, 2), prepackItem(option2, 4), prepackItem(option3, 1)), packMatch)
    }

    private fun prepackItem(option: Token<PRODUCT_OPTION>, quantity: Long): ParsedFulfillmentItem =
        ParsedFulfillmentItem(
            productOptionToken = option,
            quantity = quantity,
            productCollectionToken = prepack,
            productToken = product,
        )

    private fun match(
        tokenId: String,
        recipe: Map<Token<PRODUCT_OPTION>, Long>,
        lastSyncedAt: DateTime = syncedAt,
        isDeleted: Boolean = false,
    ): PrepackVendorMatch = PrepackVendorMatch(
        vendorMatchToken = tokenId.toToken(),
        productToken = product,
        prepackRecipe = PrepackRecipe(recipe),
        lastSyncedAt = lastSyncedAt,
        isDeleted = isDeleted,
    )

    private fun assertResolved(
        items: List<ParsedFulfillmentItem>,
        candidates: List<PrepackVendorMatch>,
        expectedToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        expectedQuantity: Long,
    ) {
        val result = FulfillmentRequestItemResolver.resolvePrepacks(items, mapOf(product to candidates))
        with(result) {
            assertThat(resolvedPrepackItems).containsExactly(
                ResolvedFulfillmentRequestItem(expectedToken, expectedQuantity, FulfillmentRequestItemType.REGULAR),
            )
            assertThat(unmatchedPrepackItems).isEmpty()
        }
    }

    private fun assertUnmatched(items: List<ParsedFulfillmentItem>, packMatch: PrepackVendorMatch) {
        val result = FulfillmentRequestItemResolver.resolvePrepacks(items, mapOf(product to listOf(packMatch)))
        with(result) {
            assertThat(resolvedPrepackItems).isEmpty()
            assertThat(looseItems).isEmpty()
            assertThat(unmatchedPrepackItems).containsExactlyElementsOf(items)
        }
    }
}
