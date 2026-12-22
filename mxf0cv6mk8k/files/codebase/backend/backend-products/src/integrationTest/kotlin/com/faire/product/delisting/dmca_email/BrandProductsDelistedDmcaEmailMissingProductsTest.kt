package com.faire.product.delisting.dmca_email

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.email.EmailSender
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED_DMCA
import com.faire.email.TestOutgoingEmailService
import com.faire.product.delisting.BrandProductsDelistedDmcaEmailData
import com.faire.product.feature.ProductDelistingFeatureTestModule
import com.faire.product.feature.ProductReadBrandUsersFeatureTestModule
import com.faire.product.feature.ProductReadFeatureTestModule
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.test.BrandBuilder
import com.faire.test.RunJobs
import com.faire.test.feature.FeatureTestModules
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_DELISTING)
@MiskTest(startService = true)
internal class BrandProductsDelistedDmcaEmailMissingProductsTest {
    @MiskTestModule
    private val module = FeatureTestModules.combine(
        ProductReadFeatureTestModule,
        ProductReadBrandUsersFeatureTestModule,
        ProductDelistingFeatureTestModule,
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var emailSender: EmailSender

    @Inject
    private lateinit var outgoingEmailService: TestOutgoingEmailService

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        val brand = brandBuilderProvider.get()
            .setName("Test Brand")
            .build()
        brandUserTesterFactory.create(brand.token!!)
        brandToken = brand.token!!.toToken()
    }

    @Test
    @RunJobs
    fun `email is skipped when no product names found`() {
        val invalidProductTokens = listOf(Token.generate<PRODUCT>(), Token.generate<PRODUCT>())

        emailSender.sendNow(
            template = BRAND_PRODUCTS_DELISTED_DMCA,
            toBrand = brandToken,
            data = BrandProductsDelistedDmcaEmailData(
                brandToken = brandToken,
                delistedProductTokens = invalidProductTokens,
                delistReason = DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT,
                reportingPartyName = "Hasbro Inc",
            ),
            idempotenceToken = "DMCA_EMAIL_NO_PRODUCTS:${clock.currentTimeMillis()}",
        )

        assertThat(outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED_DMCA)).isNull()
    }
}
