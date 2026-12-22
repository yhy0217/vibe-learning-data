package com.faire.shop_integration.link.internal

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
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbInventoryCount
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
import java.util.UUID

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class BrandProductOptionInventoryServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandProductOptionInventoryService: BrandProductOptionInventoryService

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
    private lateinit var faireBrandProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var faireBrandProductOptionFactory: DbFaireBrandProductOption.Factory

    @Inject
    private lateinit var posProductOptionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var brandProductOptionMatchFactory: DbBrandProductOptionMatch.Factory

    @Inject
    private lateinit var inventoryCountFactory: DbInventoryCount.Factory

    private lateinit var brandToken: Token<BRAND>
    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        brandToken = Token.generate()
        testSetupHelper.createBrand(brandToken = brandToken)

        transactor.callPrimary { session ->
            val dbPosLink = posLinkFactory.create(session = session, posType = RetailerPosType.SHOPIFY, linkingData = null)
            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            posLinkId = dbPosLink.id
            brandLinkId = dbBrandLink.id
        }
    }

    @Test
    fun `returns quantities for multiple matched product option tokens`() {
        val optionA = seedMatchedOption()
        val optionB = seedMatchedOption()
        seedInventoryCount(optionA.posExternalId, quantity = 7L)
        seedInventoryCount(optionB.posExternalId, quantity = 12L)

        val quantities = getAvailableQuantities(optionA.faireOptionToken, optionB.faireOptionToken)

        assertThat(quantities).containsEntry(optionA.faireOptionToken.id, 7L)
        assertThat(quantities).containsEntry(optionB.faireOptionToken.id, 12L)
    }

    @Test
    fun `aggregates inventory quantities across multiple locations`() {
        val option = seedMatchedOption()
        seedInventoryCount(option.posExternalId, quantity = 7L, locationId = "location-1")
        seedInventoryCount(option.posExternalId, quantity = 5L, locationId = "location-2")

        val quantities = getAvailableQuantities(option.faireOptionToken)

        assertThat(quantities).containsEntry(option.faireOptionToken.id, 12L)
    }

    @Test
    fun `omits product option tokens without a matching pos mapping`() {
        val matchedOption = seedMatchedOption()
        val unmatchedProductOptionToken = Token.generate<PRODUCT_OPTION>()
        seedInventoryCount(matchedOption.posExternalId, quantity = 9L)

        val quantities = getAvailableQuantities(matchedOption.faireOptionToken, unmatchedProductOptionToken)

        assertThat(quantities).containsEntry(matchedOption.faireOptionToken.id, 9L)
        assertThat(quantities).doesNotContainKey(unmatchedProductOptionToken.id)
    }

    @Test
    fun `reports same quantity for multiple faire options matched to a shared pos option`() {
        val sharedPosOption = seedMatchedOption()
        val secondFaireOptionToken = seedFaireProductOption()
        matchFaireOptionToPosOption(secondFaireOptionToken, sharedPosOption.posOptionId)
        seedInventoryCount(sharedPosOption.posExternalId, quantity = 15L)

        val quantities = getAvailableQuantities(sharedPosOption.faireOptionToken, secondFaireOptionToken)

        assertThat(quantities)
            .containsEntry(sharedPosOption.faireOptionToken.id, 15L)
            .containsEntry(secondFaireOptionToken.id, 15L)
    }

    @Test
    fun `returns zero quantity for matched options with no inventory count records`() {
        val option = seedMatchedOption()

        val quantities = getAvailableQuantities(option.faireOptionToken)

        assertThat(quantities).containsEntry(option.faireOptionToken.id, 0L)
    }

    private fun getAvailableQuantities(vararg productOptionTokens: Token<PRODUCT_OPTION>): Map<String, Long> {
        return brandProductOptionInventoryService.getAvailableQuantityByProductOptionToken(
            brandLinkId = brandLinkId,
            posLinkId = posLinkId,
            productOptionTokens = productOptionTokens.toList(),
        )
    }

    private fun seedMatchedOption(): MatchedOption {
        val faireOptionToken = seedFaireProductOption()
        val posOptionId = seedPosProductOption()
        matchFaireOptionToPosOption(faireOptionToken, posOptionId)
        val posExternalId = transactor.callPrimaryReadOnly { session -> session.load(posOptionId).external_id }
        return MatchedOption(faireOptionToken, posOptionId, posExternalId)
    }

    private fun seedFaireProductOption(): Token<PRODUCT_OPTION> {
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
            )
            faireBrandProductOptionFactory.create(
                session = session,
                dbFaireBrandProduct = dbFaireBrandProduct,
                token = Token.generate(),
                name = "Faire Option",
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            ).token
        }
    }

    private fun seedPosProductOption(): Id<DbPosProductOption> {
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
            )
            session.save(dbPosProductOption)
            dbPosProductOption.id
        }
    }

    private fun matchFaireOptionToPosOption(
        faireOptionToken: Token<PRODUCT_OPTION>,
        posOptionId: Id<DbPosProductOption>,
    ) {
        transactor.callPrimary { session ->
            brandProductOptionMatchFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                dbFaireBrandProductOption = FaireBrandProductOptionQueries.findByToken(session, faireOptionToken),
                dbPosProductOption = session.load(posOptionId),
                matchSourceData = MatchSourceData.Simple(BrandMatchSource.AUTOMATIC_BY_SKU),
            )
        }
    }

    private fun seedInventoryCount(posExternalId: String, quantity: Long, locationId: String? = null) {
        transactor.callPrimary { session ->
            inventoryCountFactory.create(
                session = session,
                dbPosLink = session.load(posLinkId),
                locationId = locationId,
                posProductOptionExternalId = posExternalId,
                quantity = quantity,
                externalUpdatedAt = clock.currentInstant(),
            )
        }
    }

    private data class MatchedOption(
        val faireOptionToken: Token<PRODUCT_OPTION>,
        val posOptionId: Id<DbPosProductOption>,
        val posExternalId: String,
    )
}
