package com.faire.catalogs.products.fulfillment

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.products.fulfillment.endpoint.InternalMoveProductOptionsToMultiLocationInventoryAction
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentStrategyService
import com.faire.catalogs.proto.InternalMoveProductOptionsToMultiLocationInventoryRequest
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.InventoryQuantity as ProtoInventoryQuantity

private object InternalMoveProductOptionsToMultiLocationInventoryActionTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class InternalMoveProductOptionsToMultiLocationInventoryActionTest {
    @MiskTestModule
    private val module = InternalMoveProductOptionsToMultiLocationInventoryActionTestModule

    @Inject
    private lateinit var action: InternalMoveProductOptionsToMultiLocationInventoryAction

    @Inject
    private lateinit var fulfillmentStrategyService: ProductOptionFulfillmentStrategyService

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var brandLocationToken: Token<INVENTORY_LOCATION>
    private lateinit var faireLocationToken: Token<INVENTORY_LOCATION>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var firstOptionToken: Token<PRODUCT_OPTION>
    private lateinit var secondOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandLocationToken = findOrCreateLocation(InventoryLocationManagedBy.BRAND)
        faireLocationToken = findOrCreateLocation(InventoryLocationManagedBy.FAIRE)
        val dbProduct = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        productToken = dbProduct.token!!.toToken()
        firstOptionToken = dbProduct.options[0].token!!.toToken()
        secondOptionToken = dbProduct.options[1].token!!.toToken()
        fulfillmentStrategyService.updateFulfillmentStrategies(
            listOf(firstOptionToken, secondOptionToken).map { optionToken ->
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = optionToken.id,
                    fulfillmentStrategy = FULFILLED_BY_FAIRE,
                )
            },
        )
    }

    @Test
    fun `moves each option's on-hand to both locations and switches its strategy`() {
        move(
            optionMove(firstOptionToken, faireOnHand = 7, brandOnHand = InventoryQuantity.Untracked),
            optionMove(secondOptionToken, faireOnHand = 0, brandOnHand = InventoryQuantity.Quantity.Zero),
        )

        assertThat(onHandAt(faireLocationToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                firstOptionToken to InventoryQuantity.Quantity(7),
                secondOptionToken to InventoryQuantity.Quantity.Zero,
            ),
        )
        assertThat(onHandAt(brandLocationToken)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                firstOptionToken to InventoryQuantity.Untracked,
                secondOptionToken to InventoryQuantity.Quantity.Zero,
            ),
        )
        assertThat(strategies()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                firstOptionToken to FULFILLED_BY_FAIRE_MULTI_LOCATION,
                secondOptionToken to FULFILLED_BY_FAIRE_MULTI_LOCATION,
            ),
        )
    }

    @Test
    fun `leaves the brand location's on-hand as is when asked to`() {
        move(optionMove(firstOptionToken, faireOnHand = 0, brandOnHand = InventoryQuantity.Quantity.Zero))
        val brandLocationOnHandBefore = onHandAt(brandLocationToken).getValue(secondOptionToken)

        move(optionMove(secondOptionToken, faireOnHand = 0, brandOnHand = null))

        assertThat(onHandAt(brandLocationToken).getValue(secondOptionToken)).isEqualTo(brandLocationOnHandBefore)
        assertThat(strategies().getValue(secondOptionToken)).isEqualTo(FULFILLED_BY_FAIRE_MULTI_LOCATION)
    }

    @Test
    fun `skips options that are already on the multi-location strategy`() {
        move(optionMove(firstOptionToken, faireOnHand = 7, brandOnHand = InventoryQuantity.Untracked))

        move(optionMove(firstOptionToken, faireOnHand = 2, brandOnHand = InventoryQuantity.Quantity.Zero))

        assertThat(onHandAt(faireLocationToken).getValue(firstOptionToken)).isEqualTo(InventoryQuantity.Quantity(7))
        assertThat(onHandAt(brandLocationToken).getValue(firstOptionToken)).isEqualTo(InventoryQuantity.Untracked)
    }

    @Test
    fun `rejects the whole request when an option belongs to another product`() {
        val otherOptionToken = productBuilderProvider.get().build(brand).options.single().token!!
            .toToken<PRODUCT_OPTION>()
        val faireLocationOnHandBefore = onHandAt(faireLocationToken)
        val brandLocationOnHandBefore = onHandAt(brandLocationToken)

        assertThatThrownBy {
            move(
                optionMove(firstOptionToken, faireOnHand = 7, brandOnHand = InventoryQuantity.Untracked),
                optionMove(otherOptionToken, faireOnHand = 1, brandOnHand = InventoryQuantity.Quantity.Zero),
            )
        }.isBadRequest()

        assertThat(
            fulfillmentStrategyService.getRecordedFulfillmentStrategies(listOf(firstOptionToken, otherOptionToken)),
        ).doesNotContainValue(FULFILLED_BY_FAIRE_MULTI_LOCATION)
        assertThat(onHandAt(faireLocationToken)).isEqualTo(faireLocationOnHandBefore)
        assertThat(onHandAt(brandLocationToken)).isEqualTo(brandLocationOnHandBefore)
    }

    @Test
    fun `rejects a negative Faire location on-hand`() {
        assertThatThrownBy {
            move(optionMove(firstOptionToken, faireOnHand = -1, brandOnHand = InventoryQuantity.Quantity.Zero))
        }.isBadRequest()
    }

    @Test
    fun `rejects an inventory quantity without a type`() {
        assertThatThrownBy {
            move(
                optionMove(firstOptionToken, faireOnHand = 1, brandOnHand = null)
                    .copy(brandLocationOnHand = ProtoInventoryQuantity()),
            )
        }.isBadRequest()
    }

    private fun move(vararg optionMoves: InternalMoveProductOptionsToMultiLocationInventoryRequest.OptionMove) {
        action.InternalMoveProductOptionsToMultiLocationInventory(
            InternalMoveProductOptionsToMultiLocationInventoryRequest(
                productToken = productToken.id,
                optionMoves = optionMoves.toList(),
            ),
        )
    }

    private fun optionMove(
        productOptionToken: Token<PRODUCT_OPTION>,
        faireOnHand: Long,
        brandOnHand: InventoryQuantity?,
    ) = InternalMoveProductOptionsToMultiLocationInventoryRequest.OptionMove(
        productOptionToken = productOptionToken.id,
        faireLocationOnHand = InventoryQuantity.Quantity(faireOnHand).toProto(),
        brandLocationOnHand = brandOnHand?.toProto(),
    )

    private fun strategies(): Map<Token<PRODUCT_OPTION>, ProductOptionFulfillmentStrategy> =
        fulfillmentStrategyService.getRecordedFulfillmentStrategies(listOf(firstOptionToken, secondOptionToken))

    private fun onHandAt(
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> =
        transactor.callPrimaryReadOnly { session ->
            ProductOptionLocationAvailableInventoryUnitQueries.findByProductOptionTokensAndInventoryLocationToken(
                session = session,
                productOptionTokens = listOf(firstOptionToken, secondOptionToken),
                inventoryLocationToken = inventoryLocationToken,
            ).associate { it.productOptionToken to it.replicatedOnHandUnits }
        }

    private fun findOrCreateLocation(managedBy: InventoryLocationManagedBy): Token<INVENTORY_LOCATION> =
        transactor.callPrimary { session ->
            val dbLocation = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                session = session,
                brandToken = brand.token,
                managedBy = managedBy,
            ) ?: inventoryLocationService.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>(),
                managedBy = managedBy,
            )
            dbLocation.token
        }
}
