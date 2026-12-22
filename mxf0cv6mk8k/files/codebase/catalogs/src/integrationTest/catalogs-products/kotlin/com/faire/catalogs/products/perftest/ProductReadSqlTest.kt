package com.faire.catalogs.products.perftest

import com.faire.brands.BrandEvent
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductCoreDataCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.RealProductOptionFulfillmentStrategyReader
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val OPTION_COUNT = 3

private const val PRODUCT_SELECT = "select products"

private const val PRODUCT_OPTION_SELECT = "select product_options"

private const val TAXONOMY_TYPE_SELECT = "select taxonomy_types"

private const val VARIATION_MAP_SELECT = "select product_variation_maps"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductReadSqlTest {
    @MiskTestModule
    private val module = ProductSavePerfTestModule

    @Inject
    private lateinit var sqlRecorder: SqlRecorder

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productionEnvironment: CatalogsWebProductionEnvironment

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private val coreDataCalculator = IndexedProductCoreDataCalculator(RealProductOptionFulfillmentStrategyReader())

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        productionEnvironment.apply()
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `search index core data calculation reads neither the taxonomy type nor the variation map`() {
        val product = createProductWithOptions()

        val report = sqlRecorder.recordOnCurrentThread {
            transactor.callPrimaryReadOnly { session ->
                val dbProduct = ProductQueries.findByToken(session, product.token!!)
                coreDataCalculator.calculate(session, dbProduct)
            }
        }

        println(report.render())
        assertThat(report.count(PRODUCT_SELECT)).isEqualTo(1)
        assertThat(report.count(PRODUCT_OPTION_SELECT)).isPositive()
        assertThat(report.count(TAXONOMY_TYPE_SELECT))
            .describedAs(eagerLoadFailureMessage(TAXONOMY_TYPE_SELECT, "DbCatalogProduct.taxonomyType"))
            .isZero()
        assertThat(report.count(VARIATION_MAP_SELECT))
            .describedAs(eagerLoadFailureMessage(VARIATION_MAP_SELECT, "DbCatalogProductOption.variationMap"))
            .isZero()
    }

    @Test
    fun `loading options by token reads neither their product nor its taxonomy type or variation map`() {
        val optionTokens = createProductWithOptions().options.map { it.token!!.toToken<PRODUCT_OPTION>() }

        val report = sqlRecorder.recordOnCurrentThread {
            transactor.callPrimaryReadOnly { session ->
                ProductOptionQueries.findByTokens(session, optionTokens).map { it.brandCode }
            }
        }

        println(report.render())
        assertThat(report.count(PRODUCT_OPTION_SELECT)).isPositive()
        assertThat(report.count(PRODUCT_SELECT))
            .describedAs(eagerLoadFailureMessage(PRODUCT_SELECT, "DbCatalogProductOption.product"))
            .isZero()
        assertThat(report.count(TAXONOMY_TYPE_SELECT))
            .describedAs(eagerLoadFailureMessage(TAXONOMY_TYPE_SELECT, "DbCatalogProduct.taxonomyType"))
            .isZero()
        assertThat(report.count(VARIATION_MAP_SELECT))
            .describedAs(eagerLoadFailureMessage(VARIATION_MAP_SELECT, "DbCatalogProductOption.variationMap"))
            .isZero()
    }

    private fun createProductWithOptions(): Product {
        val productBuilder = productBuilderProvider.get()
        repeat(OPTION_COUNT) { index ->
            productBuilder.addProductOption(listOf(ProductVariation(name = "Size", value_ = "size-$index")))
        }
        return checkNotNull(brandUser.createProduct(productBuilder.getDraftProduct(brand.token.id)).product)
    }

    private fun eagerLoadFailureMessage(statement: String, association: String): String = """
        |$statement ran although nothing read $association.
        |The association is declared LAZY, but Hibernate loads it eagerly, usually because it carries
        |@NotFound(action = NotFoundAction.IGNORE). Hibernate cannot proxy an association that might point at a
        |missing row, so it fetches the target with every load of the owning entity.
        |
        |In production that is one extra query per product or option load: tens of millions of queries every six
        |hours, mostly from search indexing.
        |
        |Remove @NotFound(IGNORE) instead of changing this test. Check production first that no row points at a
        |missing target.
    """.trimMargin()
}
