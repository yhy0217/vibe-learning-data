package com.faire.shop_integration.match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.util.UUID

private const val MATCHING_SKU = "Matching Sku"
private const val MATCHING_SKU_2 = "Matching Sku 2"

/**
 * Covers [SkuProductMatcher.findAllMatchedSkus]'s DB-level eligibility filtering (lifecycle state,
 * deleted POS options, the `skusToMatch` filter) against manually seeded `DbPosProductOption` /
 * `DbFaireBrandProductOption` rows, instead of a full Shopify product-pull pipeline. The actual
 * pairing decision among already-eligible options is pure logic covered by [SkuMatchResolverTest].
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class SkuProductMatcherComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var skuProductMatcher: SkuProductMatcher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var faireBrandProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var faireBrandProductOptionFactory: DbFaireBrandProductOption.Factory

    private lateinit var brandToken: Token<BRAND>
    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never runs, so the
        // schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        brandToken = Token.generate()
        testSetupHelper.createBrand(brandToken = brandToken)

        transactor.callPrimary { session ->
            val dbPosLink = posLinkFactory.create(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = "merchant-${brandToken.id}",
                    accessToken = "test-access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = setOf(),
                    appInstalledAt = clock.currentInstant(),
                ),
            )
            dbPosLink.advanceFromLinkingToLinkedState(clock.currentInstant())

            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
                automaticSkuMatching = true,
            )
            dbBrandLink.moveToLinkedState()
            session.save(dbPosLink)
            session.save(dbBrandLink)

            posLinkId = dbPosLink.id
            brandLinkId = dbBrandLink.id
        }
    }

    @Test
    fun `finds the pos and faire options that share a unique sku`() {
        val posOptionId = seedPosProductOption(sku = MATCHING_SKU)
        val faireOptionToken = seedFaireProductOption(sku = MATCHING_SKU)

        with(findMatchedSkus().single()) {
            assertThat(sku).isEqualTo(MATCHING_SKU)
            assertThat(this.faireOptionToken).isEqualTo(faireOptionToken)
            assertThat(this.posOptionId).isEqualTo(posOptionId)
        }
    }

    @Test
    fun `only matches skus included in the skusToMatch filter`() {
        val posOptionId = seedPosProductOption(sku = MATCHING_SKU)
        val faireOptionToken = seedFaireProductOption(sku = MATCHING_SKU)
        seedPosProductOption(sku = MATCHING_SKU_2)
        seedFaireProductOption(sku = MATCHING_SKU_2)

        with(findMatchedSkus(skusToMatch = setOf(MATCHING_SKU)).single()) {
            assertThat(sku).isEqualTo(MATCHING_SKU)
            assertThat(this.faireOptionToken).isEqualTo(faireOptionToken)
            assertThat(this.posOptionId).isEqualTo(posOptionId)
        }
    }

    @ParameterizedTest
    @EnumSource(LifecycleState::class, names = ["DRAFT", "SOFT_DELETED"])
    fun `excludes faire options whose product is in draft or soft-deleted lifecycle state`(
        productLifecycleState: LifecycleState,
    ) {
        seedPosProductOption(sku = MATCHING_SKU)
        seedFaireProductOption(sku = MATCHING_SKU, productLifecycleState = productLifecycleState)

        assertThat(findMatchedSkus()).isEmpty()
    }

    @Test
    fun `excludes faire options with soft-deleted lifecycle state`() {
        seedPosProductOption(sku = MATCHING_SKU)
        seedFaireProductOption(sku = MATCHING_SKU, optionLifecycleState = LifecycleState.SOFT_DELETED)

        assertThat(findMatchedSkus()).isEmpty()
    }

    @Test
    fun `excludes deleted pos options from matching`() {
        seedPosProductOption(sku = MATCHING_SKU, deleted = true)
        seedFaireProductOption(sku = MATCHING_SKU)

        assertThat(findMatchedSkus()).isEmpty()
    }

    private fun findMatchedSkus(skusToMatch: Set<String> = setOf()): List<MatchedPair> {
        return transactor.callPrimaryReadOnly { session ->
            skuProductMatcher.findAllMatchedSkus(session, brandLinkId, skusToMatch)
        }
    }

    private fun seedPosProductOption(sku: String?, deleted: Boolean = false): Id<DbPosProductOption> {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val externalId = "pos-option-${UUID.randomUUID()}"
            val dbPosProduct = DbPosProduct(dbPosLink, "pos-product-${UUID.randomUUID()}").apply {
                external_updated_at = clock.currentInstant()
                transientJson = "{}"
            }
            session.save(dbPosProduct)

            val dbPosProductOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                externalId = externalId,
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            ).apply { this.sku = sku }
            session.save(dbPosProductOption)
            if (deleted) {
                dbPosProductOption.delete()
            }

            dbPosProductOption.id
        }
    }

    private fun seedFaireProductOption(
        sku: String?,
        productLifecycleState: LifecycleState = PUBLISHED,
        optionLifecycleState: LifecycleState = PUBLISHED,
    ): Token<PRODUCT_OPTION> {
        return transactor.callPrimary { session ->
            val dbFaireBrandProduct = faireBrandProductFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = brandToken,
                name = "Faire Product",
                description = null,
                unitMultiplier = null,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            ).apply { lifecycle_state2 = productLifecycleState }
            session.save(dbFaireBrandProduct)

            val dbFaireBrandProductOption = faireBrandProductOptionFactory.create(
                session = session,
                dbFaireBrandProduct = dbFaireBrandProduct,
                token = Token.generate(),
                name = "Faire Option",
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            ).apply {
                this.sku = sku
                this.lifecycle_state2 = optionLifecycleState
            }
            session.save(dbFaireBrandProductOption)

            dbFaireBrandProductOption.token
        }
    }
}
