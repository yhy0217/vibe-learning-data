package com.faire.shop_integration.match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.PaginationData
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.MANUAL
import com.faire.shop_integration.PosProductOptionSearchBy
import com.faire.shop_integration.PosProductOptionSearchBy.NAME
import com.faire.shop_integration.PosProductOptionSearchBy.PRODUCT_NAME
import com.faire.shop_integration.PosProductOptionSearchBy.SKU
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.SearchPosProductSummary
import com.faire.shop_integration.SearchPosProductVariantSummary
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductValidationResults
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Covers [BrandPosCatalogSearchService.searchUnlinkedCatalogForBrand]'s filtering, pagination, counting, and search
 * behavior directly against manually seeded `DbPosProduct` / `DbPosProductOption` rows, instead of a full
 * Shopify-to-Faire catalog import. Whether a [DbPosProduct] is validation-eligible for import is a decision owned by
 * [com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator] and stays covered by
 * `ShopifyDbPosProductValidatorTest`; here we seed the resulting validation flags directly.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandPosCatalogSearchServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandPosCatalogSearchService: BrandPosCatalogSearchService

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
    private lateinit var validationResultsFactory: DbShopifyPosProductValidationResults.Factory

    @Inject
    private lateinit var faireBrandProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var faireBrandProductOptionFactory: DbFaireBrandProductOption.Factory

    @Inject
    private lateinit var brandProductOptionMatchFactory: DbBrandProductOptionMatch.Factory

    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never runs, so the
        // schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken = brandToken)

        transactor.callPrimary { session ->
            val dbPosLink = posLinkFactory.create(session, posType = RetailerPosType.SHOPIFY, linkingData = null)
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
    fun `excludes products with a missing image, archived or draft status, or too many variants or options`() {
        val (product1, product2) = seedAlphaAndBravoProducts()
        seedImportableProduct(
            externalId = "product-missing-image",
            name = "Missing Image Product",
            variants = listOf(VariantSpec(externalId = "option-3", name = "Only Option", sku = "SKU-300")),
            hasImage = false,
        )
        seedImportableProduct(
            externalId = "product-archived",
            name = "Archived Product",
            variants = listOf(VariantSpec(externalId = "option-4", name = "Only Option", sku = "SKU-400")),
            status = "archived",
        )
        seedImportableProduct(
            externalId = "product-draft",
            name = "Draft Product",
            variants = listOf(VariantSpec(externalId = "option-5", name = "Only Option", sku = "SKU-500")),
            status = "draft",
        )
        seedImportableProduct(
            externalId = "product-too-many-variants",
            name = "Too Many Variants Product",
            variants = listOf(VariantSpec(externalId = "option-6", name = "Only Option", sku = "SKU-600")),
            hasMoreThanThreeVariants = true,
        )
        seedImportableProduct(
            externalId = "product-too-many-options",
            name = "Too Many Options Product",
            variants = listOf(VariantSpec(externalId = "option-7", name = "Only Option", sku = "SKU-700")),
            hasMoreThanMaxSupportedOptions = true,
        )

        assertThat(search().products).containsExactly(product1.summary, product2.summary)
    }

    @Test
    fun `excludes a product once one of its variants is matched to a Faire product option`() {
        val (product1, product2) = seedAlphaAndBravoProducts()
        matchProductOption(product2.optionIds.first())

        assertThat(search().products).containsExactly(product1.summary)
    }

    @Test
    fun `paginates search results ordered by product name`() {
        val (product1, product2) = seedAlphaAndBravoProducts()

        val page1 = search(pageNumber = 1, pageSize = 1)
        assertThat(page1.paginationData).isEqualTo(
            PaginationData(pageNumber = 1, pageSize = 1, pageCount = 2, totalResults = 2),
        )
        assertThat(page1.products).containsExactly(product1.summary)

        val page2 = search(pageNumber = 2, pageSize = 1)
        assertThat(page2.paginationData).isEqualTo(
            PaginationData(pageNumber = 2, pageSize = 1, pageCount = 2, totalResults = 2),
        )
        assertThat(page2.products).containsExactly(product2.summary)

        val fullPage = search(pageNumber = 1, pageSize = 3)
        assertThat(fullPage.paginationData).isEqualTo(
            PaginationData(pageNumber = 1, pageSize = 3, pageCount = 1, totalResults = 2),
        )
        assertThat(fullPage.products).containsExactly(product1.summary, product2.summary)
    }

    @Test
    fun `returns total product and product variant counts`() {
        seedAlphaAndBravoProducts()

        val response = search()

        assertThat(response.totalProducts).isEqualTo(2)
        assertThat(response.totalProductVariants).isEqualTo(3)
    }

    @Test
    fun `returns products matching sku, restricting variants to the matching ones`() {
        val (product1, product2) = seedAlphaAndBravoProducts()

        val allResults = search(query = "SKU", searchBy = SKU)
        assertThat(allResults.products).containsExactly(product1.summary, product2.summary)
        assertThat(allResults.totalProducts).isEqualTo(2)
        assertThat(allResults.totalProductVariants).isEqualTo(3)

        val onlyMatchingVariant = search(query = "201", searchBy = SKU)
        assertThat(onlyMatchingVariant.products).containsExactly(
            product2.summary.copy(variants = listOf(product2.summary.variants.first())),
        )
        assertThat(onlyMatchingVariant.totalProducts).isEqualTo(1)
        assertThat(onlyMatchingVariant.totalProductVariants).isEqualTo(1)
    }

    @Test
    fun `returns products matching option name, restricting variants to the matching ones`() {
        val (product1, product2) = seedAlphaAndBravoProducts()

        val allResults = search(query = "Color", searchBy = NAME)
        assertThat(allResults.products).containsExactly(product1.summary, product2.summary)
        assertThat(allResults.totalProducts).isEqualTo(2)
        assertThat(allResults.totalProductVariants).isEqualTo(3)

        val onlyMatchingVariant = search(query = "Size M", searchBy = NAME)
        assertThat(onlyMatchingVariant.products).containsExactly(
            product2.summary.copy(variants = listOf(product2.summary.variants.first())),
        )
        assertThat(onlyMatchingVariant.totalProducts).isEqualTo(1)
        assertThat(onlyMatchingVariant.totalProductVariants).isEqualTo(1)
    }

    @Test
    fun `returns products matching product name, keeping all of their variants`() {
        val (product1, product2) = seedAlphaAndBravoProducts()

        val allResults = search(query = "Product", searchBy = PRODUCT_NAME)
        assertThat(allResults.products).containsExactly(product1.summary, product2.summary)
        assertThat(allResults.totalProducts).isEqualTo(2)
        assertThat(allResults.totalProductVariants).isEqualTo(3)

        val onlyProduct2 = search(query = "Bravo", searchBy = PRODUCT_NAME)
        assertThat(onlyProduct2.products).containsExactly(product2.summary)
        assertThat(onlyProduct2.totalProducts).isEqualTo(1)
        assertThat(onlyProduct2.totalProductVariants).isEqualTo(2)
    }

    private fun seedAlphaAndBravoProducts(): AlphaAndBravoProducts {
        val alpha = seedImportableProduct(
            externalId = "product-1",
            name = "Alpha Product",
            variants = listOf(VariantSpec(externalId = "option-1", name = "Color Red", sku = "SKU-100")),
        )
        val bravo = seedImportableProduct(
            externalId = "product-2",
            name = "Bravo Product",
            variants = listOf(
                VariantSpec(externalId = "option-2a", name = "Color Blue - Size S", sku = "SKU-200"),
                VariantSpec(externalId = "option-2b", name = "Color Blue - Size M", sku = "SKU-201"),
            ),
        )
        return AlphaAndBravoProducts(alpha, bravo)
    }

    private fun search(
        query: String? = null,
        searchBy: PosProductOptionSearchBy = PRODUCT_NAME,
        pageNumber: Long = 1,
        pageSize: Long = 10,
    ) = brandPosCatalogSearchService.searchUnlinkedCatalogForBrand(
        posLinkId = posLinkId,
        query = query,
        searchBy = searchBy,
        pageNumber = pageNumber,
        pageSize = pageSize,
    )

    private fun matchProductOption(posProductOptionId: Id<DbPosProductOption>) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            val dbPosProductOption = session.load(posProductOptionId)
            val dbFaireBrandProduct = faireBrandProductFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = dbBrandLink.faire_brand.token,
                name = "Matched Faire Product",
                description = null,
                unitMultiplier = null,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            val dbFaireBrandProductOption = faireBrandProductOptionFactory.create(
                session = session,
                dbFaireBrandProduct = dbFaireBrandProduct,
                token = Token.generate(),
                name = "Matched Faire Option",
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            brandProductOptionMatchFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                dbFaireBrandProductOption = dbFaireBrandProductOption,
                dbPosProductOption = dbPosProductOption,
                matchSourceData = DbBrandProductOptionMatch.Factory.MatchSourceData.Simple(MANUAL),
            )
        }
    }

    private fun seedImportableProduct(
        externalId: String,
        name: String,
        variants: List<VariantSpec>,
        status: String? = null,
        hasImage: Boolean = true,
        hasMoreThanThreeVariants: Boolean = false,
        hasMoreThanMaxSupportedOptions: Boolean = false,
    ): SeededProduct {
        return transactor.callPrimary { session ->
            val dbPosLink = session.load(posLinkId)
            val dbPosProduct = DbPosProduct(dbPosLink, externalId).apply {
                this.name = name
                this.status = status
                external_updated_at = clock.currentInstant()
                transientJson = "{}"
            }
            session.save(dbPosProduct)

            val imageUrl = if (hasImage) "https://example.com/${dbPosProduct.id}.png" else null
            if (imageUrl != null) {
                val dbPosImage = DbPosImageV2.Factory.create(
                    session = session,
                    sourceUrl = null,
                    externalUrl = imageUrl,
                    externalId = "image-${dbPosProduct.id}",
                    status = DbPosImageV2.Status.READY,
                )
                dbPosProduct.imagesV2 = mutableListOf(dbPosImage)
                session.update(dbPosProduct)
            }

            val optionIds = variants.map { variant ->
                val dbPosProductOption = posProductOptionFactory.createInstance(
                    dbPosLink = dbPosLink,
                    dbPosProduct = dbPosProduct,
                    externalId = variant.externalId,
                    externalUpdatedAt = clock.currentInstant(),
                    transientJson = "{}",
                ).apply {
                    this.name = variant.name
                    this.sku = variant.sku
                }
                session.save(dbPosProductOption)
                dbPosProductOption.id
            }

            validationResultsFactory.create(
                session = session,
                dbPosProduct = dbPosProduct,
                productImageMissing = !hasImage,
                productOptionPricesMissing = false,
                productOptionsHaveNonPositivePrices = false,
                productOptionPricesMismatchBrandCurrency = false,
                productHasMoreThanThreeOptions = hasMoreThanThreeVariants,
                productHasMoreThanMaxSupportedVariants = hasMoreThanMaxSupportedOptions,
            )

            SeededProduct(
                optionIds = optionIds,
                summary = SearchPosProductSummary(
                    externalId = dbPosProduct.external_id,
                    name = name,
                    imageUrl = imageUrl,
                    variants = variants
                        .map { SearchPosProductVariantSummary(externalId = it.externalId, name = it.name, sku = it.sku) }
                        .sortedBy { it.name },
                ),
            )
        }
    }

    private data class VariantSpec(
        val externalId: String,
        val name: String,
        val sku: String,
    )

    private data class SeededProduct(
        val optionIds: List<Id<DbPosProductOption>>,
        val summary: SearchPosProductSummary,
    )

    private data class AlphaAndBravoProducts(
        val alpha: SeededProduct,
        val bravo: SeededProduct,
    )
}
