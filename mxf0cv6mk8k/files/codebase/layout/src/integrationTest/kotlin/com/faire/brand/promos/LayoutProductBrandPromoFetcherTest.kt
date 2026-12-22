package com.faire.brand.promos

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.crm.brand.createBrandPromoCollectionRetailerTarget
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.Order
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class LayoutProductBrandPromoFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var productBrandPromoFetcher: ProductBrandPromoFetcher

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `specific retailers audience requires retailer target mapping`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
        val productToken = testSetupHelper.createProductForBrand(brandToken).token
        val promoCollectionEvent = testSetupHelper.createProductBrandPromo(
            productToken = productToken,
            brandToken = brandToken,
            retailerAudience = BrandPromoCollection.RetailerAudience.SPECIFIC_RETAILERS,
        )

        val eligibleRetailer = retailerUserTesterFactory.create()
        val ineligibleRetailer = retailerUserTesterFactory.create()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = promoCollectionEvent.token,
            retailerToken = eligibleRetailer.token,
            deleted = false,
        )

        val eligiblePromo = fetchPromo(
            retailerUser = eligibleRetailer,
            brandToken = brandToken,
            productToken = productToken,
        )
        val ineligiblePromo = fetchPromo(
            retailerUser = ineligibleRetailer,
            brandToken = brandToken,
            productToken = productToken,
        )

        assertThat(eligiblePromo).isNotNull()
        assertThat(eligiblePromo?.token).isEqualTo(promoCollectionEvent.brandPromos.single().token.id)
        assertThat(ineligiblePromo).isNull()
    }

    @Test
    fun `brand crm segment audience requires retailer target mapping`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
        val productToken = testSetupHelper.createProductForBrand(brandToken).token
        val promoCollectionEvent = testSetupHelper.createProductBrandPromo(
            productToken = productToken,
            brandToken = brandToken,
            retailerAudience = BrandPromoCollection.RetailerAudience.BRAND_CRM_SEGMENT,
        )

        val eligibleRetailer = retailerUserTesterFactory.create()
        val ineligibleRetailer = retailerUserTesterFactory.create()

        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = promoCollectionEvent.token,
            retailerToken = eligibleRetailer.token,
            deleted = false,
        )

        val eligiblePromo = fetchPromo(
            retailerUser = eligibleRetailer,
            brandToken = brandToken,
            productToken = productToken,
        )
        val ineligiblePromo = fetchPromo(
            retailerUser = ineligibleRetailer,
            brandToken = brandToken,
            productToken = productToken,
        )

        assertThat(eligiblePromo?.token).isEqualTo(promoCollectionEvent.brandPromos.single().token.id)
        assertThat(ineligiblePromo).isNull()
    }

    @Test
    fun `new retailers audience excludes uncanceled orders including sample and non processing parent orders`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
        val productToken = testSetupHelper.createProductForBrand(brandToken).token
        val promoCollectionEvent = testSetupHelper.createProductBrandPromo(
            productToken = productToken,
            brandToken = brandToken,
            retailerAudience = BrandPromoCollection.RetailerAudience.NEW_RETAILERS,
        )
        val expectedPromoToken = promoCollectionEvent.brandPromos.single().token.id

        val newRetailer = retailerUserTesterFactory.create()
        val canceledOrderRetailer = retailerUserTesterFactory.create()
        val existingOrderRetailer = retailerUserTesterFactory.create()
        val sampleOrderRetailer = retailerUserTesterFactory.create()
        val validatingOrderRetailer = retailerUserTesterFactory.create()

        testSetupHelper.createBrandOrder(
            retailerToken = canceledOrderRetailer.token,
            brandToken = brandToken,
            state = BrandOrder.State.CANCELED,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = existingOrderRetailer.token,
            brandToken = brandToken,
            state = BrandOrder.State.NEW,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = sampleOrderRetailer.token,
            brandToken = brandToken,
            state = BrandOrder.State.NEW,
            isSampleOrder = true,
        )
        val validatingParentOrder = testSetupHelper.createOrder(
            retailerToken = validatingOrderRetailer.token,
            state = Order.State.VALIDATING,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = validatingOrderRetailer.token,
            brandToken = brandToken,
            state = BrandOrder.State.NEW,
            orderToken = validatingParentOrder.token,
        )

        assertThat(fetchPromo(newRetailer, brandToken, productToken)?.token).isEqualTo(expectedPromoToken)
        assertThat(fetchPromo(canceledOrderRetailer, brandToken, productToken)?.token).isEqualTo(expectedPromoToken)
        assertThat(fetchPromo(existingOrderRetailer, brandToken, productToken)).isNull()
        assertThat(fetchPromo(sampleOrderRetailer, brandToken, productToken)).isNull()
        assertThat(fetchPromo(validatingOrderRetailer, brandToken, productToken)).isNull()
    }

    @Test
    fun `existing retailers audience includes sample and non processing parent orders and ignores canceled orders`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
        val productToken = testSetupHelper.createProductForBrand(brandToken).token
        val promoCollectionEvent = testSetupHelper.createProductBrandPromo(
            productToken = productToken,
            brandToken = brandToken,
            retailerAudience = BrandPromoCollection.RetailerAudience.EXISTING_RETAILERS,
        )
        val expectedPromoToken = promoCollectionEvent.brandPromos.single().token.id

        val newRetailer = retailerUserTesterFactory.create()
        val canceledOrderRetailer = retailerUserTesterFactory.create()
        val existingOrderRetailer = retailerUserTesterFactory.create()
        val sampleOrderRetailer = retailerUserTesterFactory.create()
        val validatingOrderRetailer = retailerUserTesterFactory.create()

        testSetupHelper.createBrandOrder(
            retailerToken = canceledOrderRetailer.token,
            brandToken = brandToken,
            state = BrandOrder.State.CANCELED,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = existingOrderRetailer.token,
            brandToken = brandToken,
            state = BrandOrder.State.NEW,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = sampleOrderRetailer.token,
            brandToken = brandToken,
            state = BrandOrder.State.NEW,
            isSampleOrder = true,
        )
        val validatingParentOrder = testSetupHelper.createOrder(
            retailerToken = validatingOrderRetailer.token,
            state = Order.State.VALIDATING,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = validatingOrderRetailer.token,
            brandToken = brandToken,
            state = BrandOrder.State.NEW,
            orderToken = validatingParentOrder.token,
        )

        assertThat(fetchPromo(newRetailer, brandToken, productToken)).isNull()
        assertThat(fetchPromo(canceledOrderRetailer, brandToken, productToken)).isNull()
        assertThat(fetchPromo(existingOrderRetailer, brandToken, productToken)?.token).isEqualTo(expectedPromoToken)
        assertThat(fetchPromo(sampleOrderRetailer, brandToken, productToken)?.token).isEqualTo(expectedPromoToken)
        assertThat(fetchPromo(validatingOrderRetailer, brandToken, productToken)?.token).isEqualTo(expectedPromoToken)
    }

    @Test
    fun `mixed audience batch resolves each product promo`() {
        val allRetailersBrand = testSetupHelper.createBrand(initialProductCount = 0).token
        val newRetailersBrand = testSetupHelper.createBrand(initialProductCount = 0).token
        val existingRetailersBrand = testSetupHelper.createBrand(initialProductCount = 0).token
        val targetedBrand = testSetupHelper.createBrand(initialProductCount = 0).token

        val allRetailersProduct = testSetupHelper.createProductForBrand(allRetailersBrand).token
        val newRetailersProduct = testSetupHelper.createProductForBrand(newRetailersBrand).token
        val existingRetailersProduct = testSetupHelper.createProductForBrand(existingRetailersBrand).token
        val targetedProduct = testSetupHelper.createProductForBrand(targetedBrand).token

        val allRetailersPromo = testSetupHelper.createProductBrandPromo(
            productToken = allRetailersProduct,
            brandToken = allRetailersBrand,
            retailerAudience = BrandPromoCollection.RetailerAudience.ALL_RETAILERS,
        )
        val newRetailersPromo = testSetupHelper.createProductBrandPromo(
            productToken = newRetailersProduct,
            brandToken = newRetailersBrand,
            retailerAudience = BrandPromoCollection.RetailerAudience.NEW_RETAILERS,
        )
        val existingRetailersPromo = testSetupHelper.createProductBrandPromo(
            productToken = existingRetailersProduct,
            brandToken = existingRetailersBrand,
            retailerAudience = BrandPromoCollection.RetailerAudience.EXISTING_RETAILERS,
        )
        val targetedPromo = testSetupHelper.createProductBrandPromo(
            productToken = targetedProduct,
            brandToken = targetedBrand,
            retailerAudience = BrandPromoCollection.RetailerAudience.SPECIFIC_RETAILERS,
        )

        val retailer = retailerUserTesterFactory.create()
        testSetupHelper.createBrandOrder(
            retailerToken = retailer.token,
            brandToken = existingRetailersBrand,
            state = BrandOrder.State.NEW,
        )
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = targetedPromo.token,
            retailerToken = retailer.token,
            deleted = false,
        )

        val products = setOf(
            ProductData(brandToken = allRetailersBrand, productToken = allRetailersProduct, testerPrice = null),
            ProductData(brandToken = newRetailersBrand, productToken = newRetailersProduct, testerPrice = null),
            ProductData(
                brandToken = existingRetailersBrand,
                productToken = existingRetailersProduct,
                testerPrice = null,
            ),
            ProductData(brandToken = targetedBrand, productToken = targetedProduct, testerPrice = null),
        )
        val results = retailer.wrapAuthenticated(productBrandPromoFetcher)
            .fetchPromosForProducts(products, retailerToken = retailer.token)

        with(results) {
            assertThat(getOrThrow(allRetailersProduct)?.token)
                .isEqualTo(allRetailersPromo.brandPromos.single().token.id)
            assertThat(getOrThrow(newRetailersProduct)?.token)
                .isEqualTo(newRetailersPromo.brandPromos.single().token.id)
            assertThat(getOrThrow(existingRetailersProduct)?.token)
                .isEqualTo(existingRetailersPromo.brandPromos.single().token.id)
            assertThat(getOrThrow(targetedProduct)?.token)
                .isEqualTo(targetedPromo.brandPromos.single().token.id)
        }
    }

    private fun fetchPromo(
        retailerUser: RetailerUserTester,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): BrandPromo? {
        val productData = ProductData(brandToken = brandToken, productToken = productToken, testerPrice = null)
        return retailerUser.wrapAuthenticated(productBrandPromoFetcher)
            .fetchPromosForProducts(setOf(productData), retailerToken = retailerUser.token)
            .getOrThrow(productToken)
    }
}
