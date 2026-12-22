package com.faire.layout.product_page

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.OnClickEventNames.SHOP_ALL_BUTTON
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.product.CountType
import com.faire.proto.data.WebClientSize
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Integration coverage for [ProductPageMiniShopShopAllButtonProducerRecommender], exercising the full
 * product-page SDUI pipeline (Guice online-recommender wiring + button builder). This is a
 * regression test for a bug where the recommender was listed in [ProductPageRecommenderSource]
 * (which only controls template ordering) but never bound via `bindOnlineRecommenders`, so it was
 * never invoked and the "Shop all" button silently never appeared.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMiniShopShopAllButtonProducerRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product1: ProductEvent
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_BTF_260810, true)

        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 2,
        )
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `shop all button appears unscoped on the Android app, which is in the redesign audience`() {
        actionScopedRequestInformationProvider.asMobileClient {
            val response = retailerUser.getProductPageSDUIComponents(productToken = product1.token)
            val components = response.getComponents()

            val shopAllButtonComponent = components.firstOrNull { component ->
                component.loggingData?.componentName?.endsWith(SHOP_ALL_BUTTON) == true
            }

            assertThat(shopAllButtonComponent).isNotNull()
            // The app has no responsive breakpoints, so the button is not viewport-scoped there.
            assertThat(shopAllButtonComponent?.viewports).isEmpty()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `shop all button appears scoped to the mobile viewport on web when PDP redesign is enabled`() {
        actionScopedRequestInformationProvider.asWebBrowser {
            val response = retailerUser.getProductPageSDUIComponents(productToken = product1.token)
            val components = response.getComponents()

            val shopAllButtonComponent = components.firstOrNull { component ->
                component.loggingData?.componentName?.endsWith(SHOP_ALL_BUTTON) == true
            }

            assertThat(shopAllButtonComponent).isNotNull()
            assertThat(shopAllButtonComponent?.buttonComponent?.button?.button?.label)
                .isEqualTo("Shop all 2 products")
            assertThat(shopAllButtonComponent?.viewports).containsExactly(WebClientSize.MOBILE)
        }
    }
}
