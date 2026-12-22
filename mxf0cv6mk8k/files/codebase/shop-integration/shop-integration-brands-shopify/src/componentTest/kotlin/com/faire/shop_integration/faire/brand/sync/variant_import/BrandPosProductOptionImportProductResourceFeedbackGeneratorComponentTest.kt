package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.PosIntegrationSource
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.ShopifyProductSyncTestHelper
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Covers [BrandPosProductOptionImportProductResourceFeedbackGenerator]'s own wiring: the early exit when there is
 * no active brand link, suppressing [BrandProductOptionsImportValidator] results that don't warn the brand, and
 * localizing the message when the validator does warn the brand. The validator's own branch coverage (every
 * [BrandProductOptionsImportValidator.ValidationResult] it can return) is proven directly against the validator in
 * [BrandProductOptionsImportValidatorComponentTest].
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportProductResourceFeedbackGeneratorComponentTest {
    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            @Provides
            @Named("brandPosProductOptionImportEnableListeners")
            fun provideEnableListeners(): Boolean = false // Disable listeners for this test to focus on the generator logic
        },
    )

    @Inject
    private lateinit var generator: BrandPosProductOptionImportProductResourceFeedbackGenerator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var shopifyProductSyncTestHelper: ShopifyProductSyncTestHelper

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never runs, so the
        // schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        posLinkToken = brandsPosTester.posLinkToken!!
    }

    @Test
    fun `when no active brand link found for pos link, no feedback is generated`() {
        val posProductId = createValidPosProduct()

        brandsPosTester.unlinkPos()

        assertThat(generator.generate(posLinkToken, posProductId)).isEmpty()
    }

    @Test
    fun `when the validator returns an invalid result that doesn't warn the brand, no feedback is generated`() {
        val posProductId = createValidPosProduct()

        // Change the POS link source so the validator returns an Invalid result with warnBrand = false.
        transactor.callPrimary { session ->
            val posLink = session.load(brandsPosTester.posLinkId!!)
            posLink.posSource = PosIntegrationSource.FAIRE_RETAILER
            session.update(posLink)
        }

        assertThat(generator.generate(posLinkToken, posProductId)).isEmpty()
    }

    @Test
    fun `when all import requirements are met, no feedback is generated`() {
        val posProductId = createValidPosProduct()

        assertThat(generator.generate(posLinkToken, posProductId)).isEmpty()
    }

    @Test
    fun `when the validator returns an invalid result that warns the brand, feedback is generated`() {
        val posProductId = createValidPosProduct()

        makePosProductCrossMatched(posProductId)

        assertThat(generator.generate(posLinkToken, posProductId)).containsExactly(
            "Variant import is paused for this product.",
        )
    }

    @Test
    fun `generated feedback is localized`() {
        shopifyClient.primaryLocale = "fr"
        brandsPosTester.runShopifyProductPullTasks()

        val posProductId = createValidPosProduct()
        makePosProductCrossMatched(posProductId)

        assertThat(generator.generate(posLinkToken, posProductId)).containsExactly(
            stringTranslator.get(
                LocaleKey.FRENCH,
                key = "retailers_pos.shopify_product_feedback.variant_import_paused",
            ),
        )
    }

    private fun createValidPosProduct(): Id<DbPosProduct> {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2)
            .copy(
                status = ShopifyProduct.Status.active,
                title = "Test Product",
            )

        val shopifyProductId = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(shopifyProduct).product!!.id
        }

        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link_id, brandsPosTester.posLinkId!!)
                addEq(posProducts.external_id, shopifyProductId!!.toString())
            }.uniqueResult()!!.id
        }
    }

    private fun getExternalId(posProductId: Id<DbPosProduct>): String {
        return transactor.callPrimaryReadOnly { session -> session.load(posProductId).external_id }
    }

    private fun makePosProductCrossMatched(posProductId: Id<DbPosProduct>) {
        shopifyProductSyncTestHelper.setupCrossMatchedProduct(
            brandsPosTester = brandsPosTester,
            shopifyProduct = shopifyClient.products.getValue(getExternalId(posProductId).toLong()),
        )
        // in tests we setup cross matches by manually matching variants, however this can also happen via SKU matching
        // this is a workaround to keep the test simpler
        overrideAllMatchSourcesToSKUMatching()
    }

    private fun overrideAllMatchSourcesToSKUMatching() {
        transactor.callPrimary { session ->
            val dbMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
            for (dbMatch in dbMatches) {
                dbMatch.match_source = BrandMatchSource.AUTOMATIC_BY_SKU
                session.update(dbMatch)
            }
        }
    }
}
