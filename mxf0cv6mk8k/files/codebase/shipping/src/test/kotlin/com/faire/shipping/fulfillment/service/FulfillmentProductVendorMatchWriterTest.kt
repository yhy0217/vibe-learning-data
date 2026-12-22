package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.KSessionCall
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val VENDOR_PRODUCT_ID = "123456"
private const val VENDOR_INVENTORY_ID = "789012"
private const val UPDATED_VENDOR_PRODUCT_ID = "999"
private const val UPDATED_VENDOR_INVENTORY_ID = "888"
private const val PREPACK_PRODUCT_NAME = "Prepack | Gingham Lounge Shorts | Regular | 2-2; S-M"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentProductVendorMatchWriterTest {
    private val transactor = mockk<Transactor>()
    private val writeSession = mockk<WriteSession>()
    private val savedMatches = mutableListOf<DbFulfillmentProductVendorMatches>()
    private val dbFulfillmentProductVendorMatchesFactory = DbFulfillmentProductVendorMatches.Factory()
    private val clock = TestClock()
    private val productToken = Token.generate<PRODUCT>()
    private val vendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
    private val recipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 2L, Token.generate<PRODUCT_OPTION>() to 4L))

    private lateinit var writer: FulfillmentProductVendorMatchWriter

    @BeforeEach
    fun setup() {
        savedMatches.clear()
        every {
            writeSession.getByToken(DbFulfillmentProductVendorMatches::class, any<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>())
        } returns null
        every { writeSession.update(any<DbFulfillmentProductVendorMatches>()) } answers { firstArg() }
        every { transactor.callPrimary(any(), any<KSessionCall<Any?>>()) } answers {
            secondArg<KSessionCall<Any?>>().invoke(writeSession)
        }
        every { writeSession.save(any<DbFulfillmentProductVendorMatches>()) } answers {
            val saved = firstArg<DbFulfillmentProductVendorMatches>()
            savedMatches.add(saved)
            saved
        }
        writer = FulfillmentProductVendorMatchWriter(
            transactor = transactor,
            dbFulfillmentProductVendorMatchesFactory = dbFulfillmentProductVendorMatchesFactory,
            clock = clock,
        )
    }

    @Test
    fun `savePrepackVendorMatch saves prepack row with pre-generated token and recipe`() {
        savePrepackVendorMatch()

        with(savedMatches.single()) {
            assertThat(token).isEqualTo(vendorMatchToken)
            assertThat(productOptionToken).isNull()
            assertThat(prepackRecipe).isEqualTo(recipe)
            assertThat(vendorProductId).isEqualTo(VENDOR_PRODUCT_ID)
            assertThat(vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
        }
    }

    @Test
    fun `savePrepackVendorMatch updates existing row when called again with the same token`() {
        savePrepackVendorMatch()
        val existing = savedMatches.single()
        every {
            writeSession.getByToken(DbFulfillmentProductVendorMatches::class, vendorMatchToken)
        } returns existing

        savePrepackVendorMatch(vendorProductId = UPDATED_VENDOR_PRODUCT_ID, vendorInventoryId = UPDATED_VENDOR_INVENTORY_ID)

        assertThat(savedMatches).hasSize(1)
        assertThat(existing.vendorProductId).isEqualTo(UPDATED_VENDOR_PRODUCT_ID)
        assertThat(existing.vendorInventoryId).isEqualTo(UPDATED_VENDOR_INVENTORY_ID)
    }

    @Test
    fun `savePrepackVendorMatch fails when existing row is soft-deleted`() {
        savePrepackVendorMatch()
        val dbExisting = savedMatches.single()
        dbExisting.softDeletePrepack()
        every {
            writeSession.getByToken(DbFulfillmentProductVendorMatches::class, vendorMatchToken)
        } returns dbExisting

        assertThatIllegalStateException().isThrownBy { savePrepackVendorMatch() }
            .withMessage("Cannot update deleted prepack vendor match $vendorMatchToken")
    }

    private fun savePrepackVendorMatch(
        vendorProductId: String = VENDOR_PRODUCT_ID,
        vendorInventoryId: String = VENDOR_INVENTORY_ID,
    ) {
        val now = clock.currentDateTime()
        writer.savePrepackVendorMatch(
            productToken = productToken,
            prepackRecipe = recipe,
            response = FulfillmentPrepackProductResponse(
                vendorMatchToken = vendorMatchToken,
                vendorProductId = vendorProductId,
                vendorInventoryId = vendorInventoryId,
                name = PREPACK_PRODUCT_NAME,
                sku = "pack-${vendorMatchToken.id}",
                createdAt = now,
                updatedAt = now,
            ),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
    }
}
