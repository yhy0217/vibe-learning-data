package com.faire.catalogs.tax

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.persistence.tax.queries.ProductClassificationQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val RISKY_TAXONOMY_NAME = "ProductClassificationQueries IT Risky Taxonomy"
private const val NON_RISKY_TAXONOMY_NAME = "ProductClassificationQueries IT Non Risky Taxonomy"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXES)
internal class ProductClassificationQueriesIntegrationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyTypeAvalaraTaxCodeFactory: DbTaxonomyTypeAvalaraTaxCode.Factory

    @Inject
    private lateinit var productOptionAvalaraTaxCodeFactory: DbProductOptionAvalaraTaxCode.Factory

    private val brand: BrandEvent by lazy { brandBuilderProvider.get().build() }

    @Test
    fun `findUnmappedProductOptionTokensInRiskyTaxonomies includes option without mapping when taxonomy is risky`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(
            name = RISKY_TAXONOMY_NAME,
            groupName = "Test Group",
            deleted = false,
        )

        transactor.callPrimary { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, taxonomyType.token)!!
            taxonomyTypeAvalaraTaxCodeFactory.create(
                session = session,
                taxonomyTypeToken = dbTaxonomyType.token,
                avalaraTaxCode = "P0000000",
                isRisky = true,
            )
        }

        val product = productBuilderProvider.get()
            .setTaxonomyType(RISKY_TAXONOMY_NAME)
            .build(brand)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductClassificationQueries.findRiskyTaxonomyTypeTokens(session))
                .contains(taxonomyType.token)

            val unmapped = ProductClassificationQueries.findUnmappedProductOptionTokensInRiskyTaxonomies(
                session = session,
                maxResults = 500,
                afterProductOptionToken = null,
            )
            assertThat(unmapped).contains(optionToken)

            assertThat(ProductClassificationQueries.countUnmappedProductOptionsInRiskyTaxonomies(session))
                .isGreaterThanOrEqualTo(1L)
        }

        transactor.callPrimary { session ->
            productOptionAvalaraTaxCodeFactory.create(
                session = session,
                productOptionToken = optionToken,
                avalaraTaxCode = "P0000000",
                source = "test",
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val unmappedAfter = ProductClassificationQueries.findUnmappedProductOptionTokensInRiskyTaxonomies(
                session = session,
                maxResults = 500,
                afterProductOptionToken = null,
            )
            assertThat(unmappedAfter).doesNotContain(optionToken)
        }
    }

    @Test
    fun `findUnmappedProductOptionTokensInRiskyTaxonomies excludes option when taxonomy avalara row is not risky`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(
            name = NON_RISKY_TAXONOMY_NAME,
            groupName = "Test Group",
            deleted = false,
        )

        transactor.callPrimary { session ->
            val dbTaxonomyType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, taxonomyType.token)!!
            taxonomyTypeAvalaraTaxCodeFactory.create(
                session = session,
                taxonomyTypeToken = dbTaxonomyType.token,
                avalaraTaxCode = "P0000001",
                isRisky = false,
            )
        }

        val product = productBuilderProvider.get()
            .setTaxonomyType(NON_RISKY_TAXONOMY_NAME)
            .build(brand)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimaryReadOnly { session ->
            val unmapped = ProductClassificationQueries.findUnmappedProductOptionTokensInRiskyTaxonomies(
                session = session,
                maxResults = 500,
                afterProductOptionToken = null,
            )
            assertThat(unmapped).doesNotContain(optionToken)
        }
    }
}
