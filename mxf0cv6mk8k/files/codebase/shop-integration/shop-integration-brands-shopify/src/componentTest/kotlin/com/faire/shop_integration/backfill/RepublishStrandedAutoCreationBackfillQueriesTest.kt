package com.faire.shop_integration.backfill

import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.persistence.toId
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.catalog.sync.PosProductImportPreferenceQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductImportPreference
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.PROCESSED
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState.REQUESTED
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResults
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val UNKNOWN_POS_PRODUCT_ID = 987_654_321L
private const val OTHER_SHOP_ID = "other-pos-merchant-id"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class RepublishStrandedAutoCreationBackfillQueriesTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var brandProductOptionMatcher: BrandProductOptionMatcher

    @Inject
    private lateinit var validationResultsFactory: DbShopifyPosProductValidationResults.Factory

    @Inject
    private lateinit var importPreferenceFactory: DbPosProductImportPreference.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `reports a matched live option only for the matched product`() {
        val posProductIds = seedUnmatchedProducts(numberOfProducts = 2)
        val matchedId = posProductIds[0]
        val unmatchedId = posProductIds[1]
        matchBySku(matchedId)

        val facts = findFactsById(listOf(matchedId, unmatchedId, UNKNOWN_POS_PRODUCT_ID.toId()))

        assertThat(facts.keys).containsExactlyInAnyOrder(matchedId, unmatchedId)
        assertThat(facts.values).allSatisfy { productFacts ->
            assertThat(productFacts.hasLiveOption).isTrue()
            assertThat(productFacts.hasTooManyVariants).isFalse()
        }
        assertThat(facts.getValue(matchedId).hasMatchedLiveOption).isTrue()
        assertThat(facts.getValue(matchedId).hasAnyMatch).isTrue()
        assertThat(facts.getValue(unmatchedId).hasMatchedLiveOption).isFalse()
        assertThat(facts.getValue(unmatchedId).hasAnyMatch).isFalse()
    }

    @Test
    fun `does not count a match made on another brand link`() {
        val posProductId = seedUnmatchedProducts(numberOfProducts = 1).single()
        matchBySku(posProductId)
        val otherBrandLinkId = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId(OTHER_SHOP_ID)
            .buildBrandTester()
            .getBrandLinkId()

        val facts = findFactsById(listOf(posProductId), brandLinkId = otherBrandLinkId).getValue(posProductId)

        assertThat(facts.hasMatchedLiveOption).isFalse()
        assertThat(facts.hasAnyMatch).isFalse()
    }

    @Test
    fun `reports a product whose SKU belongs to a Faire option the brand ignored`() {
        val posProductId = seedProductWithOneMatchRow(MatchStatus.IGNORED) { _, dbMatch ->
            dbMatch.pos_product_option = null
            dbMatch.ignoreMatch()
        }

        val facts = findFactsById(listOf(posProductId)).getValue(posProductId)

        with(facts) {
            assertThat(hasLiveOption).isTrue()
            assertThat(hasAnyMatch).isFalse()
            assertThat(hasIgnoredFaireOptionWithSameSku).isTrue()
        }
        assertThat(decide(facts)).isEqualTo(StrandedAutoCreationDecision.IGNORED_ON_FAIRE)
    }

    @Test
    fun `reports a brand-set do-not-import preference whatever its state`() {
        val posProductIds = seedUnmatchedProducts(numberOfProducts = 4)
        val requestedRemovalId = posProductIds[0]
        val processedRemovalId = posProductIds[1]
        val defaultPreferenceId = posProductIds[2]
        val importedId = posProductIds[3]
        seedImportPreference(requestedRemovalId, importToFaire = false, setByUser = true, state = REQUESTED)
        seedImportPreference(processedRemovalId, importToFaire = false, setByUser = true, state = PROCESSED)
        seedImportPreference(defaultPreferenceId, importToFaire = false, setByUser = false, state = REQUESTED)
        seedImportPreference(importedId, importToFaire = true, setByUser = true, state = REQUESTED)

        val facts = findFactsById(posProductIds)

        assertThat(facts.getValue(requestedRemovalId).hasDoNotImportPreference).isTrue()
        assertThat(facts.getValue(processedRemovalId).hasDoNotImportPreference).isTrue()
        assertThat(facts.getValue(defaultPreferenceId).hasDoNotImportPreference).isFalse()
        assertThat(facts.getValue(importedId).hasDoNotImportPreference).isFalse()
        assertThat(facts.getValue(importedId).hasIgnoredFaireOptionWithSameSku).isFalse()
    }

    @Test
    fun `treats a product whose only match row is deleted from Faire as having Faire history`() {
        val posProductId = seedProductWithOneMatchRow(MatchStatus.DELETED_FROM_FAIRE) { session, dbMatch ->
            softDeleteFaireProduct(session, dbMatch)
            dbMatch.recomputeMatchStatus()
        }

        assertHasFaireHistory(posProductId)
    }

    @Test
    fun `treats a product whose only match row is deleted on both sides as having Faire history`() {
        val posProductId = seedProductWithOneMatchRow(MatchStatus.DELETED) { session, dbMatch ->
            softDeleteFaireProduct(session, dbMatch)
            val dbPosOption = checkNotNull(dbMatch.pos_product_option)
            dbPosOption.delete()
            session.update(dbPosOption)
            dbMatch.recomputeMatchStatus()
        }

        assertHasFaireHistory(posProductId)
    }

    @Test
    fun `does not count a deleted option as live or matched`() {
        val posProductId = seedUnmatchedProducts(numberOfProducts = 1).single()
        matchBySku(posProductId)
        transactor.callPrimary { session ->
            session.load(posProductId).options.forEach { dbOption ->
                dbOption.delete()
                session.update(dbOption)
            }
        }

        val facts = findFactsById(listOf(posProductId)).getValue(posProductId)

        with(facts) {
            assertThat(hasLiveOption).isFalse()
            assertThat(hasMatchedLiveOption).isFalse()
        }
    }

    @Test
    fun `flags too many variants from either validation result flag`() {
        val posProductIds = seedUnmatchedProducts(numberOfProducts = 3)
        val tooManyVariantsId = posProductIds[0]
        val tooManyOptionsId = posProductIds[1]
        val validId = posProductIds[2]
        seedValidationResult(tooManyVariantsId, moreThanThreeVariants = true, moreThanMaxSupportedOptions = false)
        seedValidationResult(tooManyOptionsId, moreThanThreeVariants = false, moreThanMaxSupportedOptions = true)
        seedValidationResult(validId, moreThanThreeVariants = false, moreThanMaxSupportedOptions = false)

        val facts = findFactsById(listOf(tooManyVariantsId, tooManyOptionsId, validId))

        assertThat(facts.getValue(tooManyVariantsId).hasTooManyVariants).isTrue()
        assertThat(facts.getValue(tooManyOptionsId).hasTooManyVariants).isTrue()
        assertThat(facts.getValue(validId).hasTooManyVariants).isFalse()
    }

    private fun seedUnmatchedProducts(
        numberOfProducts: Int,
        numberOfOptionsPerProduct: Int = 1,
    ): List<Id<DbPosProduct>> {
        val shopifyProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = numberOfProducts,
            numberOfOptionPairsPerProduct = numberOfOptionsPerProduct,
        ).shopifyProducts
        return transactor.callPrimary { session ->
            BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!).enableAutomaticProductMatching()
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .forEach { session.delete(it) }
            shopifyProducts.map { shopifyProduct ->
                val posProductId = PosProductQueries.singleByExternalId(
                    session = session,
                    posLinkId = brandsPosTester.posLinkId!!,
                    externalId = shopifyProduct.id.toString(),
                ).id
                ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)
                    ?.let { session.delete(it) }
                posProductId
            }
        }
    }

    private fun matchBySku(posProductId: Id<DbPosProduct>) {
        val skus = transactor.callPrimaryReadOnly { session ->
            session.load(posProductId).options.mapNotNullToSet { it.sku }
        }
        brandProductOptionMatcher.runAutomaticSkuMatcher(
            brandLinkId = brandsPosTester.getBrandLinkId(),
            skusToMatch = skus,
        )
    }

    private fun seedProductWithOneMatchRow(
        expectedStatus: MatchStatus,
        update: (WriteSession, DbBrandProductOptionMatch) -> Unit,
    ): Id<DbPosProduct> {
        val posProductId = seedUnmatchedProducts(numberOfProducts = 1, numberOfOptionsPerProduct = 2).single()
        matchBySku(posProductId)
        transactor.callPrimary { session ->
            val dbMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .filter { it.pos_product_option?.productId == posProductId }
                .sortedBy { it.id.longValue() }
            assertThat(dbMatches).hasSize(2)
            session.delete(dbMatches.last())
            val dbMatch = dbMatches.first()
            update(session, dbMatch)
            session.update(dbMatch)
            assertThat(dbMatch.match_status).isEqualTo(expectedStatus)
        }
        return posProductId
    }

    private fun softDeleteFaireProduct(session: WriteSession, dbMatch: DbBrandProductOptionMatch) {
        val dbFaireProduct = dbMatch.faire_product_option.product
        dbFaireProduct.options.forEach { dbFaireOption ->
            dbFaireOption.lifecycle_state2 = SOFT_DELETED
            session.update(dbFaireOption)
        }
        dbFaireProduct.lifecycle_state2 = SOFT_DELETED
        session.update(dbFaireProduct)
    }

    private fun assertHasFaireHistory(posProductId: Id<DbPosProduct>) {
        val facts = findFactsById(listOf(posProductId)).getValue(posProductId)

        with(facts) {
            assertThat(hasLiveOption).isTrue()
            assertThat(hasMatchedLiveOption).isFalse()
            assertThat(hasAnyMatch).isTrue()
        }
        assertThat(decide(facts)).isEqualTo(StrandedAutoCreationDecision.HAS_FAIRE_HISTORY)
    }

    private fun decide(facts: StrandedAutoCreationProductFacts): StrandedAutoCreationDecision {
        return RepublishStrandedAutoCreationEligibility.decide(facts, facts.createdAt.plus(Duration.ofDays(1)))
    }

    private fun seedImportPreference(
        posProductId: Id<DbPosProduct>,
        importToFaire: Boolean,
        setByUser: Boolean,
        state: PosProductImportPreferenceState,
    ) {
        transactor.callPrimary { session ->
            val posLinkId = brandsPosTester.posLinkId!!
            PosProductImportPreferenceQueries.getByPosProductId(session, posLinkId, posProductId)
                ?.let { session.delete(it) }
            importPreferenceFactory.create(
                session = session,
                posLinkId = posLinkId,
                dbPosProduct = session.load(posProductId),
                importToFaire = importToFaire,
                state = state,
                setByUser = setByUser,
            )
        }
    }

    private fun seedValidationResult(
        posProductId: Id<DbPosProduct>,
        moreThanThreeVariants: Boolean,
        moreThanMaxSupportedOptions: Boolean,
    ) {
        transactor.callPrimary { session ->
            validationResultsFactory.create(
                session = session,
                dbPosProduct = session.load(posProductId),
                productImageMissing = false,
                productOptionPricesMissing = false,
                productOptionsHaveNonPositivePrices = false,
                productOptionPricesMismatchBrandCurrency = false,
                productHasMoreThanThreeOptions = moreThanThreeVariants,
                productHasMoreThanMaxSupportedVariants = moreThanMaxSupportedOptions,
            )
        }
    }

    private fun findFactsById(
        posProductIds: List<Id<DbPosProduct>>,
        brandLinkId: Id<DbBrandLink> = brandsPosTester.getBrandLinkId(),
    ): Map<Id<DbPosProduct>, StrandedAutoCreationProductFacts> = transactor.callPrimaryReadOnly { session ->
        RepublishStrandedAutoCreationBackfillQueries.findProductFacts(
            session = session,
            brandLinkId = brandLinkId,
            posLinkId = brandsPosTester.posLinkId!!,
            posProductIds = posProductIds,
        ).associateBy { it.posProductId }
    }
}
