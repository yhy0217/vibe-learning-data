package com.faire.carts.duties

import com.faire.brands.BrandEvent
import com.faire.carts.ProductUpdateRefreshCartTaxDetailsEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.catalogs.products.ProductEvent
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.DISABLE_PRODUCT_UPDATE_REFRESH_CART_TAX_DETAILS_EVENT
import com.faire.shipments.CoreShipmentSetting.REFRESH_PRODUCT_CARTS_TAX_DETAILS_PAGE_SIZE
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class RefreshProductCartsTaxDetailsJobHandlerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(
            brandToken = brand.token,
        )
        settingsMutator.writeSingleValue(REFRESH_PRODUCT_CARTS_TAX_DETAILS_PAGE_SIZE, 1)
        settingsMutator.writeSingleValue(DISABLE_PRODUCT_UPDATE_REFRESH_CART_TAX_DETAILS_EVENT, false)
    }

    @Test
    @RunJobs
    fun `pagination works correctly for RefreshProductCartsTaxDetailsJob`() {
        // cart setup
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        repeat(2) {
            val retailerUser = retailerUserTesterFactory.create()
            retailerUser.addToCart(product, productOption)
        }

        jobPublisher.publish(
            RefreshProductCartsTaxDetailsJob(
                productToken = product.token,
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<RefreshProductCartsTaxDetailsJob>())
            .containsExactlyInAnyOrder(
                RefreshProductCartsTaxDetailsJob(
                    productToken = product.token,
                    pageNumber = 0,
                ),
                RefreshProductCartsTaxDetailsJob(
                    productToken = product.token,
                    pageNumber = 1,
                ),
                RefreshProductCartsTaxDetailsJob(
                    productToken = product.token,
                    pageNumber = 2,
                ),
            )

        // 2 events should be published for 2 cart items
        assertThat(eventBus.takeEvents<ProductUpdateRefreshCartTaxDetailsEvent>()).hasSize(2)
    }

    @Test
    @RunJobs
    fun `ProductUpdateRefreshCartTaxDetailsEvent published for carts with updated product certifications`() {
        // cart setup
        val product1Option = testSetupHelper.createProductOption(productToken = product.token)

        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val product2Option = testSetupHelper.createProductOption(productToken = product2.token)

        val retailerUser1 = retailerUserTesterFactory.create()
        val retailerUser2 = retailerUserTesterFactory.create()

        val cart1ItemToken = retailerUser1.addToCart(product, product1Option).singleAddedItemToken()
        val cart1ItemToken2 = retailerUser1.addToCart(product2, product2Option).singleAddedItemToken()
        val cart1Token = retailerUser1.cartToken

        val cart2ItemToken = retailerUser2.addToCart(product, product1Option).singleAddedItemToken()
        val cart2Token = retailerUser2.cartToken

        jobPublisher.publish(
            RefreshProductCartsTaxDetailsJob(
                productToken = product.token,
            ),
        )

        // ProductUpdateRefreshCartTaxDetailsEvent is published only for the cart items with the updated product
        assertThat(eventBus.takeEvents<ProductUpdateRefreshCartTaxDetailsEvent>())
            .containsExactlyInAnyOrder(
                ProductUpdateRefreshCartTaxDetailsEvent(
                    cartToken = cart1Token,
                    modifiedCartItemTokens = setOf(cart1ItemToken),
                    brandToken = brand.token,
                ),
                ProductUpdateRefreshCartTaxDetailsEvent(
                    cartToken = cart2Token,
                    modifiedCartItemTokens = setOf(cart2ItemToken),
                    brandToken = brand.token,
                ),
            )

        jobPublisher.publish(
            RefreshProductCartsTaxDetailsJob(
                productToken = product2.token,
            ),
        )

        // ProductUpdateRefreshCartTaxDetailsEvent is published just for cart item with second product
        assertThat(eventBus.takeEvents<ProductUpdateRefreshCartTaxDetailsEvent>())
            .singleElement()
            .isEqualTo(
                ProductUpdateRefreshCartTaxDetailsEvent(
                    cartToken = cart1Token,
                    modifiedCartItemTokens = setOf(cart1ItemToken2),
                    brandToken = brand.token,
                ),
            )
    }

    @Test
    @RunJobs
    fun `events are skipped when product update refresh cart tax details event is disabled`() {
        settingsMutator.writeSingleValue(DISABLE_PRODUCT_UPDATE_REFRESH_CART_TAX_DETAILS_EVENT, true)

        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption)

        jobPublisher.publish(
            RefreshProductCartsTaxDetailsJob(
                productToken = product.token,
            ),
        )

        // No events should be published when the setting is enabled
        assertThat(eventBus.takeEvents<ProductUpdateRefreshCartTaxDetailsEvent>()).isEmpty()

        // No further pagination jobs should be published (early return)
        assertThat(jobPublisher.takePublishedJobs<RefreshProductCartsTaxDetailsJob>())
            .containsExactly(
                RefreshProductCartsTaxDetailsJob(
                    productToken = product.token,
                    pageNumber = 0,
                ),
            )
    }
}
