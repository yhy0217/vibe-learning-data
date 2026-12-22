package com.faire.layout.product_page

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_BRAND_DETAILS_261126
import com.faire.layout.LayoutSetting.PDP_REC_SUBTITLES_261105
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product.CountType
import com.faire.settings.MobilePDPSettings.PDP_MESSAGE_ENTRYPOINT_TOP_NAV_261015
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMiniShopBrandHeaderRecommenderTest {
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
    private lateinit var product2: ProductEvent
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product1 = testSetupHelper.createProductForBrand(brandToken = brand.token)
        product2 = testSetupHelper.createProductForBrand(brandToken = brand.token)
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
    fun `mini shop brand header appears in product page response`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_BRAND_DETAILS_261126, false)
        actionScopedRequestInformationProvider.asMobileClient {
            val response = retailerUser.getProductPageSDUIComponents(productToken = product1.token)
            val components = response.getComponents()

            // Verify that a component related to the mini shop brand header is present
            val miniShopHeaderComponent = components.firstOrNull { component ->
                component.headerComponent != null
            }

            assertThat(miniShopHeaderComponent).isNotNull()
            assertThat(miniShopHeaderComponent?.loggingData?.componentName)
                .isEqualTo("android_product_page_more_from_maker_header")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop brand header is a brand details component on mobile when the setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_BRAND_DETAILS_261126, true)
        settingsMutator.writeSingleValue(PDP_MESSAGE_ENTRYPOINT_TOP_NAV_261015, true)
        settingsMutator.writeSingleValue(PDP_REC_SUBTITLES_261105, false)
        actionScopedRequestInformationProvider.asMobileClient {
            val components = retailerUser.getProductPageSDUIComponents(productToken = product1.token).getComponents()

            val miniShopHeaderComponent = components.single {
                it.loggingData?.componentName == "android_product_page_more_from_maker_header"
            }

            assertThat(miniShopHeaderComponent.headerComponent).isNull()
            assertThat(miniShopHeaderComponent.brandDetailsComponent?.brandName).isEqualTo(brand.name)
        }
    }
}
