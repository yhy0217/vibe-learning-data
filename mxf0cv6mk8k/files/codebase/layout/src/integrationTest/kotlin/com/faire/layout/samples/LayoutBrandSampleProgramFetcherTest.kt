package com.faire.layout.samples

import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.UrlFactory
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.proto.samples.BrandSampleProgram
import com.faire.samples.FakeRetailerBrandSampleEligibilityChecker
import com.faire.samples.RetailerBrandSampleEligibilityChecker
import com.faire.samples.SampleRequestEvent
import com.faire.samples.SampleRequestProductEvent
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_NAME = "Bougie"
private const val BRAND_NAME = "Maison Bougie"
private const val SAMPLE_LANDING_PAGE_PATH = "/sample-with-food-and-beverage"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SAMPLES)
internal class LayoutBrandSampleProgramFetcherTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                override fun configure() {
                    bind<RetailerBrandSampleEligibilityChecker>().to<FakeRetailerBrandSampleEligibilityChecker>()
                }
            },
        )

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandSampleProgramFetcher: LayoutBrandSampleProgramFetcher

    @Inject
    private lateinit var retailerBrandSampleEligibilityChecker: FakeRetailerBrandSampleEligibilityChecker

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var urlFactoryBuilderProvider: UrlFactory.Builder.Provider

    @Test
    fun `fetch builds the product page banner in English for an eligible retailer on web`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        setEligible(retailer, brand.token)

        val result = retailer.inSession { fetch(brand.token, retailer, PRODUCT_NAME) }

        with(result) {
            assertThat(isSamplesEnabledForSession).isTrue()
            assertThat(banner).isEqualTo(
                BrandSampleProgram.Banner(
                    title = "Request a free sample",
                    message = "Try $PRODUCT_NAME before you place an order.",
                    buttonText = "Request a sample",
                    ctaLink = SAMPLE_LANDING_PAGE_PATH,
                    ctaText = "Learn more",
                ),
            )
        }
    }

    @Test
    fun `fetch builds the product page banner in the retailer locale`() {
        val retailer = retailerUserTesterFactory.create(language = FRENCH.language)
        val brand = testSetupHelper.createBrand()
        setEligible(retailer, brand.token)

        val result = retailer.inSession { fetch(brand.token, retailer, PRODUCT_NAME) }

        assertThat(result.banner).isEqualTo(
            BrandSampleProgram.Banner(
                title = "Demandez un échantillon gratuit",
                message = "Essayez le produit $PRODUCT_NAME avant de passer commande.",
                buttonText = "Demander un échantillon",
                ctaLink = SAMPLE_LANDING_PAGE_PATH,
                ctaText = "En savoir plus",
            ),
        )
    }

    @Test
    fun `fetch links the banner to the samples support article on the mobile app`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        setEligible(retailer, brand.token)

        val result = actionScopedRequestInformationProvider.asRetailerMobileApp {
            retailer.inSession { fetch(brand.token, retailer, PRODUCT_NAME) }
        }

        val supportArticleUrl = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .supportArticle(SupportArticle.RETAILER_SAMPLES)
            .toString()
        assertThat(result.banner!!.ctaLink).isEqualTo(supportArticleUrl)
    }

    @Test
    fun `fetch builds the brand page banner with the brand name when there is no product name`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = BRAND_NAME)
        setEligible(retailer, brand.token)

        val result = retailer.inSession { fetch(brand.token, retailer, productName = null) }

        with(result.banner!!) {
            assertThat(title).isEqualTo("Request free samples")
            assertThat(message).isEqualTo("Try popular products from $BRAND_NAME before you place an order.")
        }
    }

    @Test
    fun `fetch omits the banner when the retailer cannot sample from the brand`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()

        val result = retailer.inSession { fetch(brand.token, retailer, PRODUCT_NAME) }

        with(result) {
            assertThat(isSamplesEnabledForSession).isFalse()
            assertThat(banner).isNull()
        }
    }

    @Test
    fun `fetch omits the banner for a logged-out session`() {
        val brand = testSetupHelper.createBrand()

        val result = brandSampleProgramFetcher.fetch(
            brandToken = brand.token,
            retailerToken = null,
            productName = PRODUCT_NAME,
        )

        with(result) {
            assertThat(isSamplesEnabledForSession).isFalse()
            assertThat(banner).isNull()
        }
    }

    @Test
    fun `getSampledProductsFromBrand() works correctly`() {
        val sampleToken = Token.generate<TokenType.SAMPLE_REQUEST>()
        val retailer = testSetupHelper.createRetailer()
        val brand = testSetupHelper.createBrand()

        val sampleRequest = SampleRequestEvent(
            retailerToken = retailer.token,
            userToken = retailer.userToken,
            brandToken = brand.token,
            version = 1,
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
            token = sampleToken,
            state = SampleRequestEvent.State.DELIVERED,
            deliveredAt = null,
            lovedIt = null,
        )
        eventBus.simulatePublish(sampleRequest)

        val productToken = testSetupHelper.createProductForBrand(brandToken = brand.token).token

        val originalEvent = SampleRequestProductEvent(
            version = 0,
            sampleRequestToken = sampleToken,
            productToken = productToken,
            requested = true,
            confirmed = false,
        )

        eventBus.simulatePublish(originalEvent)

        assertThat(
            brandSampleProgramFetcher.getSampledProductsFromBrand(
                retailerToken = retailer.token,
                brandToken = brand.token,
            ),
        ).isEmpty()

        val updatedEvent = originalEvent.copy(confirmed = true)
        eventBus.simulatePublish(updatedEvent)

        assertThat(
            brandSampleProgramFetcher.getSampledProductsFromBrand(
                retailerToken = retailer.token,
                brandToken = brand.token,
            ),
        ).hasSize(1)
    }

    private fun setEligible(retailer: RetailerUserTester, brandToken: Token<TokenType.BRAND>) {
        retailerBrandSampleEligibilityChecker.setCanRetailerSampleFromBrandViaInbound(
            retailerToken = retailer.token,
            brandToken = brandToken,
            canSample = true,
        )
    }

    private fun fetch(
        brandToken: Token<TokenType.BRAND>,
        retailer: RetailerUserTester,
        productName: String?,
    ): BrandSampleProgram = brandSampleProgramFetcher.fetch(
        brandToken = brandToken,
        retailerToken = retailer.token,
        productName = productName,
    )
}
