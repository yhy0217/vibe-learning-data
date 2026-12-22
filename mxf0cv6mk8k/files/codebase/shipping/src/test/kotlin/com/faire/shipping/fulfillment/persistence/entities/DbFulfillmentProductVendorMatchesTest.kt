package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.proto.FulfillmentVendor
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val VENDOR_PRODUCT_ID = "prod-1"
private const val VENDOR_INVENTORY_ID = "inv-1"
private const val UPDATED_VENDOR_PRODUCT_ID = "prod-2"
private const val UPDATED_VENDOR_INVENTORY_ID = "inv-2"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class DbFulfillmentProductVendorMatchesTest {
    private val initialSyncedAt = DateTime.parse("2026-12-08T12:00:00Z")
    private val laterSyncedAt = initialSyncedAt.plusMinutes(10)

    @Test
    fun `soft-deleted prepack rejects normal mutations`() {
        val dbPrepackMatch = newPrepackMatch()
        dbPrepackMatch.softDeletePrepack()

        assertThatIllegalStateException().isThrownBy {
            dbPrepackMatch.updateVendorIds(
                vendorProductId = UPDATED_VENDOR_PRODUCT_ID,
                vendorInventoryId = UPDATED_VENDOR_INVENTORY_ID,
                syncedAt = laterSyncedAt,
            )
        }.withMessage("Cannot update soft-deleted vendor match ${dbPrepackMatch.token}")
    }

    @Test
    fun `softDeletePrepack rejects non-prepack rows`() {
        val dbLooseMatch = newLooseMatch()

        assertThatIllegalStateException().isThrownBy {
            dbLooseMatch.softDeletePrepack()
        }.withMessage("Cannot soft-delete non-prepack vendor match ${dbLooseMatch.token}")
    }

    @Test
    fun `restorePrepack restores soft-deleted prepack and updates lastSyncedAt`() {
        val dbPrepackMatch = newPrepackMatch()
        dbPrepackMatch.softDeletePrepack()

        dbPrepackMatch.restorePrepack(laterSyncedAt)

        with(dbPrepackMatch) {
            assertThat(isDeleted).isFalse()
            assertThat(lastSyncedAt).isEqualTo(laterSyncedAt)
        }
    }

    @Test
    fun `restorePrepack rejects non-prepack and already-active rows`() {
        val dbLooseMatch = newLooseMatch()

        assertThatIllegalStateException().isThrownBy {
            dbLooseMatch.restorePrepack(laterSyncedAt)
        }.withMessage("Cannot restore non-prepack vendor match ${dbLooseMatch.token}")

        val dbActivePrepack = newPrepackMatch()

        assertThatIllegalStateException().isThrownBy {
            dbActivePrepack.restorePrepack(laterSyncedAt)
        }.withMessage("Cannot restore active prepack vendor match ${dbActivePrepack.token}")
    }

    private fun newPrepackMatch(): DbFulfillmentProductVendorMatches {
        return newMatch(
            productOptionToken = null,
            prepackRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 2L)),
        )
    }

    private fun newLooseMatch(): DbFulfillmentProductVendorMatches {
        return newMatch(
            productOptionToken = Token.generate(),
            prepackRecipe = null,
        )
    }

    private fun newMatch(
        productOptionToken: Token<PRODUCT_OPTION>?,
        prepackRecipe: PrepackRecipe?,
    ): DbFulfillmentProductVendorMatches {
        return DbFulfillmentProductVendorMatches(
            token = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>(),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            productToken = Token.generate<PRODUCT>(),
            productOptionToken = productOptionToken,
            vendorProductId = VENDOR_PRODUCT_ID,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            lastSyncedAt = initialSyncedAt,
            prepackRecipe = prepackRecipe,
        )
    }
}
