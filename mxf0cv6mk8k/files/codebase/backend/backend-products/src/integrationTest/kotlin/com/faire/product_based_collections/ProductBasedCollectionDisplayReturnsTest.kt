package com.faire.product_based_collections

import com.faire.carts.addDisplayProductToCartV2
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.response_filters.ProductTileImpressionRecordingTestFilter
import com.faire.orders.advanceToDelivered
import com.faire.orders.return_orders.getBrandOrderInformation
import com.faire.orders.submitOrder
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Product
import com.faire.scenario.TestScenarioRunner
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.test_scenario.PbcFreeDisplayPromoTestScenario
import com.faire.users.RetailerUserTester
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionDisplayReturnsTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var pbcFreeDisplayPromoTestScenario: PbcFreeDisplayPromoTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var productTileImpressionRecordingTestFilter: ProductTileImpressionRecordingTestFilter

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var collectionProduct: Product
    private lateinit var displayProductTile: LeanProductTile

    private lateinit var retailerUserTester: RetailerUserTester

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(pbcFreeDisplayPromoTestScenario)
        val productBasedCollection = testScenario.productBasedCollection.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        retailerUserTester = testScenario.retailerUserTester

        collectionProduct = testScenario.collectionProduct1

        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        displayProductTile = retailerUserTester.getRetailerProductBasedCollectionDisplayProductTile(productBasedCollection)
    }

    @Test
    fun `display products are not returnable`() {
        serviceEventFixture.updateProduct(displayProductTile.product!!.token!!.toToken()) { productEvent ->
            productEvent.copy(
                merchandisingType = Product.MerchandisingType.DISPLAY,
                nonReturnableReason = Product.NonReturnableReason.DISPLAY_PRODUCT,
            )
        }

        retailerUserTester.addDisplayProductToCartV2(
            displayProductTile = displayProductTile,
            productsToAddToCart = listOf(collectionProduct),
            casesProductsToAddToCart = 20L,
        )

        val brandOrder = retailerUserTester.submitOrder()
            .advanceToDelivered()
            .getBrandOrder()

        val returnsResponse = retailerUserTester.getBrandOrderInformation(
            orderToken = brandOrder.orderToken!!,
            brandToken = brandOrder.brandToken!!,
            brandOrderToken = brandOrder.token!!,
        )

        val collectionProductOption = collectionProduct.options.first().token!!.toToken<PRODUCT_OPTION>()
        val displayProductOptionToken = displayProductTile.selectedProductOptionToken!!.toToken<PRODUCT_OPTION>()

        assertThat(returnsResponse.productOptionReturnInfo)
            .extracting<Pair<Token<PRODUCT_OPTION>, Product.NonReturnableReason?>> { info ->
                info.productOptionToken!!.toToken<PRODUCT_OPTION>() to info.nonReturnableReasonData?.nonReturnableReason
            }
            .containsExactlyInAnyOrder(
                collectionProductOption to null,
                displayProductOptionToken to Product.NonReturnableReason.DISPLAY_PRODUCT,
            )
    }
}
