package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus.UNMATCHED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportMetadataListenerComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
    }

    @Test
    fun `onPostInsert acts when match created - wasMatchedAfterLastMadeAvailable set to true`() {
        optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)

        val posProductOptionId = transactor.callPrimaryReadOnly { session ->
            val dbBrandProductOptionMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
            with(dbBrandProductOptionMatches.single()) {
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
            }
            dbBrandProductOptionMatches.single().pos_product_option!!.id
        }

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, true)
    }

    @Test
    fun `onPostInsert ignores when option match is created as UNMATCHED`() {
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)
        brandsPosTester.runFaireBrandPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
            assertThat(dbBrandProductOptionMatch.single().match_status).isEqualTo(MatchStatus.UNMATCHED)

            val dbBrandPosProductOptionImportMetadata =
                session.createYawnCriteria(DbBrandPosProductOptionImportMetadataTable).list()

            assertThat(dbBrandPosProductOptionImportMetadata).isEmpty()
        }
    }

    @Test
    fun `onPostUpdate acts when pos option is deleted - wasMatchedAfterLastMadeAvailable set to false`() {
        optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)

        val posProductOptionId = getPosProductId()

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, true)

        transactor.callPrimary { session ->
            val posProductOptionToDelete = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
                .single()
                .pos_product_option
            posProductOptionToDelete!!.delete()
            session.update(posProductOptionToDelete)
        }

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, false)
    }

    @Test
    fun `onPostUpdate acts when option match goes from UNMATCHED to MATCHED - wasMatchedAfterLastMadeAvailable set to true`() {
        // so that shopifyProduct does not trigger product import and create matches
        brandsPosTester.resetIntegrationOnboardingStage()

        val faireProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)
        brandsPosTester.runFaireBrandPullTasks()

        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 1))
        brandsPosTester.runShopifyProductPullTasks()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
            assertThat(dbBrandProductOptionMatch.single().match_status).isEqualTo(MatchStatus.UNMATCHED)

            val dbBrandPosProductOptionImportMetadata =
                session.createYawnCriteria(DbBrandPosProductOptionImportMetadataTable).list()

            assertThat(dbBrandPosProductOptionImportMetadata).isEmpty()
        }

        brandsPosTester.matchSingle(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.single().id.toString(),
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.MATCHED,

            releaseConflictingMatches = true,
        )

        assertPosOptionWasMatchedAfterLastMadeAvailable(getPosProductId(), true)
    }

    @Test
    fun `onPostUpdate ignores if pos option goes from MATCHED to UNMATCHED - wasMatchedAfterLastMadeAvailable is not updated`() {
        val (_, faireProduct) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)

        val posProductOptionId = getPosProductId()

        val faireOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, true)

        brandsPosTester.matchSingle(
            productOptionToken = faireOptionToken,
            externalOptionId = null,
            matchStatus = UNMATCHED,

            releaseConflictingMatches = true,
        )

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, true)
    }

    @Test
    fun `onPostUpdate ignores if pos option goes from MATCHED to IGNORED - wasMatchedAfterLastMadeAvailable is not updated`() {
        val (_, faireProduct) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)

        val posProductOptionId = getPosProductId()

        val faireOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, true)

        brandsPosTester.matchSingle(
            productOptionToken = faireOptionToken,
            externalOptionId = null,
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.IGNORED,

            releaseConflictingMatches = true,
        )

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, true)
    }

    @Test
    fun `onPostUpdate ignores if deleted pos option gets undeleted - wasMatchedAfterLastMadeAvailable is not updated`() {
        optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)

        val posProductOptionId = getPosProductId()

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, true)

        transactor.callPrimary { session ->
            val dbPosProductOptionToDelete = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
                .single()
                .pos_product_option
            dbPosProductOptionToDelete!!.delete()
            session.update(dbPosProductOptionToDelete)
        }

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, false)

        transactor.callPrimary { session ->
            val dbPosProductOptionToDelete = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
                .single()
                .pos_product_option
            dbPosProductOptionToDelete!!.undelete(clock)
            session.update(dbPosProductOptionToDelete)
        }

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, false)
    }

    @Test
    fun `onPostUpdate pos option deleted through shopify should ignore pos option - wasMatchedAfterLastMadeAvailable set to false`() {
        lateinit var posProductOptionId: Id<DbPosProductOption>
        lateinit var shopifyProductId: String

        val (_, faireProduct) = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandProductOptionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandLinkId,
                faireOptionToken = faireProduct.options.single().token!!.toToken(),
            )
            posProductOptionId = dbBrandProductOptionMatch.pos_product_option!!.id
            shopifyProductId = dbBrandProductOptionMatch.pos_product_option!!.product.external_id
        }

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, true)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.unlistProduct(shopifyProductId.toLong())
        }

        assertPosOptionWasMatchedAfterLastMadeAvailable(posProductOptionId, false)
    }

    private fun getPosProductId(): Id<DbPosProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId).single().pos_product_option!!.id
        }
    }

    private fun assertPosOptionWasMatchedAfterLastMadeAvailable(
        posProductOptionId: Id<DbPosProductOption>,
        shouldBeLinked: Boolean,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbBrandPosProductOptionImportMetadata =
                session.createYawnCriteria(DbBrandPosProductOptionImportMetadataTable) { optionImportMetadata ->
                    val dbPosProductOptions = join(optionImportMetadata.posProductOption)
                    val dbBrandLinks = join(optionImportMetadata.brandLink)
                    addEq(dbPosProductOptions.id, posProductOptionId)
                    addEq(dbBrandLinks.id, brandLinkId)
                }.uniqueResult()

            assertThat(dbBrandPosProductOptionImportMetadata!!.wasMatchedAfterLastMadeAvailable).isEqualTo(shouldBeLinked)
        }
    }
}
