package com.faire.product_based_collections

import com.faire.carts.addDisplayProductToCartV2
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.response_filters.ProductTileImpressionRecordingTestFilter
import com.faire.orders.advanceToBrandContacted
import com.faire.orders.brand_orders.getBrandOrderDetails
import com.faire.orders.getRetailerOrderDetails
import com.faire.orders.submitOrder
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductOption
import com.faire.scenario.TestScenarioRunner
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByFingerprint
import com.faire.test_scenario.PbcFreeDisplayPromoTestScenario
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionPromoCheckoutTest {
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

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var retailerUserTester: RetailerUserTester

    private lateinit var productBasedCollection: ProductBasedCollection
    private lateinit var displayProductTile: LeanProductTile

    private lateinit var collectionProduct1: Product
    private lateinit var collectionProduct2: Product

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(pbcFreeDisplayPromoTestScenario)
        retailerUserTester = testScenario.retailerUserTester

        productBasedCollection = testScenario.productBasedCollection
        brandUserTester = testScenario.brandUserTester

        collectionProduct1 = testScenario.collectionProduct1
        collectionProduct2 = testScenario.collectionProduct2

        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        displayProductTile = retailerUserTester.getRetailerProductBasedCollectionDisplayProductTile(
            token = productBasedCollection.token!!.toToken(),
        )
    }

    @Test
    @RunJobs
    fun `display order items have DISPLAY productOptionType set`() {
        retailerUserTester.addDisplayProductToCartV2(
            displayProductTile = displayProductTile,
            productsToAddToCart = listOf(collectionProduct1, collectionProduct2),
            casesProductsToAddToCart = 10L,
        )

        val orderTester = retailerUserTester.submitOrder()
            .advanceToBrandContacted()

        // Test brand response
        val brandOrderToken = orderTester.getBrandOrderToken()
        val brandOrderDetails = brandUserTester.getBrandOrderDetails(brandOrderToken)

        assertThat(brandOrderDetails.brandOrder!!.state!!).isEqualTo(BrandOrder.State.BRAND_CONTACTED)
        assertThat(brandOrderDetails.items)
            .extracting<Triple<Token<PRODUCT>, ProductOption.Type, Long>> {
                Triple(it.productToken!!.toToken(), it.productOptionType!!, it.itemQuantity!!)
            }
            .containsExactlyInAnyOrder(
                Triple(collectionProduct1.token!!.toToken(), ProductOption.Type.REGULAR, 10L),
                Triple(collectionProduct2.token!!.toToken(), ProductOption.Type.REGULAR, 10L),
                Triple(displayProductTile.product!!.token!!.toToken(), ProductOption.Type.DISPLAY, 1L),
            )

        // Test retailer response
        val orderToken = orderTester.getOrderToken()
        assertThat(retailerUserTester.getRetailerOrderDetails(orderToken, brandUserTester.brandToken).items)
            .extracting<Triple<Token<PRODUCT>, ProductOption.Type, Long>> {
                Triple(it.productToken!!.toToken(), it.productOptionType!!, it.itemQuantity!!)
            }
            .containsExactlyInAnyOrder(
                Triple(collectionProduct1.token!!.toToken(), ProductOption.Type.REGULAR, 10L),
                Triple(collectionProduct2.token!!.toToken(), ProductOption.Type.REGULAR, 10L),
                Triple(displayProductTile.product!!.token!!.toToken(), ProductOption.Type.DISPLAY, 1L),
            )
    }
}
