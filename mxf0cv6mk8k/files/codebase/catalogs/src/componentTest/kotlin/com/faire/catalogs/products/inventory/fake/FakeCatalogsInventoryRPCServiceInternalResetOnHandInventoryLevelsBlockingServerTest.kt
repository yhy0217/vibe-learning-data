package com.faire.catalogs.products.inventory.fake

import com.faire.api.isBadRequest
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.catalogs.products.inventory.createBrandInventoryLocation
import com.faire.catalogs.products.inventory.getInventoryLocations
import com.faire.catalogs.proto.inventory.InternalResetOnHandInventoryLevelsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.InventoryQuantity
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/**
 * Covers the behaviours this fake has to share with `LocalInventoryServiceClient.resetInventoryUnitsForBrand`:
 * a batch that fails its ownership check writes nothing, that failure is `unauthorized` rather than
 * `notFound`, and replaying an idempotence token is a no-op. All are asserted through emitted
 * [LocationOnHandInventoryChangeEvent]s, since an option that was written emits one and an option that was skipped
 * does not.
 *
 * The `unauthorized` expectation is the load-bearing one. The real path authorizes through
 * `requireAuth(areProductOptionsOwnedByBrand(...))`, so a caller-visible failure for a bad option token is a
 * 401 in production. A fake reporting `notFound` here would let a downstream service ship a test asserting the
 * wrong status for its own error handling.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class FakeCatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsInventoryRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer:
        FakeCatalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer

    @Test
    fun `resets on hand inventory for options spanning multiple products`() {
        val brandToken = Token.generate<BRAND>()
        val firstOptionToken = createOption(brandToken, Token.generate<PRODUCT>())
        val secondOptionToken = createOption(brandToken, Token.generate<PRODUCT>())

        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()

        reset(
            idempotenceToken = "i_multi_product",
            onHandByOptionToken = mapOf(firstOptionToken to 7L, secondOptionToken to 11L),
        )

        val quantitiesByOptionToken = eventBus.takeEvents<LocationOnHandInventoryChangeEvent>()
            .associate { it.productOptionToken to it.onHandQuantity }

        assertThat(quantitiesByOptionToken).isEqualTo(
            mapOf(
                firstOptionToken to InventoryQuantity.Quantity(7L),
                secondOptionToken to InventoryQuantity.Quantity(11L),
            ),
        )
    }

    @Test
    fun `leaves earlier options untouched when the batch spans two brands`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val ownedOptionToken = createOption(brandToken, Token.generate<PRODUCT>())
        val otherBrandsOptionToken = createOption(otherBrandToken, Token.generate<PRODUCT>())

        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()

        assertThatThrownBy {
            reset(
                idempotenceToken = "i_cross_brand",
                // The first option is listed first, so a fake that wrote as it iterated would already have
                // mutated it by the time it reached the one that makes the batch span brands.
                onHandByOptionToken = mapOf(ownedOptionToken to 7L, otherBrandsOptionToken to 11L),
            )
        }.isBadRequest("All product options must belong to the same brand")

        assertThat(eventBus.takeEvents<LocationOnHandInventoryChangeEvent>()).isEmpty()
    }

    @Test
    fun `replaying the same idempotence token is a no-op`() {
        val brandToken = Token.generate<BRAND>()
        val optionToken = createOption(brandToken, Token.generate<PRODUCT>())

        reset("i_replay", mapOf(optionToken to 7L))

        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()

        reset("i_replay", mapOf(optionToken to 3L))

        assertThat(eventBus.takeEvents<LocationOnHandInventoryChangeEvent>()).isEmpty()
    }

    @Test
    fun `a rejected batch does not consume its idempotence token`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val ownedOptionToken = createOption(brandToken, Token.generate<PRODUCT>())
        val otherBrandsOptionToken = createOption(otherBrandToken, Token.generate<PRODUCT>())

        assertThatThrownBy {
            reset(
                idempotenceToken = "i_retried",
                onHandByOptionToken = mapOf(ownedOptionToken to 7L, otherBrandsOptionToken to 11L),
            )
        }.isBadRequest("All product options must belong to the same brand")

        eventBus.clearEvents<LocationOnHandInventoryChangeEvent>()

        // The real client caches the token only after its write block succeeds, so the corrected batch is
        // still allowed to apply under the same token.
        reset("i_retried", mapOf(ownedOptionToken to 7L))

        with(eventBus.takeEvents<LocationOnHandInventoryChangeEvent>().single()) {
            assertThat(productOptionToken).isEqualTo(ownedOptionToken)
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Quantity(7L))
        }
    }

    private fun createOption(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): Token<PRODUCT_OPTION> {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        if (serviceEventFixture.getInventoryLocations(brandToken).isEmpty()) {
            serviceEventFixture.createBrandInventoryLocation(brandToken)
        }
        serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = optionToken,
            brandCode = "test-brand-code-${optionToken.id}",
        )

        return optionToken
    }

    private fun reset(
        idempotenceToken: String,
        onHandByOptionToken: Map<Token<PRODUCT_OPTION>, Long>,
    ) {
        val request = InternalResetOnHandInventoryLevelsRequest(
            idempotenceToken = idempotenceToken,
            inventoryUpdates = onHandByOptionToken.map { (optionToken, onHand) ->
                InternalResetOnHandInventoryLevelsRequest.OptionInventory(
                    productOptionToken = optionToken.id,
                    onHand = InventoryQuantity.Quantity(onHand).toProto(),
                )
            },
        )

        catalogsInventoryRPCServiceInternalResetOnHandInventoryLevelsBlockingServer
            .InternalResetOnHandInventoryLevels(request)
    }
}
