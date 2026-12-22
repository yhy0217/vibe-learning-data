package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.DisplayPageType
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

/*
 * This is a port of ProductPageSDUITest with necessary changes made to get it working in layout
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class GetLayoutV3ActionProductPageTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    private lateinit var product: ProductEvent

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `non-existent product token`() {
        assertThatThrownBy {
            retailerUser.getProductPage(productToken = "p_nonexistent".toToken())
        }.isNotFound()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `invalid product token`() {
        val invalidToken = "invalid".toToken<PRODUCT>()
        TestErrorAppender.takeLastMessageContaining("Invalid token")

        assertThatThrownBy {
            retailerUser.getProductPage(productToken = invalidToken)
        }.isBadRequest()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `test retailer`() {
        val response = retailerUser.getProductPage(productToken = product.token)
        assertThat(response.layoutElements).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `throws exception when there isn't a product token`() {
        actionScopedRequestInformationProvider.asMobileClient {
            assertThatThrownBy {
                retailerUser.getProductPageSDUIComponents(productToken = null)
            }.isNotFound()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logged out user can access product page SDUI endpoint`() {
        val loggedOutUser = anonymousUserTesterFactory.create()
        actionScopedRequestInformationProvider.asMobileClient {
            val viewLayout = loggedOutUser.getProductPageSDUIComponents(product.token)
            assertThat(viewLayout).isNotNull()
        }
    }

    @Disabled("This test is ignored until the rest of recommenders are migrated")
    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `builds view layout logging data correctly`() {
        actionScopedRequestInformationProvider.asMobileClient {
            val viewLayout = retailerUser.getProductPageSDUIComponents(product.token)
            with(viewLayout.loggingData!!) {
                assertThat(viewDisplayPage).isEqualTo(DisplayPageType.PRODUCT_PAGE)
                assertThat(viewInstanceIdentifier).isEqualTo(product.token.id)
            }
        }
    }
}
