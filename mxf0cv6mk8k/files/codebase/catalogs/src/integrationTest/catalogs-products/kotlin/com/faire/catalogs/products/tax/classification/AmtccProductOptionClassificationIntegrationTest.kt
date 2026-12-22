package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionRowBuilder
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionTokenFetcher
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.TaxonomyType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

@TagProductArea(ProductArea.TAXES)
@MiskTest(startService = true)
internal class AmtccProductOptionClassificationIntegrationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var taxonomyTypeAvalaraTaxCodeFactory: DbTaxonomyTypeAvalaraTaxCode.Factory

    @Inject
    private lateinit var productOptionAvalaraTaxCodeFactory: DbProductOptionAvalaraTaxCode.Factory

    @Test
    fun `fetchAllProductOptionTokens returns all unmapped risky options`() {
        val riskyToken = createRiskyTaxonomyTypeToken()
        val brand = brandBuilderProvider.get().build()
        val optionTokens = mutableListOf<Token<PRODUCT_OPTION>>()
        repeat(5) { i ->
            val product = productBuilderProvider.get()
                .setName("Amtcc product $i")
                .setTaxonomyType(TaxonomyType(token = riskyToken.id))
                .build(brand.token)
            optionTokens.add(product.options.single().token!!.toToken())
        }

        val fetcher = AmtccProductOptionTokenFetcher(transactor)
        val fetched = fetcher.fetchAllProductOptionTokens()

        assertThat(fetched).containsExactlyInAnyOrderElementsOf(optionTokens)
    }

    @Test
    fun `fetchAllProductOptionTokens excludes options with product_option_avalara_tax_codes row`() {
        val riskyToken = createRiskyTaxonomyTypeToken()
        val brand = brandBuilderProvider.get().build()
        val productA = productBuilderProvider.get()
            .setName("Mapped product")
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .build(brand.token)
        val productB = productBuilderProvider.get()
            .setName("Unmapped product")
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .build(brand.token)

        val mappedToken = productA.options.single().token!!.toToken<PRODUCT_OPTION>()
        val unmappedToken = productB.options.single().token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            productOptionAvalaraTaxCodeFactory.create(
                session = session,
                productOptionToken = mappedToken,
                avalaraTaxCode = "PF050302",
                source = "test",
            )
        }

        val fetcher = AmtccProductOptionTokenFetcher(transactor)
        assertThat(fetcher.fetchAllProductOptionTokens()).containsExactly(unmappedToken)
    }

    @Test
    fun `fetchAllProductOptionTokens includes options with empty avalaraTaxCode row`() {
        val riskyToken = createRiskyTaxonomyTypeToken()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setName("Empty tax code product")
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .build(brand.token)

        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            productOptionAvalaraTaxCodeFactory.create(
                session = session,
                productOptionToken = optionToken,
                avalaraTaxCode = "",
                source = "test",
            )
        }

        val fetcher = AmtccProductOptionTokenFetcher(transactor)
        assertThat(fetcher.fetchAllProductOptionTokens()).containsExactly(optionToken)
    }

    @Test
    fun `fetchAllProductOptionTokens excludes options from inactive brands`() {
        val riskyToken = createRiskyTaxonomyTypeToken()
        val activeBrand = brandBuilderProvider.get().build()
        val inactiveBrand = brandBuilderProvider.get().setActive(false).build()

        val activeProduct = productBuilderProvider.get()
            .setName("Active brand product")
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .build(activeBrand.token)

        productBuilderProvider.get()
            .setName("Inactive brand product")
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .build(inactiveBrand.token)

        val activeOptionToken = activeProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        val fetcher = AmtccProductOptionTokenFetcher(transactor)
        assertThat(fetcher.fetchAllProductOptionTokens()).containsExactly(activeOptionToken)
    }

    @Test
    fun `fetchAllProductOptionTokens excludes products whose taxonomy type is not risky`() {
        val riskyToken = createRiskyTaxonomyTypeToken()
        val nonRiskyTt = serviceEventFixture.createTaxonomyType(
            name = "Amtcc non-risky ${UUID.randomUUID()}",
            groupName = "G",
            deleted = false,
        )
        transactor.callPrimary { session ->
            val dbType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, nonRiskyTt.token)!!
            taxonomyTypeAvalaraTaxCodeFactory.create(
                session = session,
                taxonomyTypeToken = dbType.token,
                avalaraTaxCode = "P0000002",
                isRisky = false,
            )
        }

        val brand = brandBuilderProvider.get().build()
        productBuilderProvider.get()
            .setName("Non-risky taxonomy product")
            .setTaxonomyType(TaxonomyType(token = nonRiskyTt.token.id))
            .build(brand.token)

        val riskyProduct = productBuilderProvider.get()
            .setName("Risky taxonomy product")
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .build(brand.token)
        val riskyOptionToken = riskyProduct.options.single().token!!.toToken<PRODUCT_OPTION>()

        val fetcher = AmtccProductOptionTokenFetcher(transactor)
        assertThat(fetcher.fetchAllProductOptionTokens()).containsExactly(riskyOptionToken)
    }

    @Test
    fun `buildProductOptionRows preserves input token order and maps fields`() {
        val riskyToken = createRiskyTaxonomyTypeToken()
        val brand = brandBuilderProvider.get().build()
        val productA = productBuilderProvider.get()
            .setName("Product A")
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .setDescription("Line1\nLine2\nLine3")
            .setBrandCode("SKU-A")
            .build(brand.token)
        val productB = productBuilderProvider.get()
            .setName("Product B")
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .build(brand.token)

        val tokenA = productA.options.single().token!!.toToken<PRODUCT_OPTION>()
        val tokenB = productB.options.single().token!!.toToken<PRODUCT_OPTION>()
        val tokensInOrder = listOf(tokenB, tokenA)

        val rowBuilder = AmtccProductOptionRowBuilder(transactor)
        val rows = rowBuilder.buildProductOptionRows(tokensInOrder)

        assertThat(rows.map { it.productOptionToken }).containsExactly(tokenB.id, tokenA.id)
        val rowA = rows.single { it.productOptionToken == tokenA.id }
        assertThat(rowA.productDescription).isEqualTo("Line1\nLine2\nLine3")
        assertThat(rowA.productOptionName).isEqualTo("default")
        assertThat(rowA.sku).isEqualTo("SKU-A")
    }

    @Test
    fun `buildProductOptionRows joins variation values for product_option_name`() {
        val riskyToken = createRiskyTaxonomyTypeToken()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setName("Variations product")
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .addProductOption(
                listOf(
                    ProductVariation("Color", "Red"),
                    ProductVariation("Size", "Large"),
                ),
            )
            .build(brand.token)
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val rowBuilder = AmtccProductOptionRowBuilder(transactor)
        val row = rowBuilder.buildProductOptionRows(listOf(optionToken)).single()

        assertThat(row.productOptionName).isEqualTo("Red / Large")
    }

    private fun createRiskyTaxonomyTypeToken(): Token<TAXONOMY_TYPE> {
        val tt = serviceEventFixture.createTaxonomyType(
            name = "Amtcc risky ${UUID.randomUUID()}",
            groupName = "G",
            deleted = false,
        )
        transactor.callPrimary { session ->
            val dbType = TaxonomyTypeQueries.getTypeByTokenOrNull(session, tt.token)!!
            taxonomyTypeAvalaraTaxCodeFactory.create(
                session = session,
                taxonomyTypeToken = dbType.token,
                avalaraTaxCode = "P0000001",
                isRisky = true,
            )
        }
        return tt.token
    }
}
