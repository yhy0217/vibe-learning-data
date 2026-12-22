package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.queries.ProductOptionAvalaraTaxCodeQueries
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationDownloadService
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationResultPersister
import com.faire.catalogs.products.tax.classification.service.ProductOptionValidationOutcome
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
import com.faire.proto.data.TaxonomyType
import com.faire.vendor.amtcc.AmtccDownloadResult
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

@TagProductArea(ProductArea.TAXES)
@MiskTest(startService = true)
internal class AmtccClassificationDownloadServiceIntegrationTest {

    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(FakeAmtccSftpModule)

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
    private lateinit var amtccSftpService: FakeAmtccSftpService

    @Inject
    private lateinit var persister: AmtccClassificationResultPersister

    @Inject
    private lateinit var service: AmtccClassificationDownloadService

    @Test
    fun `inserts a tax code row for an option that has none`() {
        val (_, optionToken) = createProductOption("New option product")
        amtccSftpService.stage(
            filename = "file.csv",
            content = """
                product_option_token,recommended_avatax_code
                ${optionToken.id},PC040100
            """.trimIndent(),
        )

        val result = service.processFile("file.csv")

        assertThat(result).isInstanceOf(AmtccDownloadResult.Success::class.java)
        val persisted = transactor.callPrimary { session ->
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, optionToken)
        }
        assertThat(persisted).isNotNull()
        assertThat(persisted!!.avalaraTaxCode).isEqualTo("PC040100")
    }

    @Test
    fun `updates the existing tax code row for an option that already has one`() {
        val (_, optionToken) = createProductOption("Existing option product")
        transactor.callPrimary { session ->
            persister.persistProductOptionResults(
                validResults = listOf(
                    ProductOptionValidationOutcome.Valid(
                        productOptionToken = optionToken,
                        avalaraTaxCode = "PC000001",
                    ),
                ),
                batchId = "seed",
            )
        }
        amtccSftpService.stage(
            filename = "file.csv",
            content = """
                product_option_token,recommended_avatax_code
                ${optionToken.id},PC040200
            """.trimIndent(),
        )

        service.processFile("file.csv")

        val persisted = transactor.callPrimary { session ->
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, optionToken)
        }
        assertThat(persisted!!.avalaraTaxCode).isEqualTo("PC040200")
    }

    @Test
    fun `skips rows for unknown product option tokens`() {
        val unknownToken = "po_${UUID.randomUUID().toString().replace("-", "").take(29)}"
        amtccSftpService.stage(
            filename = "file.csv",
            content = """
                product_option_token,recommended_avatax_code
                $unknownToken,PC040100
            """.trimIndent(),
        )

        service.processFile("file.csv")

        val persisted = transactor.callPrimary { session ->
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(
                session,
                unknownToken.toToken(),
            )
        }
        assertThat(persisted).isNull()
    }

    @Test
    fun `propagates download Failure without touching the database`() {
        val (_, optionToken) = createProductOption("Untouched product")

        val result = service.processFile("never-staged.csv")

        assertThat(result).isInstanceOf(AmtccDownloadResult.Failure::class.java)
        val persisted = transactor.callPrimary { session ->
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, optionToken)
        }
        assertThat(persisted).isNull()
    }

    private fun createProductOption(name: String): Pair<Token<TAXONOMY_TYPE>, Token<PRODUCT_OPTION>> {
        val riskyToken = createRiskyTaxonomyTypeToken()
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setName(name)
            .setTaxonomyType(TaxonomyType(token = riskyToken.id))
            .build(brand.token)
        return riskyToken to product.options.single().token!!.toToken()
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
