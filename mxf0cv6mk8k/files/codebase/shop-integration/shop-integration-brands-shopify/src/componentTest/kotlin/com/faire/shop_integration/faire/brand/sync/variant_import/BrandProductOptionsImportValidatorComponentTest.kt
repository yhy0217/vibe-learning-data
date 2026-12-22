package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.products.upsertProductVariationMapFromProductOptions
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.PosIntegrationSource
import com.faire.proto.shopify.ShopifyProduct
import com.faire.retailers.internal_service.InternalProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.ShopifyProductSyncTestHelper
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandProductOptionsImportValidator.ValidationResult.Invalid
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandProductOptionsImportValidator.ValidationResult.Valid
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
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
import java.text.Normalizer
import java.time.Duration

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandProductOptionsImportValidatorComponentTest {
    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            @Provides
            @Named("brandPosProductOptionImportEnableListeners")
            fun provideEnableListeners(): Boolean = false // Disable listeners for this test to focus on the validator logic
        },
    )

    @Inject
    private lateinit var brandProductOptionsImportValidator: BrandProductOptionsImportValidator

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
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never runs, so the
        // schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `validate returns Invalid when POS link source is not SHOPIFY_SALES_CHANNEL_BRAND`() {
        val posProductId = createValidPosProduct()

        // Change the POS link source
        transactor.callPrimary { session ->
            val posLink = session.load(brandsPosTester.posLinkId!!)
            posLink.posSource = PosIntegrationSource.FAIRE_RETAILER
            session.update(posLink)
        }

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Invalid("Pos link source is not SHOPIFY_SALES_CHANNEL_BRAND"))
    }

    @Test
    fun `validate returns Invalid when no active brand link found for pos link`() {
        val brandLinkToken = brandsPosTester.brandLinkToken!!
        val posProductId = createValidPosProduct()

        brandsPosTester.unlinkPos()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandLinkToken,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Invalid("No active brand link found for pos link"))
    }

    @Test
    fun `validate returns Invalid when brand link token does not match`() {
        val posProductId = createValidPosProduct()
        val differentBrandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = differentBrandLinkToken,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(
            Invalid("Provided brand link doesn't match to the brand link associated with the product's pos link."),
        )
    }

    @Test
    fun `validate returns Invalid when brand has not finished integration setup`() {
        brandsPosTester.resetIntegrationOnboardingStage()

        val posProductId = createFullyMatchedPosProduct()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Invalid("Brand hasn't finished the integration setup yet"))
    }

    @Test
    fun `validate returns Invalid when brand has product auto import enabled`() {
        val posProductId = createValidPosProduct()

        toggleProductAutoSyncOff()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Invalid("Brand doesn't have product auto import enabled"))
    }

    @Test
    fun `validate returns Invalid when POS product is deleted`() {
        val posProductId = createValidPosProduct()

        deletePosProduct(posProductId)

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Invalid("POS product is deleted"))
    }

    @Test
    fun `validate returns Invalid when POS product is not matched to any Faire product`() {
        val posProductId = createUnlinkedPosProduct()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Invalid("POS product is not matched to any Faire product"))
    }

    @Test
    fun `validate returns Invalid when POS product has cross matches to multiple Faire products`() {
        val posProductId = createFullyMatchedPosProduct()

        shopifyProductSyncTestHelper.setupCrossMatchedProduct(
            brandsPosTester = brandsPosTester,
            shopifyProduct = shopifyClient.products.getValue(getExternalId(posProductId).toLong()),
        )
        // in tests we setup cross matches by manually matching variants, however this can also happen via SKU matching
        // this is a workaround to keep the test simpler
        overrideAllMatchSourcesToSKUMatching()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        val invalidResult = result as Invalid
        assertThat(invalidResult.warnBrand).isTrue()
        assertThat(invalidResult.reason).contains("Cross match")
        assertThat(invalidResult.reason).contains("posProductId=$posProductId")
    }

    @Test
    fun `validate returns Invalid when the Faire product has variants that the POS product doesn't have`() {
        val posProductId = createValidPosProduct()
        val faireProduct = getFaireProduct()
        val newVariationName = "New Variation"
        val newVariationValues = faireProduct.options.map { "New Variation ${it.token}" }

        for ((index, option) in faireProduct.options.withIndex()) {
            serviceEventFixture.updateProductOption(option.token!!.toToken()) { event ->
                event.copy(
                    productVariations = event.productVariations + ProductOptionEvent.ProductVariation(
                        name = newVariationName,
                        value = newVariationValues[index],
                    ),
                )
            }
        }
        serviceEventFixture.upsertProductVariationMapFromProductOptions(
            productToken = faireProduct.token!!.toToken(),
            brandToken = brandsPosTester.brandToken,
        )
        clock.advance(Duration.ofHours(1))
        brandsPosTester.runFaireBrandPullTasks()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(
            Invalid(
                reason = "Faire product has variations that don't exist on the POS product: $newVariationName",
                warnBrand = true,
            ),
        )
    }

    @Test
    fun `validate returns Valid when Faire and POS variation names differ only by Unicode normalization`() {
        // The same option name stored with a different Unicode normalization form (NFC vs NFD) on Faire vs the POS
        // system must not be treated as a Faire-only variation, which would pause import for the whole product.
        val nfcOptionName = "Größe"
        val nfdOptionName = Normalizer.normalize(nfcOptionName, Normalizer.Form.NFD)
        assertThat(nfcOptionName).isNotEqualTo(nfdOptionName) // same name, different byte form

        val posProductId = createMatchedPosProductWithOption(productId = 42, optionName = nfcOptionName)
        // Unmatch one option so there is a new POS option to import (otherwise the product would be ineligible).
        unmatchOneOption(posProductId)

        // Rewrite the Faire-side variation name to the NFD form of the same name.
        val faireProduct = getFaireProduct()
        for (option in faireProduct.options) {
            serviceEventFixture.updateProductOption(option.token!!.toToken()) { event ->
                event.copy(
                    productVariations = event.productVariations.map { variation ->
                        variation.copy(name = nfdOptionName)
                    },
                )
            }
        }
        serviceEventFixture.upsertProductVariationMapFromProductOptions(
            productToken = faireProduct.token!!.toToken(),
            brandToken = brandsPosTester.brandToken,
        )
        clock.advance(Duration.ofHours(1))
        brandsPosTester.runFaireBrandPullTasks()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Valid)
    }

    @Test
    fun `validate returns Invalid when all POS options are already matched`() {
        val posProductId = createFullyMatchedPosProduct()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Invalid("No new pos product options to create"))
    }

    @Test
    fun `validate returns Valid when all conditions are met`() {
        val posProductId = createValidPosProduct()

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Valid)
    }

    @Test
    fun `validate returns Valid when POS product has manually matched option`() {
        val posProductId = createValidPosProduct()

        // Get a matched option and update its match source to MANUAL
        transactor.callPrimary { session ->
            val matches = BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posOptionExternalIds = getPosProductOptionExternalIds(session, posProductId),
            )
            assertThat(matches).isNotEmpty()

            val match = matches.first()
            match.match_source = BrandMatchSource.MANUAL
            session.update(match)
        }

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Valid)
    }

    @Test
    fun `validate returns Valid when POS product has only automatically matched options`() {
        val posProductId = createValidPosProduct()

        // Verify that remaining matches are automatic (by default they should be AUTOMATIC_BY_IMPORT)
        transactor.callPrimary { session ->
            val matches = BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posOptionExternalIds = getPosProductOptionExternalIds(session, posProductId),
            )
            assertThat(matches).isNotEmpty()
            assertThat(matches).allMatch { it.match_source != BrandMatchSource.MANUAL }
        }

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Valid)
    }

    @Test
    fun `validate returns Valid when deleted options were manually matched`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 3, numberOfVariants = 3)
            .copy(
                status = ShopifyProduct.Status.active,
                title = "Test Product with Deleted Option",
            )

        val shopifyProductId = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(shopifyProduct).product!!.id
        }

        val posProductId = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link_id, brandsPosTester.posLinkId!!)
                addEq(posProducts.external_id, shopifyProductId!!.toString())
                project(posProducts.id)
            }.uniqueResult()!!
        }

        // Mark one option as manually matched and then delete it
        transactor.callPrimary { session ->
            val posProduct = session.load(posProductId)
            val optionToDelete = posProduct.options.first()

            // Find and update the match to be manual
            val matches = BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posOptionExternalIds = listOf(optionToDelete.external_id),
            )
            assertThat(matches).hasSize(1)
            matches.first().match_source = BrandMatchSource.MANUAL
            session.update(matches.first())

            // Delete the option
            optionToDelete.delete()
            session.update(optionToDelete)
        }

        // Unmatch one of the remaining non-deleted options
        val nonDeletedMatchTokenToUnmatch = transactor.callPrimaryReadOnly { session ->
            val posProduct = session.load(posProductId)
            val nonDeletedExternalIds = posProduct.undeletedOptions.map { it.external_id }
            val nonDeletedMatches = BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posOptionExternalIds = nonDeletedExternalIds,
            )
            nonDeletedMatches.first().faire_product_option.token
        }
        brandsPosTester.matchSingle(
            productOptionToken = nonDeletedMatchTokenToUnmatch,
            externalOptionId = null,
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.UNMATCHED,

            releaseConflictingMatches = true,
        )

        val result = transactor.callPrimaryReadOnly { session ->
            brandProductOptionsImportValidator.validate(
                session = session,
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
            )
        }

        assertThat(result).isEqualTo(Valid)
    }

    private fun createValidPosProduct(): Id<DbPosProduct> {
        val posProductId = createFullyMatchedPosProduct()

        // Unmatch one option, since a product with all options matched is ineligible for option import
        // so will be considered invalid.
        unmatchOneOption(posProductId)
        return posProductId
    }

    private fun createMatchedPosProductWithOption(productId: Long, optionName: String): Id<DbPosProduct> {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProductWithOptions(
            productId = productId,
            options = listOf(optionName to listOf("A", "B")),
        ).copy(
            status = ShopifyProduct.Status.active,
            title = "Accented Option Product",
        )

        val shopifyProductId = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(shopifyProduct).product!!.id
        }

        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link_id, brandsPosTester.posLinkId!!)
                addEq(posProducts.external_id, shopifyProductId!!.toString())
                project(posProducts.id)
            }.uniqueResult()!!
        }
    }

    private fun createFullyMatchedPosProduct(): Id<DbPosProduct> {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2)
            .copy(
                status = ShopifyProduct.Status.active,
                title = "Test Product",
            )

        val shopifyProductId = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(shopifyProduct).product!!.id
        }

        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link_id, brandsPosTester.posLinkId!!)
                addEq(posProducts.external_id, shopifyProductId!!.toString())
                project(posProducts.id)
            }.uniqueResult()!!
        }
    }

    private fun unmatchOneOption(posProductId: Id<DbPosProduct>) {
        val matchedTokens = getMatchedFaireOptionTokensForPosProduct(posProductId)
        brandsPosTester.matchSingle(
            productOptionToken = matchedTokens.first(),
            externalOptionId = null,
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.UNMATCHED,

            releaseConflictingMatches = true,
        )
    }

    private fun createUnlinkedPosProduct(): Id<DbPosProduct> {
        val posProductId = createValidPosProduct()

        // the product is imported to Faire and linked by default, that's why we need to unlink it here
        for (matchedFaireOptionToken in getMatchedFaireOptionTokensForPosProduct(posProductId)) {
            brandsPosTester.matchSingle(
                productOptionToken = matchedFaireOptionToken,
                externalOptionId = null,
                matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.UNMATCHED,

                releaseConflictingMatches = true,
            )
        }

        return posProductId
    }

    private fun getMatchedFaireOptionTokensForPosProduct(posProductId: Id<DbPosProduct>): List<Token<PRODUCT_OPTION>> {
        return transactor.callPrimaryReadOnly { session ->
            val posProductOptionExternalIds = getPosProductOptionExternalIds(session, posProductId)

            BrandProductOptionMatchQueries.findAllMatchedByPosOptionExternalId(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                posOptionExternalIds = posProductOptionExternalIds,
            )
                .map { it.faire_product_option.token }
        }
    }

    private fun deletePosProduct(posProductId: Id<DbPosProduct>) {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.unlistProduct(getExternalId(posProductId).toLong())
        }
    }

    private fun getExternalId(posProductId: Id<DbPosProduct>): String {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.id, posProductId)
                project(posProducts.external_id)
            }.uniqueResult()!!
        }
    }

    private fun getPosProductOptionExternalIds(session: ReadSession, posProductId: Id<DbPosProduct>): List<String> {
        return session.createYawnProjectedCriteria(DbPosProductOptionTable) { options ->
            addEq(options.product, posProductId)
            project(options.external_id)
        }.list()
    }

    private fun toggleProductAutoSyncOff() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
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

    private fun getFaireProduct(): InternalProduct {
        return brandFaireInternalClient.getAllProducts(requestedBrandToken = brandsPosTester.brandToken.id).single()
    }
}
