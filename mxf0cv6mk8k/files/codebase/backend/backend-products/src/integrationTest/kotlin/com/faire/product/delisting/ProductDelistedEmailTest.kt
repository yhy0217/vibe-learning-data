package com.faire.product.delisting

import com.faire.address.Country.FRA
import com.faire.api.isMultipleNotFound
import com.faire.brand.getBrand
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED_DMCA
import com.faire.email.TestOutgoingEmailService
import com.faire.email_renderer.templates.RenderBrandProductsDelistedDmcaRequest
import com.faire.email_renderer.templates.RenderBrandProductsDelistedRequest
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.StringTranslator
import com.faire.product.ProductBuilder
import com.faire.product.delistProduct
import com.faire.product.delistProducts
import com.faire.product.delisting.test_rule.ProductDelistedEmailTestModule
import com.faire.product.getProduct
import com.faire.proto.data.Product
import com.faire.proto.languages.Language
import com.faire.proto.product_delisting.DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import com.faire.proto.product_delisting.DelistedProduct.Reason.TRADEMARK_INFRINGEMENT
import com.faire.proto.product_delisting.ReportingParty
import com.faire.scenario.TestScenarioRunner
import com.faire.test.BrandBuilder
import com.faire.test.RunJobs
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SUBJECT_TEXT = "[Urgent action required]: Request for Product Documentation"
private const val PREVIEW_TEXT = "We have unpublished these products from your Shop, and they will not be visible to retailers for purchase."

