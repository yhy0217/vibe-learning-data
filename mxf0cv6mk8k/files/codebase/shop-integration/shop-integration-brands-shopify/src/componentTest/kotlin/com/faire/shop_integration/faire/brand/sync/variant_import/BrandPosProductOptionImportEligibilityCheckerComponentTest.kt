package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.entity_resolution.BrandEntityResolutionPendingLinkStatus
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionPendingLink
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionPrice
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariation
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val EMPTY_TRANSIENT_JSON = "{}"
private const val SHOPIFY_VARIANT_ID = 44_000_000_001L
private const val PENDING_CONFIDENCE_SCORE = 0.65

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportEligibilityCheckerComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var checker: BrandPosProductOptionImportEligibilityChecker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var posLinkFactory: DbPosLink.Factory

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var pendingLinkFactory: DbBrandEntityResolutionPendingLink.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var dbPosLink: DbPosLink
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        val brandToken: Token<BRAND> = Token.generate()
        testSetupHelper.createBrand(brandToken = brandToken, shopCurrency = CurrencyUnit.USD)

        transactor.callPrimary { session ->
            dbPosLink = posLinkFactory.create(session, posType = RetailerPosType.SHOPIFY, linkingData = null)
            brandLinkId = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            ).id
        }
    }

    @Test
    fun `when option is deleted then option is not eligible`() {
        val posProductOptionId = createPosProductOption()
        transactor.callPrimary { session ->
            val dbPosProductOption = session.load(posProductOptionId)
            dbPosProductOption.delete()
            session.update(dbPosProductOption)
        }

        assertEligibility(posProductOptionId, expected = false)
    }

    @Test
    fun `when option is matched to Faire then option is eligible to be imported`() {
        val posProductOptionId = createPosProductOption()

        assertEligibility(posProductOptionId, expected = true, isMatchedToFaire = true)
    }

    @Test
    fun `when unmatched option has any validations then option is not eligible to be imported`() {
        val posProductOptionId = createPosProductOption(hasValidPrice = false)

        assertEligibility(posProductOptionId, expected = false)
    }

    @Test
    fun `when unmatched option has no import metadata then option is eligible to be imported`() {
        val posProductOptionId = createPosProductOption()

        assertEligibility(posProductOptionId, expected = true)
    }

    @Test
    fun `when unmatched option was not matched after last made available then option is eligible to be imported`() {
        val posProductOptionId = createPosProductOption()
        createImportMetadata(posProductOptionId, wasMatchedAfterLastMadeAvailable = false)

        assertEligibility(posProductOptionId, expected = true)
    }

    @Test
    fun `when unmatched option was matched after last made available then option is not eligible to be imported`() {
        val posProductOptionId = createPosProductOption()
        createImportMetadata(posProductOptionId, wasMatchedAfterLastMadeAvailable = true)

        assertEligibility(posProductOptionId, expected = false)
    }

    @Test
    fun `when unmatched option was made available within import window then option is eligible to be imported`() {
        val posProductOptionId = createPosProductOption()

        assertEligibility(posProductOptionId, expected = true)
    }

    @Test
    fun `when unmatched option was made available exactly at cutoff date then option is eligible to be imported`() {
        val posProductOptionId = createPosProductOption()
        clock.advance(Duration.ofDays(30))

        assertEligibility(posProductOptionId, expected = true)
    }

    @Test
    fun `when unmatched option was made available outside import window then option is not eligible to be imported`() {
        val posProductOptionId = createPosProductOption()
        clock.advance(Duration.ofDays(31))

        assertEligibility(posProductOptionId, expected = false)
    }

    @Test
    fun `an unmatched option relisted within import window is eligible to be imported`() {
        val posProductOptionId = createPosProductOption()
        clock.advance(Duration.ofDays(31))
        relist(posProductOptionId)

        assertEligibility(posProductOptionId, expected = true)
    }

    @Test
    fun `an unmatched option relisted exactly at the cutoff date is eligible to be imported`() {
        val posProductOptionId = createPosProductOption()
        clock.advance(Duration.ofDays(31))
        relist(posProductOptionId)
        clock.advance(Duration.ofDays(30))

        assertEligibility(posProductOptionId, expected = true)
    }

    @Test
    fun `an unmatched option relisted outside import window is not eligible to be imported`() {
        val posProductOptionId = createPosProductOption()
        clock.advance(Duration.ofDays(31))
        relist(posProductOptionId)
        clock.advance(Duration.ofDays(31))

        assertEligibility(posProductOptionId, expected = false)
    }

    @Test
    fun `unmatched options are eligible to be imported`() {
        val posProductOptionId = createPosProductOption()

        assertEligibility(posProductOptionId, expected = true)
    }

    @Test
    fun `when the matched faire product has an unmatched option with the same pos product option variations, the pos product option is not eligible to be imported`() {
        val posProductOptionId = createPosProductOption(variations = listOf("Color" to "Red"))
        val internalFaireProduct = faireProductWithUnmatchedOption(variations = listOf("Color" to "Red"))

        assertEligibility(posProductOptionId, internalFaireProduct = internalFaireProduct, expected = false)
    }

    @Test
    fun `when unmatched option has a pending entity resolution link then option is not eligible to be imported`() {
        val posProductOptionId = createPosProductOption(externalId = SHOPIFY_VARIANT_ID.toString())
        createPendingLink(SHOPIFY_VARIANT_ID, BrandEntityResolutionPendingLinkStatus.PENDING)

        assertEligibility(posProductOptionId, expected = false)
    }

    @Test
    fun `when unmatched option has a denied entity resolution link then option is eligible to be imported`() {
        val posProductOptionId = createPosProductOption(externalId = SHOPIFY_VARIANT_ID.toString())
        createPendingLink(SHOPIFY_VARIANT_ID, BrandEntityResolutionPendingLinkStatus.DENIED)

        assertEligibility(posProductOptionId, expected = true)
    }

    @Test
    fun `when another variant has a pending entity resolution link then option is eligible to be imported`() {
        val posProductOptionId = createPosProductOption(externalId = SHOPIFY_VARIANT_ID.toString())
        createPendingLink(SHOPIFY_VARIANT_ID + 1, BrandEntityResolutionPendingLinkStatus.PENDING)

        assertEligibility(posProductOptionId, expected = true)
    }

    @Test
    fun `when entity resolution is off then an option with a pending entity resolution link is eligible to be imported`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106, false)
        val posProductOptionId = createPosProductOption(externalId = SHOPIFY_VARIANT_ID.toString())
        createPendingLink(SHOPIFY_VARIANT_ID, BrandEntityResolutionPendingLinkStatus.PENDING)

        assertEligibility(posProductOptionId, expected = true)
    }

    private fun createPendingLink(shopifyVariantId: Long, status: BrandEntityResolutionPendingLinkStatus) {
        transactor.callPrimary { session ->
            val dbPendingLink = pendingLinkFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                faireProductOptionToken = Token.generate(),
                requestToken = Token.generate(),
                shopifyVariantId = shopifyVariantId,
                confidenceScore = PENDING_CONFIDENCE_SCORE,
            )
            dbPendingLink.status = status
            session.update(dbPendingLink)
        }
    }

    private fun relist(posProductOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            val dbPosProductOption = session.load(posProductOptionId)
            dbPosProductOption.delete()
            dbPosProductOption.undelete(clock)
            session.update(dbPosProductOption)
        }
    }

    private fun createImportMetadata(posProductOptionId: Id<DbPosProductOption>, wasMatchedAfterLastMadeAvailable: Boolean) {
        transactor.callPrimary { session ->
            val dbImportMetadata = DbBrandPosProductOptionImportMetadata().apply {
                brandLink = session.load(brandLinkId)
                posProductOption = session.load(posProductOptionId)
                this.wasMatchedAfterLastMadeAvailable = wasMatchedAfterLastMadeAvailable
            }
            session.save(dbImportMetadata)
        }
    }

    private fun createPosProductOption(
        hasValidPrice: Boolean = true,
        variations: List<Pair<String, String>> = listOf(),
        externalId: String = "option-1",
    ): Id<DbPosProductOption> {
        return transactor.callPrimary { session ->
            val dbPosProduct = DbPosProduct(dbPosLink, "product-1")
            dbPosProduct.external_updated_at = clock.currentInstant()
            dbPosProduct.transientJson = EMPTY_TRANSIENT_JSON
            session.save(dbPosProduct)

            val dbPosProductOption = posProductOptionFactory.createInstance(
                dbPosLink = dbPosLink,
                dbPosProduct = dbPosProduct,
                externalId = externalId,
                externalUpdatedAt = clock.currentInstant(),
                transientJson = EMPTY_TRANSIENT_JSON,
            )
            session.save(dbPosProductOption)

            if (hasValidPrice) {
                session.save(
                    DbPosProductOptionPrice(
                        posLinkId = dbPosLink.id,
                        dbPosProductOption = dbPosProductOption,
                        currencyCode = CurrencyUnit.USD.toString(),
                        priceMinor = 1_000L,
                    ),
                )
            }

            for ((index, variation) in variations.withIndex()) {
                val (name, value) = variation
                session.save(DbPosVariation(name = name, value = value, posProductOption = dbPosProductOption, index = index))
            }

            dbPosProductOption.id
        }
    }

    private fun assertEligibility(
        posProductOptionId: Id<DbPosProductOption>,
        expected: Boolean,
        isMatchedToFaire: Boolean = false,
        internalFaireProduct: InternalProduct = InternalProduct(),
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbPosProductOption = session.load(posProductOptionId)
            val dbBrandLink = session.load(brandLinkId)
            val matchedDbFaireBrandProductOption: DbFaireBrandProductOption? = if (isMatchedToFaire) mockk() else null

            val isEligible = checker.isPosProductOptionEligibleForImportOrVariationUpdate(
                session,
                dbPosProductOption,
                dbBrandLink,
                internalFaireProduct,
                matchedDbFaireBrandProductOption,
                setOf(),
            )

            assertThat(isEligible).isEqualTo(expected)
        }
    }

    private fun faireProductWithUnmatchedOption(variations: List<Pair<String, String>>): InternalProduct {
        return InternalProduct(
            token = "p_1",
            options = listOf(
                InternalProductOption(
                    token = "po_1",
                    variations = variations.map { (name, value) -> InternalProductOption.Variation(name = name, value_ = value) },
                ),
            ),
        )
    }
}
