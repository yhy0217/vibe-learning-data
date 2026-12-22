package com.faire.catalogs.taxonomy

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValue
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test_scenario.CatalogsProductWithAttributesTestScenario
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class DeleteProductAttributeValueByIdsChunkJobHandlerTest {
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
    private lateinit var handler: DeleteProductAttributeValueByIdsChunkJobHandler

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var redAttributeValue: TaxonomyAttributeValue
    private lateinit var fruityAttributeValue: TaxonomyAttributeValue

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        product = testScenario.product
        redAttributeValue = testScenario.redAttributeValue
        fruityAttributeValue = testScenario.fruityAttributeValue

        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(
            product,
            listOf(redAttributeValue, fruityAttributeValue),
        )
    }

    @Test
    fun `marks the matching attribute values as deleted`() {
        val ids = attributeValueIds()
        assertThat(ids).hasSize(2)

        handler.handle(DeleteProductAttributeValueByIdsChunkJob(ids))

        transactor.callPrimaryReadOnly { session ->
            assertThat(deletedFlagsById(session, ids).values).containsOnly(true)
        }
    }

    @Test
    fun `does not re-update attribute values that are already deleted`() {
        val ids = attributeValueIds()

        // Delete them once.
        handler.handle(DeleteProductAttributeValueByIdsChunkJob(ids))

        val versionsAfterFirstDelete = transactor.callPrimaryReadOnly { session ->
            versionsById(session, ids)
        }

        // Running again over already-deleted rows should be a no-op: the rows must not be
        // re-fetched-and-updated, so their @Version must not change.
        handler.handle(DeleteProductAttributeValueByIdsChunkJob(ids))

        transactor.callPrimaryReadOnly { session ->
            assertThat(deletedFlagsById(session, ids).values).containsOnly(true)
            assertThat(versionsById(session, ids)).isEqualTo(versionsAfterFirstDelete)
        }
    }

    @Test
    fun `only deletes the undeleted rows in a mixed chunk`() {
        val ids = attributeValueIds()
        val alreadyDeletedId = ids.first()
        val undeletedId = ids.last()

        handler.handle(DeleteProductAttributeValueByIdsChunkJob(listOf(alreadyDeletedId)))
        val alreadyDeletedVersion = transactor.callPrimaryReadOnly { session ->
            versionsById(session, listOf(alreadyDeletedId)).getValue(alreadyDeletedId)
        }

        handler.handle(DeleteProductAttributeValueByIdsChunkJob(ids))

        transactor.callPrimaryReadOnly { session ->
            assertThat(deletedFlagsById(session, ids).values).containsOnly(true)
            // The previously-deleted row was skipped (version unchanged); the other row was deleted.
            assertThat(versionsById(session, listOf(alreadyDeletedId)).getValue(alreadyDeletedId))
                .isEqualTo(alreadyDeletedVersion)
            assertThat(deletedFlagsById(session, listOf(undeletedId)).getValue(undeletedId)).isTrue()
        }
    }

    private fun attributeValueIds(): List<Id<DbCatalogProductTaxonomyAttributeValue>> {
        return transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, product.token!!.toToken())
                .getTaxonomyAttributeValues(includeDeleted = true)
                .map { it.id }
        }
    }

    private fun rowsById(
        session: ReadSession,
        ids: List<Id<DbCatalogProductTaxonomyAttributeValue>>,
    ): List<DbCatalogProductTaxonomyAttributeValue> {
        return ProductQueries.findByToken(session, product.token!!.toToken())
            .getTaxonomyAttributeValues(includeDeleted = true)
            .filter { it.id in ids }
    }

    private fun deletedFlagsById(
        session: ReadSession,
        ids: List<Id<DbCatalogProductTaxonomyAttributeValue>>,
    ): Map<Id<DbCatalogProductTaxonomyAttributeValue>, Boolean> {
        return rowsById(session, ids).associate { it.id to it.deleted }
    }

    private fun versionsById(
        session: ReadSession,
        ids: List<Id<DbCatalogProductTaxonomyAttributeValue>>,
    ): Map<Id<DbCatalogProductTaxonomyAttributeValue>, Long> {
        return rowsById(session, ids).associate { it.id to it.version }
    }
}
