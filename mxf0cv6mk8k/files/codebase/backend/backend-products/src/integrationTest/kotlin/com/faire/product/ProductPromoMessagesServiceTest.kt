package com.faire.product

import com.faire.api.isIllegalStateException
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.exclusivity_promo.BackendExclusivityPromoModule
import com.faire.retailers.getRetailer
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
@ShareInjectorByModule(
    moduleName = "ProductIntegrationTestModules",
    modules = [
        BackendExclusivityAgreementModule::class,
        BackendExclusivityPromoModule::class,
    ],
)
internal class ProductPromoMessagesServiceTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withRealEmailSender()
        .addOverrideModules(ProductIntegrationTestModules)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productPromoMessagesService: ProductPromoMessagesService

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @RunJobs
    @Test
    fun `getProductPromoMessages will fail out of action scope`() {
        val nonApparelBrand = brandBuilderProvider.get().build()
        val retailerUser = retailerUserTesterFactory.signUp { setRetailerDefaultAddress() }
        val product = productBuilderProvider.get().build(nonApparelBrand)

        assertThatThrownBy {
            val exclusivityPromoMessage = productPromoMessagesService.getExclusivityPromoMessage(
                retailerUser.getRetailer(),
                nonApparelBrand,
            )
            productPromoMessagesService.getProductPromoMessages(
                retailerUser.getRetailer(),
                product.token!!.toToken(),
                nonApparelBrand,
                null,
                suppressBannersUnderAboveTheFoldRedesign = false,
                hasExclusivityPromoMessage = exclusivityPromoMessage != null,
            ).messages
        }.isIllegalStateException("Attempted to get null session")
    }
}
