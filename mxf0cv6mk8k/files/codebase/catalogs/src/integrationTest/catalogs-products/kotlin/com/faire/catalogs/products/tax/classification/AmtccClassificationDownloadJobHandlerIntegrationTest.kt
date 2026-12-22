package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.queries.ProductOptionAvalaraTaxCodeQueries
import com.faire.catalogs.products.tax.classification.jobs.AmtccClassificationDownloadJob
import com.faire.catalogs.products.tax.classification.service.AmtccProcessedFileTracker
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.proto.data.TaxonomyType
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
internal class AmtccClassificationDownloadJobHandlerIntegrationTest {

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
    private lateinit var tracker: AmtccProcessedFileTracker

    @Inject
    private lateinit var handler: AmtccClassificationDownloadJobHandler

    @Test
    fun `Success persists the row and marks the file processed`() {
        val (_, optionToken) = createProductOption("Success product")
        amtccSftpService.stage(
            filename = "ok.csv",
            content = """
                product_option_token,recommended_avatax_code
                ${optionToken.id},PC040100
            """.trimIndent(),
        )

        val run = handler.handle(AmtccClassificationDownloadJob("ok.csv"))

        assertThat(run.state).isEqualTo(RunState.DONE)
        assertThat(tracker.isProcessed("ok.csv")).isTrue()
        val persisted = transactor.callPrimary { session ->
            ProductOptionAvalaraTaxCodeQueries.findByProductOptionTokenOrNull(session, optionToken)
        }
        assertThat(persisted!!.avalaraTaxCode).isEqualTo("PC040100")
    }

    @Test
    fun `Failure does not mark the file processed`() {
        val run = handler.handle(AmtccClassificationDownloadJob("missing.csv"))

        assertThat(run.state).isEqualTo(RunState.RETRY)
        assertThat(tracker.isProcessed("missing.csv")).isFalse()
    }

    @Test
    fun `Skip does not mark the file processed`() {
        amtccSftpService.stage(filename = "empty.csv", content = "")

        val run = handler.handle(AmtccClassificationDownloadJob("empty.csv"))

        assertThat(run.state).isEqualTo(RunState.SKIPPED)
        assertThat(tracker.isProcessed("empty.csv")).isFalse()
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
