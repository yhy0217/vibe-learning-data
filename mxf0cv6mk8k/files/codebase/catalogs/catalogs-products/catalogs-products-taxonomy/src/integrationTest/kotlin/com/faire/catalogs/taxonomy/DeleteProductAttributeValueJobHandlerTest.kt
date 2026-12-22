package com.faire.catalogs.taxonomy

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.queries.ProductTaxonomyAttributeQueries
import com.faire.catalogs.test_scenario.CatalogsProductWithAttributesTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.BaseTaxonomyLoader
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class DeleteProductAttributeValueJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsProductWithAttributesTestScenario.Factory

    @Inject
    private lateinit var productTaxonomyAttributeTestUtils: ProductTaxonomyAttributeTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var taxonomyLoader: BaseTaxonomyLoader

    private lateinit var product: Product
    private lateinit var attribute: TaxonomyAttribute
    private lateinit var redAttributeValue: TaxonomyAttributeValue
    private lateinit var greenAttributeValue: TaxonomyAttributeValue
    private lateinit var blueAttributeValue: TaxonomyAttributeValue

    private fun handler(scanSize: Int, chunkSize: Int = 100) =
        DeleteProductAttributeValueJobHandler(
            jobPublisher = jobPublisher,
            transactor = transactor,
            taxonomyLoader = taxonomyLoader,
            scanSize = scanSize,
            chunkSize = chunkSize,
        )

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        product = testScenario.product
        attribute = testScenario.attribute
        redAttributeValue = testScenario.redAttributeValue
        greenAttributeValue = testScenario.greenAttributeValue
        blueAttributeValue = testScenario.blueAttributeValue

        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(
            product,
            listOf(redAttributeValue, greenAttributeValue, blueAttributeValue),
        )

        jobPublisher.runJobs(false)
    }

    @Test
    fun `skips when both attribute and attribute value tokens are null`() {
        val result = handler(scanSize = 2).handle(DeleteProductAttributeValueJob(taxonomyTypeToken = null))

        assertThat(result).isEqualTo(JobRun.skip())
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueByIdsChunkJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueJob>()).isEmpty()
    }

    @Test
    fun `scans one window per run and reschedules with a cursor until the dataset is exhausted`() {
        val ids = colorAttributeValueIds()
        assertThat(ids).hasSize(3)

        val job = DeleteProductAttributeValueJob(
            taxonomyTypeToken = null,
            taxonomyAttributeToken = attribute.token!!.toToken(),
        )

        assertThat(handler(scanSize = 2).handle(job)).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueByIdsChunkJob>())
            .containsExactly(DeleteProductAttributeValueByIdsChunkJob(listOf(ids[0], ids[1])))
        val rescheduled = jobPublisher.takePublishedJobs<DeleteProductAttributeValueJob>()
        assertThat(rescheduled).containsExactly(job.copy(lastId = ids[1]))

        assertThat(handler(scanSize = 2).handle(rescheduled.single())).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueByIdsChunkJob>())
            .containsExactly(DeleteProductAttributeValueByIdsChunkJob(listOf(ids[2])))
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueJob>()).isEmpty()
    }

    @Test
    fun `deletes only rows whose product is of the target taxonomy type`() {
        val redIds = attributeValueRowIds(redAttributeValue)
        assertThat(redIds).hasSize(1)

        val job = DeleteProductAttributeValueJob(
            taxonomyTypeToken = product.taxonomyType!!.token!!.toToken(),
            taxonomyAttributeValueToken = redAttributeValue.token!!.toToken(),
        )

        assertThat(handler(scanSize = 100).handle(job)).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueByIdsChunkJob>())
            .containsExactly(DeleteProductAttributeValueByIdsChunkJob(redIds))
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueJob>()).isEmpty()
    }

    @Test
    fun `publishes multiple chunk jobs when matches exceed the chunk size`() {
        val ids = colorAttributeValueIds()
        assertThat(ids).hasSize(3)

        val job = DeleteProductAttributeValueJob(
            taxonomyTypeToken = null,
            taxonomyAttributeToken = attribute.token!!.toToken(),
        )

        assertThat(handler(scanSize = 100, chunkSize = 2).handle(job)).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueByIdsChunkJob>())
            .containsExactly(
                DeleteProductAttributeValueByIdsChunkJob(listOf(ids[0], ids[1])),
                DeleteProductAttributeValueByIdsChunkJob(listOf(ids[2])),
            )
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueJob>()).isEmpty()
    }

    @Test
    fun `publishes nothing when no scanned product is of the target taxonomy type`() {
        val job = DeleteProductAttributeValueJob(
            taxonomyTypeToken = "tt_doesnotexist".toToken(),
            taxonomyAttributeValueToken = redAttributeValue.token!!.toToken(),
        )

        assertThat(handler(scanSize = 100).handle(job)).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueByIdsChunkJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueJob>()).isEmpty()
    }

    @Test
    fun `reschedules a full window that matches no rows instead of stalling`() {
        val ids = colorAttributeValueIds()
        assertThat(ids).hasSize(3)

        val job = DeleteProductAttributeValueJob(
            taxonomyTypeToken = "tt_doesnotexist".toToken(),
            taxonomyAttributeToken = attribute.token!!.toToken(),
        )

        assertThat(handler(scanSize = 2).handle(job)).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueByIdsChunkJob>()).isEmpty()
        val rescheduled = jobPublisher.takePublishedJobs<DeleteProductAttributeValueJob>()
        assertThat(rescheduled).containsExactly(job.copy(lastId = ids[1]))

        assertThat(handler(scanSize = 2).handle(rescheduled.single())).isEqualTo(JobRun.done())
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueByIdsChunkJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<DeleteProductAttributeValueJob>()).isEmpty()
    }

    private fun colorAttributeValueIds(): List<Id<DbCatalogProductTaxonomyAttributeValue>> =
        scanIds(taxonomyAttributeValueToken = null, taxonomyAttributeToken = attribute.token!!.toToken())

    private fun attributeValueRowIds(
        value: TaxonomyAttributeValue,
    ): List<Id<DbCatalogProductTaxonomyAttributeValue>> =
        scanIds(taxonomyAttributeValueToken = value.token!!.toToken(), taxonomyAttributeToken = null)

    private fun scanIds(
        taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>?,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>?,
    ): List<Id<DbCatalogProductTaxonomyAttributeValue>> {
        return transactor.callPrimaryReadOnly { session ->
            ProductTaxonomyAttributeQueries.findIdsAndProductTokensByAttributeFiltersPaginated(
                session = session,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                lastIdFromPreviousPage = null,
                scanSize = 100,
            ).map { it.id }
        }
    }
}
