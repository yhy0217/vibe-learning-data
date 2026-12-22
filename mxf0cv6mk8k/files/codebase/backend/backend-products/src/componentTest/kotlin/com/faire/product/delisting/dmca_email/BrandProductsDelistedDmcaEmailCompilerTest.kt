package com.faire.product.delisting.dmca_email

import com.faire.brand.BrandDbSeeder
import com.faire.catalogs.products.createProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.fromJson
import com.faire.core.cache.DatabaseBackedTestWireCache
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.cache.WireCache
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.email.EmailCompilerModule
import com.faire.email.EmailSender
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED_DMCA
import com.faire.email.TestBackendEmailSendingModule
import com.faire.email.TestOutgoingEmailService
import com.faire.email_renderer.TestEmailRendererClientModule
import com.faire.email_renderer.templates.RenderBrandProductsDelistedDmcaRequest
import com.faire.email_renderer.templates.RenderBrandProductsDelistedDmcaRequest.Type
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.StringTranslator
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.delisting.BrandProductsDelistedDmcaEmailData
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.AudienceProfile
import com.faire.settings.FakeAudienceProfileLookup
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import com.faire.users.BrandUserDbSeeder
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OWNER_EMAIL = "dmca-brand-owner@test.example.com"
private const val FRENCH_OWNER_EMAIL = "dmca-french-brand-owner@test.example.com"