@TagProductArea(ProductArea.PRODUCT_DELISTING)
@MiskTest(startService = true)
internal class ProductDelistedEmailTest {
    @MiskTestModule
    private val module = ProductDelistedEmailTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var outgoingEmailService: TestOutgoingEmailService

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: ProductsDelistingTestScenario.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var productGenerator: Iterator<Product>
    private lateinit var adminUserTester: AdminUserTester
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUserTester = testScenario.brandUserTester
        adminUserTester = testScenario.adminUserTester
        productGenerator = iterator {
            val brand = brandUserTester.getBrand()
            while (true) {
                yield(productBuilderProvider.get().setTaxonomyType("Coffee Beans").build(brand))
            }
        }
    }

    @Test
    @RunJobs
    fun `email not sent if all delistings fail`() {
        val invalidProductTokens = listOf("p_12345", "p_45678", "p_78901").map { it.toToken<PRODUCT>() }

        assertThatThrownBy {
            adminUserTester.delistProducts(
                productTokens = invalidProductTokens,
                brandToken = brandUserTester.getBrandToken(),
                delistingReason = MISPRICED_RESOLD_PRODUCT,
                comment = "delisting test product",
            )
        }.isMultipleNotFound("Failed to delist some products.")

        assertThat(outgoingEmailService.getLastSent(BRAND_PRODUCTS_DELISTED)).isNull()
    }

    @Test
    @RunJobs
    fun `email sent when a single product is delisted`() {
        val productToken = productGenerator.next().token!!.toToken<PRODUCT>()

        adminUserTester.delistProduct(
            productToken = productToken,
            brandToken = brandUserTester.getBrandToken(),
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "delisting test product",
        )

        outgoingEmailService.assertLastEmail(BRAND_PRODUCTS_DELISTED)
            .subjectEquals(SUBJECT_TEXT)
            .withJson<RenderBrandProductsDelistedRequest> {
                assertThat(previewText).isEqualTo(PREVIEW_TEXT)
                assertThat(firstName).isEqualTo(brandUserTester.getBrand().ownerFirstName)
                assertEmailCTAUrls()
            }
    }

    @Test
    @RunJobs
    fun `email sent when multiple products are delisted`() {
        val productOneToken = productGenerator.next().token!!.toToken<PRODUCT>()
        val productTwoToken = productGenerator.next().token!!.toToken<PRODUCT>()

        adminUserTester.delistProducts(
            brandToken = brandUserTester.getBrandToken(),
            productTokens = listOf(productOneToken, productTwoToken),
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "delisting test product",
        )

        outgoingEmailService.assertLastEmail(BRAND_PRODUCTS_DELISTED)
            .subjectEquals(SUBJECT_TEXT)
            .withJson<RenderBrandProductsDelistedRequest> {
                assertThat(previewText).isEqualTo(PREVIEW_TEXT)
                assertThat(firstName).isEqualTo(brandUserTester.getBrand().ownerFirstName)
                assertEmailCTAUrls()
            }
    }

    @Test
    @RunJobs
    fun `email sent if any products are delisted, even if others fail`() {
        val validProductTokens = listOf(productGenerator.next().token!!)
        val invalidProductTokens = listOf("p_12345", "p_45678", "p_78901")

        assertThatThrownBy {
            adminUserTester.delistProducts(
                productTokens = (validProductTokens + invalidProductTokens).map { it.toToken() },
                brandToken = brandUserTester.getBrandToken(),
                delistingReason = MISPRICED_RESOLD_PRODUCT,
                comment = "delisting test product",
            )
        }.isMultipleNotFound("Failed to delist some products.")

        outgoingEmailService.assertLastEmail(BRAND_PRODUCTS_DELISTED)
            .subjectEquals(SUBJECT_TEXT)
            .withJson<RenderBrandProductsDelistedRequest> {
                assertThat(previewText).isEqualTo(PREVIEW_TEXT)
                assertThat(firstName).isEqualTo(brandUserTester.getBrand().ownerFirstName)
                assertEmailCTAUrls()
            }
    }

    @Test
    @RunJobs
    fun `subject text and preview text are localized`() {
        val localeKey = LocaleKey(country = FRA, language = Language.FRA)

        val frenchBrand = brandBuilderProvider.get()
            .setBasedIn(localeKey.country!!)
            .build()
        val frenchBrandUser = brandUserTesterFactory.signUp(
            brandToken = frenchBrand.token!!,
            language = localeKey.language,
        )
        val frenchBrandProduct = productBuilderProvider.get().build(frenchBrand)

        adminUserTester.delistProduct(
            productToken = frenchBrandProduct.token!!.toToken(),
            brandToken = frenchBrandUser.getBrandToken(),
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "delisting test product",
        )

        stringTranslator.localized(FRENCH) {
            outgoingEmailService.assertLastEmail(BRAND_PRODUCTS_DELISTED)
                .subjectEquals(get("emails.brand_products_delisted_v2.subject"))
                .withJson<RenderBrandProductsDelistedRequest> {
                    assertThat(previewText).isEqualTo(get("emails.brand_products_delisted.preview"))
                    assertThat(firstName).isEqualTo(brandUserTester.getBrand().ownerFirstName)
                    assertEmailCTAUrls()
                }
        }
    }

    @Test
    @RunJobs
    fun `emails are debounced daily`() {
        fun generateAndDelistProduct() {
            val productToken = productGenerator.next().token!!.toToken<PRODUCT>()
            adminUserTester.delistProducts(
                productTokens = listOf(productToken),
                brandToken = brandUserTester.getBrandToken(),
                delistingReason = MISPRICED_RESOLD_PRODUCT,
                comment = "delisting test product",
            )
        }

        generateAndDelistProduct()
        assertThat(outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED)).isNotNull()

        val newTime = clock.currentDateTime().plusDays(1).minusMillis(1)
        clock.setNow(newTime)

        generateAndDelistProduct()
        assertThat(outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED)).isNull()

        clock.advance(1L)

        generateAndDelistProduct()
        assertThat(outgoingEmailService.getAndRemoveLastSent(BRAND_PRODUCTS_DELISTED)).isNotNull()
    }

    @Test
    @RunJobs
    fun `dmca email sent for copyright infringement with correct data`() {
        val productToken = productGenerator.next().token!!.toToken<PRODUCT>()
        val productName = brandUserTester.getProduct(productToken.id).name
        val reportingParty = ReportingParty(
            name = "The Walt Disney Company",
        )

        adminUserTester.delistProduct(
            productToken = productToken,
            brandToken = brandUserTester.getBrandToken(),
            delistingReason = COPYRIGHT_INFRINGEMENT,
            comment = "delisting test product for copyright infringement",
            reportingParty = reportingParty,
        )

        outgoingEmailService.assertLastEmail(BRAND_PRODUCTS_DELISTED_DMCA)
            .withJson<RenderBrandProductsDelistedDmcaRequest> {
                assertThat(brandName).isEqualTo(brandUserTester.getBrand().name)
                assertThat(productNames.single()).isEqualTo(productName)
                assertThat(type).isEqualTo(RenderBrandProductsDelistedDmcaRequest.Type.COPYRIGHT_INFRINGEMENT)
                assertThat(reportingPartyName).isEqualTo(reportingParty.name)
            }
        assertThat(outgoingEmailService.getLastSent(BRAND_PRODUCTS_DELISTED)).isNull()
    }

    @Test
    @RunJobs
    fun `dmca email sent for trademark infringement with correct data`() {
        val productToken = productGenerator.next().token!!.toToken<PRODUCT>()
        val productName = brandUserTester.getProduct(productToken.id).name
        val reportingParty = ReportingParty(
            name = "The Walt Disney Company",
        )

        adminUserTester.delistProduct(
            productToken = productToken,
            brandToken = brandUserTester.getBrandToken(),
            delistingReason = TRADEMARK_INFRINGEMENT,
            comment = "delisting test product for trademark infringement",
            reportingParty = reportingParty,
        )

        outgoingEmailService.assertLastEmail(BRAND_PRODUCTS_DELISTED_DMCA)
            .withJson<RenderBrandProductsDelistedDmcaRequest> {
                assertThat(brandName).isEqualTo(brandUserTester.getBrand().name)
                assertThat(productNames.single()).isEqualTo(productName)
                assertThat(type).isEqualTo(RenderBrandProductsDelistedDmcaRequest.Type.TRADEMARK_INFRINGEMENT)
                assertThat(reportingPartyName).isEqualTo(reportingParty.name)
            }
        assertThat(outgoingEmailService.getLastSent(BRAND_PRODUCTS_DELISTED)).isNull()
    }
}

private fun RenderBrandProductsDelistedRequest.assertEmailCTAUrls() {
    assertThat(removedProductsPageUrl).startsWith("https://www.faire.com/brand-portal/my-shop/products/delisted")
    assertThat(removedProductsPageUrl).contains("oet=oe_", "oeln=delisted_products_page")
    assertThat(faireTermsOfServiceUrl).startsWith("https://www.faire.com/tos-brand")
    assertThat(faireTermsOfServiceUrl).contains("oet=oe_", "oeln=brand_terms_of_service")
}
