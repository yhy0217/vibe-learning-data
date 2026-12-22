package com.faire.catalogs.bulk_products

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.service.toWire
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val T_SHIRT = "T-shirt"
private const val AARDVARK_SHIRT = "Aardvark shirt"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsEditPrePacksTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(T_SHIRT)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `option level values are applied to underlying options`() {
        val product = seedProduct(sizes = listOf("S", "M", "L"))
        val prepack1 = createPrepack(product, listOf("S", "M"), name = "Prepack 1")
        val prepack2 = createPrepack(product, listOf("M", "L"), name = "Prepack 2")
        val rows = exportRows(product)

        val skuResult = bulkImportRunResults.submit(
            brandUser,
            listOf(
                rows[0] + mapOf(
                    SKU to "new sku 1",
                    PACKAGED_WIDTH to "10",
                    PACKAGED_DIMENSIONS_UNIT to "cm",
                    SELLING_METHOD to "By the case",
                ),
            ) + rows.drop(1),
        )

        skuResult.assertOverview(productsUpdatedCount = 1L)
        assertThat(skuResult.successActions(AARDVARK_SHIRT)).containsOnlyOnce(ENTITY_UPDATED)
        assertThat(prepackNamesByToken(product)).isEqualTo(
            mapOf(prepack1.token to "Prepack 1", prepack2.token to "Prepack 2"),
        )
        with(skuResult.product(AARDVARK_SHIRT).options.associateBy { it.variations.single().value_ }) {
            assertThat(mapValues { it.value.brandCode })
                .isEqualTo(mapOf("S" to "new sku 1", "M" to "new sku 1", "L" to "Size-L"))
            assertThat(mapValues { it.value.caseMeasurements?.width })
                .isEqualTo(mapOf("S" to 10.0, "M" to 10.0, "L" to null))
        }

        val conflictingRows = exportRows(product)
        val conflictResult = bulkImportRunResults.submit(
            brandUser,
            listOf(conflictingRows[0] + (SKU to "new sku 1"), conflictingRows[1] + (SKU to "new sku 2")) +
                conflictingRows.drop(2),
        )

        conflictResult.assertOverview(productsWithErrorsCount = 1L)
        val conflictMessages = conflictResult.entityLogs
            .filter { it.productToken == product.token }
            .map { it.englishStatusMessage }
        assertThat(conflictMessages)
            .isNotEmpty()
            .containsOnly(
                "These options are in more than one prepack, with a different SKU in each: M. Use the same SKU for each option in every " +
                    "prepack.",
            )
    }

    @Test
    @RunJobs
    fun `prepacks can be converted to Open Sizing`() {
        val product = seedProduct(colors = listOf("Bronze", "Silver"), sizes = listOf("S", "L"))
        createPrepack(product, listOf("Bronze / S", "Bronze / L"), name = "Prepack 1")
        val openSizingRows = exportRows(product).map { row ->
            row + mapOf(
                MIN_ORDER_QUANTITY_TYPE to "Open Sizing",
                MINIMUM_ORDER_QUANTITY to "6",
                CASE_QUANTITY to "",
                OPTION_STATUS to "Unpublished",
                SELLING_METHOD to "Open Sizing",
            )
        }

        val result = bulkImportRunResults.submit(brandUser, openSizingRows)

        result.assertOverview(productsUpdatedCount = 1L)
        with(result.product(AARDVARK_SHIRT)) {
            assertThat(minOrderQuantity).isEqualTo(0L)
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(6L)
        }
        assertThat(result.prepacksByProductName.getValue(AARDVARK_SHIRT)).isEmpty()
    }

    private fun seedProduct(colors: List<String> = listOf(), sizes: List<String>): Product {
        val variationCombinations = if (colors.isEmpty()) {
            sizes.map { size -> listOf(ProductVariation(name = "Size", value_ = size)) }
        } else {
            colors.flatMap { color ->
                sizes.map { size ->
                    listOf(
                        ProductVariation(name = "Color", value_ = color),
                        ProductVariation(name = "Size", value_ = size),
                    )
                }
            }
        }
        val usaPrice = price(USA, retailCents = 20_00L, wholesaleCents = 10_00L, currency = CurrencyUnit.USD)
        return productBuilderProvider.get()
            .setName(AARDVARK_SHIRT)
            .setTaxonomyType(T_SHIRT)
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .setProductOptions(
                variationCombinations.map { variations ->
                    ProductOption(
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                        brandCode = variations.joinToString { "${it.name}-${it.value_}" },
                        wholesalePriceCents = 10_00L,
                        retailPriceCents = 20_00L,
                        prices = listOf(usaPrice),
                        variations = variations,
                        orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
                    )
                },
            )
            .build(brandUser.brand)
    }

    private fun createPrepack(product: Product, optionNames: List<String>, name: String? = null): ProductCollection {
        val optionsByName = product.options.associateBy { it.name }
        return catalogsCRUDApiHelper.internalBulkCreatePrepacks(
            InternalBulkCreatePrepacksRequest(
                prepacks = listOf(
                    ProductCollection(
                        brandToken = product.brandToken,
                        name = name,
                        state = ProductCollection.State.PUBLISHED,
                        type = ProductCollection.Type.PREPACK,
                        items = optionNames.map { optionName ->
                            ProductCollectionItem(
                                productOptionToken = optionsByName.getValue(optionName).token,
                                productToken = product.token,
                                brandToken = product.brandToken,
                                quantity = 2L,
                            )
                        },
                    ),
                ),
            ),
        ).prepacks.single()
    }

    private fun prepackNamesByToken(product: Product): Map<String?, String?> {
        return transactor.callReplicaReadOnly { session ->
            ProductCollectionQueries.findNonDeletedPrePacksByProductToken(session, product.token!!.toToken())
                .map { wireAdapter.toWire(it) }
                .associate { it.token to it.name }
        }
    }

    private fun exportRows(product: Product): List<Map<ProductColumnIdentifier, String>> {
        return testBulkProductSheetCreator.exportProductRows(brandUser, listOf(product.token!!))
    }

    private fun price(
        country: ISO3166Alpha3,
        retailCents: Long,
        wholesaleCents: Long,
        currency: CurrencyUnit,
    ): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = GeoConstraint(country = country),
            retailPrice = moneyOf(retailCents, currency),
            wholesalePrice = moneyOf(wholesaleCents, currency),
        )
    }
}