@TagProductArea(ProductArea.PRODUCT_DELISTING)
@MiskTest(startService = true)
internal class BrandProductsDelistedDmcaEmailCompilerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule, TestBackendProductEventConsumerModule)
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    install(NoopEventPublisherModule)
                    install(TestBackendEmailSendingModule)
                    install(TestEmailRendererClientModule)
                    install(TestJobPublisherModule())
                    install(SeededLocaleKeyModule)
                    install(
                        object : EmailCompilerModule() {
                            override fun bindEmailCompilers() {
                                template(BRAND_PRODUCTS_DELISTED_DMCA).to<BrandProductsDelistedDmcaEmailCompiler>()
                            }
                        },
                    )
                    bind<WireCache>().to<DatabaseBackedTestWireCache>()
                }
            },
        )
        .withClassUnderTest(BrandProductsDelistedDmcaEmailCompiler::class)
        .addOverrideModules(StringTranslatorModule, TestWireAdapterModule)
        .buildMiskTestModule(BrandProductsDelistedDmcaEmailCompilerTest::class)

    @Inject
    private lateinit var audienceProfileLookup: FakeAudienceProfileLookup

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var brandUserDbSeeder: BrandUserDbSeeder

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var emailSender: EmailSender

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var outgoingEmailService: TestOutgoingEmailService

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productTokens: List<Token<PRODUCT>>

    @BeforeEach
    fun setup() {
        jobPublisher.runJobs(true)

        brandToken = seedBrand("Test Brand")
        brandUserDbSeeder.seed(brandToken = brandToken, emailAddress = OWNER_EMAIL)

        // Create test products
        productTokens = listOf(
            createPublishedProduct(brandToken, "Test Product 1"),
            createPublishedProduct(brandToken, "Test Product 2"),
        )
    }

    @Test
    fun `copyright infringement email generates correct content`() {
        val initialReportingPartyName = "Hasbro Inc"
        sendBrandProductsDelistedDmcaEmail(
            reason = DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT,
            reportingPartyName = initialReportingPartyName,
        )

        val email = outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED_DMCA)!!
        with(email) {
            assertThat(from.email).isEqualTo("trustandsafety@faire.com")
            assertThat(to.single().email).isEqualTo(OWNER_EMAIL)
            assertThat(subject).isEqualTo(stringTranslator.get("email.copyright_products_delisted.subject"))
        }

        with(gson.fromJson<RenderBrandProductsDelistedDmcaRequest>(email.json!!)) {
            assertThat(headerAndFooter!!.trackingPixel).isNotNull()
            assertThat(headerAndFooter!!.helpUrl).contains("/support/brands")

            assertThat(brandName).isEqualTo("Test Brand")
            assertThat(productNames).containsExactlyInAnyOrder("Test Product 1", "Test Product 2")
            assertThat(type).isEqualTo(Type.COPYRIGHT_INFRINGEMENT)
            assertThat(copyrightPageUrl).contains("https://www.faire.com/copyright")
            assertThat(removedProductsPageUrl).contains("https://www.faire.com/brand-portal/my-shop/products/delisted")
            assertThat(reportingPartyName).isEqualTo(initialReportingPartyName)
        }
    }

    @Test
    fun `trademark infringement email generates correct content`() {
        val initialReportingPartyName = "Hasbro Inc"
        sendBrandProductsDelistedDmcaEmail(
            reason = DelistedProduct.Reason.TRADEMARK_INFRINGEMENT,
            reportingPartyName = initialReportingPartyName,
        )

        val email = outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED_DMCA)!!
        with(email) {
            assertThat(from.email).isEqualTo("trustandsafety@faire.com")
            assertThat(to.single().email).isEqualTo(OWNER_EMAIL)
            assertThat(subject).isEqualTo(stringTranslator.get("email.trademark_products_delisted.subject"))
        }

        with(gson.fromJson<RenderBrandProductsDelistedDmcaRequest>(email.json!!)) {
            assertThat(brandName).isEqualTo("Test Brand")
            assertThat(productNames).containsExactlyInAnyOrder("Test Product 1", "Test Product 2")
            assertThat(type).isEqualTo(Type.TRADEMARK_INFRINGEMENT)
            assertThat(copyrightPageUrl).contains("https://www.faire.com/copyright")
            assertThat(removedProductsPageUrl).contains("https://www.faire.com/brand-portal/my-shop/products/delisted")
            assertThat(reportingPartyName).isEqualTo(initialReportingPartyName)
        }
    }

    @Test
    fun `email is skipped when brand has no contact email`() {
        // Create a brand without owner user/email
        val brandWithoutEmailToken = seedBrand("Brand Without Email")

        emailSender.sendNow(
            template = BRAND_PRODUCTS_DELISTED_DMCA,
            toBrand = brandWithoutEmailToken,
            data = BrandProductsDelistedDmcaEmailData(
                brandToken = brandWithoutEmailToken,
                delistedProductTokens = productTokens,
                delistReason = DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT,
                reportingPartyName = "Hasbro Inc",
            ),
            idempotenceToken = "DMCA_EMAIL_NO_CONTACT:${clock.currentTimeMillis()}",
        )
        jobPublisher.processDelayedJobs()

        assertThat(outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED_DMCA)).isNull()
    }

    @Test
    fun `email is skipped when reporting party name is empty`() {
        emailSender.sendNow(
            template = BRAND_PRODUCTS_DELISTED_DMCA,
            toBrand = brandToken,
            data = BrandProductsDelistedDmcaEmailData(
                brandToken = brandToken,
                delistedProductTokens = productTokens,
                delistReason = DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT,
                reportingPartyName = "",
            ),
            idempotenceToken = "DMCA_EMAIL_NO_CONTACT:${clock.currentTimeMillis()}",
        )
        jobPublisher.processDelayedJobs()

        assertThat(outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED_DMCA)).isNull()
    }

    @Test
    fun `unsupported delist reason throws exception`() {
        sendBrandProductsDelistedDmcaEmail(DelistedProduct.Reason.REASON_UNKNOWN)
        sendBrandProductsDelistedDmcaEmail(DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT)
        TestErrorAppender.takeEntries()

        assertThat(outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED_DMCA)).isNull()
    }

    @Test
    fun `copyright infringement email generates correct content for french brand`() {
        val frenchBrandToken = seedBrand("Marque Française")
        brandUserDbSeeder.seed(
            brandToken = frenchBrandToken,
            emailAddress = FRENCH_OWNER_EMAIL,
            localeKey = FRENCH,
        )
        val frenchProductToken = createPublishedProduct(frenchBrandToken, "Produit Français")

        emailSender.sendNow(
            template = BRAND_PRODUCTS_DELISTED_DMCA,
            toBrand = frenchBrandToken,
            data = BrandProductsDelistedDmcaEmailData(
                brandToken = frenchBrandToken,
                delistedProductTokens = listOf(frenchProductToken),
                delistReason = DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT,
                reportingPartyName = "Hasbro Inc",
            ),
            idempotenceToken = "FRENCH_DMCA_EMAIL_COPYRIGHT:${clock.currentTimeMillis()}",
        )
        jobPublisher.processDelayedJobs()

        val email = outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED_DMCA)!!
        with(email) {
            assertThat(from.email).isEqualTo("trustandsafety@faire.com")
            assertThat(to.single().email).isEqualTo(FRENCH_OWNER_EMAIL)
            assertThat(subject).isEqualTo(stringTranslator.get(FRENCH, "email.copyright_products_delisted.subject"))
        }
    }

    private fun sendBrandProductsDelistedDmcaEmail(
        reason: DelistedProduct.Reason,
        reportingPartyName: String? = null,
    ) {
        emailSender.sendNow(
            template = BRAND_PRODUCTS_DELISTED_DMCA,
            toBrand = brandToken,
            data = BrandProductsDelistedDmcaEmailData(
                brandToken = brandToken,
                delistedProductTokens = productTokens,
                delistReason = reason,
                reportingPartyName = reportingPartyName,
            ),
            idempotenceToken = "DMCA_EMAIL_$reason:${clock.currentTimeMillis()}",
        )
        jobPublisher.processDelayedJobs()
    }

    private fun seedBrand(name: String): Token<BRAND> {
        val token = brandDbSeeder.seed(name = name)
        audienceProfileLookup.setAudience(
            experimentIdentifier = token.id,
            audienceProfile = AudienceProfile(userType = AudienceCriteria.UserType.BRAND),
        )
        return token
    }

    private fun createPublishedProduct(brandToken: Token<BRAND>, name: String): Token<PRODUCT> {
        return serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = name,
            lifecycleState = PUBLISHED,
        ).token
    }
}
