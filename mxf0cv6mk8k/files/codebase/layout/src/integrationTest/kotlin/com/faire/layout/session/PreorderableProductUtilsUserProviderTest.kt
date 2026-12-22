package com.faire.layout.session

import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobHandlerScopedRunner
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.generation.HomepageLayoutCalculatorRefreshJob
import com.faire.layout.sessions.ActionScopedPreorderableProductUtilsUserProvider
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.LayoutElement
import com.faire.search.filters.products.PreorderableProductUtils
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val USER_EMAIL_ADDRESS = "buyer@retailer.com"

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@MiskTest(startService = true)
internal class PreorderableProductUtilsUserProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var preorderableProductUtilsUserProvider: ActionScopedPreorderableProductUtilsUserProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var jobHandlerScopedRunner: JobHandlerScopedRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var preorderableProductUtils: PreorderableProductUtils

    @Test
    fun `currentSessionCurrencyProvider returns the correct CurrencyUnit for the retailer`() {
        val verifiedRetailer = retailerUserTesterFactory.create(
            identityConfirmed = true,
        )
        verifiedRetailer.inSession {
            val preorderableProductUtilsUser = preorderableProductUtilsUserProvider.get()
            with(preorderableProductUtilsUser) {
                assertThat(isIdentityConfirmedRetailer).isTrue()
                assertThat(emailAddress).isEqualTo(verifiedRetailer.getRetailer().emailAddress)
            }
        }

        val unverifiedRetailer = retailerUserTesterFactory.create(
            identityConfirmed = false,
        )
        unverifiedRetailer.inSession {
            val preorderableProductUtilsUser = preorderableProductUtilsUserProvider.get()
            with(preorderableProductUtilsUser) {
                assertThat(isIdentityConfirmedRetailer).isFalse()
                assertThat(emailAddress).isEqualTo(unverifiedRetailer.getRetailer().emailAddress)
            }
        }
    }

    @Test
    fun `uses the signed-in user's email when the user is replicated`() {
        val retailerUser = retailerUserTesterFactory.create(identityConfirmed = false)
        testSetupHelper.createUser(
            retailerToken = retailerUser.getRetailer().token!!.toToken(),
            userToken = retailerUser.userToken,
            emailAddress = USER_EMAIL_ADDRESS,
        )

        retailerUser.inSession {
            assertThat(preorderableProductUtilsUserProvider.get().emailAddress).isEqualTo(USER_EMAIL_ADDRESS)
        }
    }

    @Test
    fun `a brand's CRM customer can view its preorderable products by the user's email`() {
        val brand = testSetupHelper.createBrand()
        testSetupHelper.updateShopPreferencesHidePreorderableProducts(
            brandToken = brand.token,
            hidePreorderableProducts = true,
        )
        testSetupHelper.createBrandCustomer(brandToken = brand.token, emailAddress = USER_EMAIL_ADDRESS)
        val retailerUser = retailerUserTesterFactory.create(identityConfirmed = false)
        testSetupHelper.createUser(
            retailerToken = retailerUser.getRetailer().token!!.toToken(),
            userToken = retailerUser.userToken,
            emailAddress = USER_EMAIL_ADDRESS,
        )

        val canView = retailerUser.inSession {
            preorderableProductUtils.currentSessionCanViewPreorderableProducts(
                preorderProductsUtilsUser = preorderableProductUtilsUserProvider.get(),
                brandToken = brand.token.id,
            )
        }

        assertThat(canView).isTrue()
    }

    @Test
    fun `resolves the retailer from a RetailerMqJob seed when there is no user session`() {
        val verifiedRetailer = retailerUserTesterFactory.create(
            identityConfirmed = true,
        )
        val retailerToken = verifiedRetailer.getRetailer().token!!.toToken<TokenType.RETAILER>()

        val job = HomepageLayoutCalculatorRefreshJob(
            identifier = retailerToken.id,
            refreshThresholdHours = 0,
            displayPage = LayoutElement.DisplayPage.HOMEPAGE,
            localeKey = null,
        )

        val preorderableProductUtilsUser = jobHandlerScopedRunner.runWithContextSeed(
            job,
            object : JobHandler<HomepageLayoutCalculatorRefreshJob> {
                override fun handle(job: HomepageLayoutCalculatorRefreshJob): JobRun = JobRun.done()
            },
        ) {
            preorderableProductUtilsUserProvider.get()
        }

        with(preorderableProductUtilsUser) {
            assertThat(this.retailerToken).isEqualTo(retailerToken)
            assertThat(isIdentityConfirmedRetailer).isTrue()
            assertThat(emailAddress).isEqualTo(verifiedRetailer.getRetailer().emailAddress)
            assertThat(isAdmin).isFalse()
            assertThat(isEmployee).isFalse()
            assertThat(brandToken).isNull()
        }
    }
}
