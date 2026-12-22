@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.catalogs.product_change_history

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggingFilter
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.catalogs.product_change_history.jobs.RecordProductChangeHistoryLogJob
import com.faire.catalogs.product_change_history.service.ProductChangeHistoryLogHibernateListener
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.inject.ActionScoper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedBy.BRAND
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.ProductFieldChange.ChangeOperation.ADDED
import com.faire.proto.data.ProductFieldChange.ChangeOperation.MODIFIED
import com.faire.proto.data.ProductFieldChange.ChangeOperation.REMOVED
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.Session
import org.joda.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val VETOED_NAME = "vetoed"

private class VetoByTrackedNameFilter : ProductChangeHistoryLoggingFilter {
    override fun shouldLog(session: Session, entity: Any): Boolean {
        return (entity as? DbTestProductChangeHistoryEntity)?.trackedName != VETOED_NAME
    }
}

private object ProductChangeHistoryLogHibernateListenerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(TestProductChangeHistoryEntitiesModule)
        bindSet<ProductChangeHistoryLoggingFilter> {
            toInstance(VetoByTrackedNameFilter())
        }
    }
}

/**
 * Component test for [ProductChangeHistoryLogHibernateListener].
 *
 * This listener reacts directly to real Hibernate post-insert/post-update events (property
 * arrays indexed by [org.hibernate.persister.entity.EntityPersister], dirty-checked old/new
 * state), so every case here needs a real Hibernate session rather than a mocked one. The
 * reflection-based field/annotation resolution the listener delegates to is unit-tested
 * directly in [ProductChangeHistoryFieldMetadataResolverTest].
 *
 * `startService = true` is required, not just conventional: this suite seeds test-only entities
 * whose schema migration (`src/integrationTest/resources/db/migration/.../v00001__...sqm`) is
 * outside the pre-baked CockroachDB snapshot used by `startService = false` tests. Flyway only
 * applies it when `TestMigratorService` actually starts, which needs the Misk service lifecycle
 * running. `TestCatalogsAppModule` mirrors the sibling
 * `InventoryInsightsSignalInputChangeHibernateEventListenerComponentTest`, the existing pattern
 * for Hibernate-listener component tests in this codebase.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
internal class ProductChangeHistoryLogHibernateListenerComponentTest {

    @MiskTestModule
    private val module = ProductChangeHistoryLogHibernateListenerTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productChangeSourceContext: ProductChangeSourceContext

    @Inject
    private lateinit var actionScoper: ActionScoper

    @Inject
    private lateinit var testScenarioFactory: ProductChangeHistoryLogHibernateListenerTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var trackedEntityId: Id<DbTestProductChangeHistoryEntity>

    private lateinit var untrackedEntityId: Id<DbTestProductChangeHistoryEntity>

    private lateinit var nullTrackedEntityId: Id<DbTestProductChangeHistoryEntity>

    private lateinit var embeddedEntityId: Id<DbTestProductChangeHistoryEntity>

    @BeforeEach
    fun `set up`() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        trackedEntityId = testScenario.trackedEntityId
        untrackedEntityId = testScenario.untrackedEntityId
        nullTrackedEntityId = testScenario.nullTrackedEntityId
        embeddedEntityId = testScenario.embeddedEntityId
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `does not publish job on insert when a logging filter vetoes the entity`() {
        transactor.callPrimary { session ->
            session.save(
                DbTestProductChangeHistoryEntity().apply {
                    id = Id.generate()
                    trackedName = VETOED_NAME
                },
            )
        }

        assertThat(jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()).isEmpty()
    }

    @Test
    fun `does not publish job on update when a logging filter vetoes the entity`() {
        transactor.callPrimary { session ->
            val dbEntity = session.load(trackedEntityId)
            dbEntity.trackedName = VETOED_NAME
            session.save(dbEntity)
        }

        assertThat(jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()).isEmpty()
    }

    @Test
    fun `publishes job on update when a logging filter accepts the entity`() {
        transactor.callPrimary { session ->
            val dbEntity = session.load(trackedEntityId)
            dbEntity.trackedName = "accepted"
            session.save(dbEntity)
        }

        assertThat(jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()).hasSize(1)
    }

    @Test
    fun `publishes job for tracked field on insert`() {
        transactor.callPrimary { session ->
            val dbEntity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                trackedName = "Product A"
                trackedDescription = "Description A"
                untrackedField = "Untracked"
            }
            session.save(dbEntity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(2)

        with(jobs.single { it.columnName == "trackedName" }) {
            assertThat(token).isNotNull()
            assertThat(entityName).isEqualTo("test_product_change_history_entity")
            assertThat(columnName).isEqualTo("trackedName")
            assertThat(fieldType).isEqualTo(LIFECYCLE_STATE)
            assertThat(oldValue).isNull()
            assertThat(newValue).isEqualTo("Product A")
            assertThat(changeType).isEqualTo(ADDED)
            assertThat(changedAt).isEqualTo(clock.currentTimeMillis())
        }

        with(jobs.single { it.columnName == "trackedDescription" }) {
            assertThat(token).isNotNull()
            assertThat(entityName).isEqualTo("test_product_change_history_entity")
            assertThat(columnName).isEqualTo("trackedDescription")
            assertThat(fieldType).isEqualTo(WHOLESALE_PRICE)
            assertThat(oldValue).isNull()
            assertThat(newValue).isEqualTo("Description A")
            assertThat(changeType).isEqualTo(ADDED)
            assertThat(changedAt).isEqualTo(clock.currentTimeMillis())
        }
    }

    @Test
    fun `does not publish job for untracked field on insert`() {
        transactor.callPrimary { session ->
            val entity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                untrackedField = "Not tracked"
            }
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).isEmpty()
    }

    @Test
    fun `publishes job for tracked field on update`() {
        transactor.callPrimary { session ->
            val dbEntity = session.load(trackedEntityId)
            dbEntity.trackedName = "Updated Name"
            session.save(dbEntity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)

        with(jobs.single()) {
            assertThat(token).isNotNull()
            assertThat(entityName).isEqualTo("test_product_change_history_entity")
            assertThat(columnName).isEqualTo("trackedName")
            assertThat(fieldType).isEqualTo(LIFECYCLE_STATE)
            assertThat(oldValue).isEqualTo("Original Name")
            assertThat(newValue).isEqualTo("Updated Name")
            assertThat(changeType).isEqualTo(MODIFIED)
            assertThat(changedAt).isEqualTo(clock.currentTimeMillis())
        }
    }

    @Test
    fun `does not publish job for untracked field on update`() {
        transactor.callPrimary { session ->
            val dbEntity = session.load(untrackedEntityId)
            dbEntity.untrackedField = "Updated"
            session.save(dbEntity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).isEmpty()
    }

    @Test
    fun `does not publish job when tracked field is null on insert`() {
        transactor.callPrimary { session ->
            val dbEntity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                trackedName = null
            }
            session.save(dbEntity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).isEmpty()
    }

    @Test
    fun `publishes ADDED when a tracked field changes from null to a value`() {
        transactor.callPrimary { session ->
            val dbEntity = session.load(nullTrackedEntityId)
            dbEntity.trackedName = "New Value"
            session.save(dbEntity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)

        with(jobs.single()) {
            assertThat(token).isNotNull()
            assertThat(columnName).isEqualTo("trackedName")
            assertThat(oldValue).isNull()
            assertThat(newValue).isEqualTo("New Value")
            assertThat(changeType).isEqualTo(ADDED)
        }
    }

    @Test
    fun `publishes REMOVED when a tracked field is cleared to null`() {
        transactor.callPrimary { session ->
            val dbEntity = session.load(trackedEntityId)
            dbEntity.trackedName = null
            session.save(dbEntity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)

        with(jobs.single()) {
            assertThat(columnName).isEqualTo("trackedName")
            assertThat(oldValue).isNotNull()
            assertThat(newValue).isNull()
            assertThat(changeType).isEqualTo(REMOVED)
        }
    }

    @Test
    fun `publishes multiple jobs when multiple tracked fields change`() {
        transactor.callPrimary { session ->
            val dbEntity = session.load(trackedEntityId)
            dbEntity.trackedName = "Updated Name"
            dbEntity.trackedDescription = "Updated Description"
            dbEntity.untrackedField = "Updated Untracked"
            session.save(dbEntity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(2)

        assertThat(jobs.map { it.columnName }).containsExactlyInAnyOrder(
            "trackedName",
            "trackedDescription",
        )
    }

    @Test
    fun `does not publish job when no fields change on update`() {
        transactor.callPrimary { session ->
            val dbEntity = session.load(trackedEntityId)
            session.update(dbEntity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).isEmpty()
    }

    @Test
    fun `captures MDC operation ids in job`() {
        transactor.callPrimary { session ->
            val entity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                trackedName = "Product A"
            }
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)

        assertThat(jobs.single()).extracting("mdcOp", "mdcRop").isNotNull()
    }

    @Test
    fun `Retrieves field types from annotations`() {
        transactor.callPrimary { session ->
            val entity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                trackedName = "Name Value"
                trackedDescription = "Description Value"
            }
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(2)

        val nameJob = jobs.single { it.columnName == "trackedName" }
        assertThat(nameJob.fieldType).isEqualTo(LIFECYCLE_STATE)

        val descriptionJob = jobs.single { it.columnName == "trackedDescription" }
        assertThat(descriptionJob.fieldType).isEqualTo(WHOLESALE_PRICE)
    }

    @Test
    fun `publishes job for tracked embedded field on insert`() {
        transactor.callPrimary { session ->
            val entity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                embeddedData = DbTestEmbeddedData().apply {
                    trackedEmbeddedField = "Embedded Value"
                    anotherTrackedEmbeddedField = "Another Value"
                    untrackedEmbeddedField = "Untracked Value"
                }
            }
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(2)

        with(jobs.single { it.columnName == "trackedEmbeddedField" }) {
            assertThat(token).isNotNull()
            assertThat(entityName).isEqualTo("test_product_change_history_entity")
            assertThat(columnName).isEqualTo("trackedEmbeddedField")
            assertThat(fieldType).isEqualTo(LIFECYCLE_STATE)
            assertThat(oldValue).isNull()
            assertThat(newValue).isEqualTo("Embedded Value")
            assertThat(changeType).isEqualTo(ADDED)
            assertThat(changedAt).isEqualTo(clock.currentTimeMillis())
        }

        with(jobs.single { it.columnName == "anotherTrackedEmbeddedField" }) {
            assertThat(token).isNotNull()
            assertThat(entityName).isEqualTo("test_product_change_history_entity")
            assertThat(columnName).isEqualTo("anotherTrackedEmbeddedField")
            assertThat(fieldType).isEqualTo(WHOLESALE_PRICE)
            assertThat(oldValue).isNull()
            assertThat(newValue).isEqualTo("Another Value")
            assertThat(changeType).isEqualTo(ADDED)
            assertThat(changedAt).isEqualTo(clock.currentTimeMillis())
        }
    }

    @Test
    fun `publishes job for tracked embedded field on update`() {
        transactor.callPrimary { session ->
            val entity = session.load(embeddedEntityId)
            entity.embeddedData?.trackedEmbeddedField = "Updated Value"
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)

        with(jobs.single()) {
            assertThat(token).isNotNull()
            assertThat(entityName).isEqualTo("test_product_change_history_entity")
            assertThat(columnName).isEqualTo("trackedEmbeddedField")
            assertThat(fieldType).isEqualTo(LIFECYCLE_STATE)
            assertThat(oldValue).isEqualTo("Original Value")
            assertThat(newValue).isEqualTo("Updated Value")
            assertThat(changeType).isEqualTo(MODIFIED)
            assertThat(changedAt).isEqualTo(clock.currentTimeMillis())
        }
    }

    @Test
    fun `does not publish job for untracked embedded field`() {
        transactor.callPrimary { session ->
            val entity = session.load(embeddedEntityId)
            entity.embeddedData?.untrackedEmbeddedField = "Updated"
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).isEmpty()
    }

    @Test
    fun `publishes jobs for multiple tracked embedded fields on update`() {
        transactor.callPrimary { session ->
            val entity = session.load(embeddedEntityId)
            entity.embeddedData?.apply {
                trackedEmbeddedField = "Updated"
                anotherTrackedEmbeddedField = "Another Updated"
                untrackedEmbeddedField = "Untracked Updated"
            }
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(2)

        with(jobs.single { it.columnName == "trackedEmbeddedField" }) {
            assertThat(columnName).isEqualTo("trackedEmbeddedField")
            assertThat(changeType).isEqualTo(MODIFIED)
            assertThat(oldValue).isEqualTo("Original Value")
            assertThat(newValue).isEqualTo("Updated")
        }
        with(jobs.single { it.columnName == "anotherTrackedEmbeddedField" }) {
            assertThat(columnName).isEqualTo("anotherTrackedEmbeddedField")
            assertThat(changeType).isEqualTo(MODIFIED)
            assertThat(oldValue).isEqualTo("Another Original")
            assertThat(newValue).isEqualTo("Another Updated")
        }
    }

    @Test
    fun `does not publish job when only unchanged embedded fields exist`() {
        transactor.callPrimary { session ->
            val entity = session.load(embeddedEntityId)
            entity.untrackedField = "Updated Direct"
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).isEmpty()
    }

    @Test
    fun `does not publish job when tracked embedded field is null on insert`() {
        transactor.callPrimary { session ->
            val entity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                embeddedData = DbTestEmbeddedData().apply {
                    trackedEmbeddedField = null
                }
            }
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).isEmpty()
    }

    @Test
    fun `does not track field without Column annotation on entity on insert`() {
        transactor.callPrimary { session ->
            val entity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                trackedName = "Tracked Value"
                annotatedTransientField = "Transient Value"
            }
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().columnName).isEqualTo("trackedName")
    }

    @Test
    fun `does not track field without Column annotation in embedded class on insert`() {
        transactor.callPrimary { session ->
            val entity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                embeddedData = DbTestEmbeddedData().apply {
                    trackedEmbeddedField = "Tracked Value"
                    annotatedButNotColumnField = "Transient Value"
                }
            }
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().columnName).isEqualTo("trackedEmbeddedField")
    }

    @Test
    fun `does not track field without Column annotation on update for entity`() {
        transactor.callPrimary { session ->
            val entity = session.load(trackedEntityId)
            entity.trackedName = "Updated"
            entity.annotatedTransientField = "Updated Transient"
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().columnName).isEqualTo("trackedName")
    }

    @Test
    fun `does not track field without Column annotation on update for embedded class`() {
        transactor.callPrimary { session ->
            val entity = session.load(embeddedEntityId)
            entity.embeddedData?.apply {
                trackedEmbeddedField = "Updated"
                annotatedButNotColumnField = "Updated Transient"
            }
            session.save(entity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().columnName).isEqualTo("trackedEmbeddedField")
    }

    @Test
    fun `populates changeSource from productChangeSourceContext on insert`() {
        actionScoper.with(mapOf()) {
            val changeSource = createChangeSource()

            productChangeSourceContext.withChangeSource(changeSource) {
                transactor.callPrimary { session ->
                    val entity = DbTestProductChangeHistoryEntity().apply {
                        id = Id.generate()
                        trackedName = "Product A"
                    }
                    session.save(entity)
                }
            }

            val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
            assertThat(jobs).hasSize(1)
            assertThat(jobs.single().changeSource).isNotNull()

            with(jobs.single().changeSource!!) {
                assertThat(createdBy).isEqualTo(Product.CreatedBy.BRAND)
                assertThat(createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
                assertThat(createdByUserToken).isNotNull()
                assertThat(createdWithApiPartnerToken).isNotNull()
            }
        }
    }

    @Test
    fun `populates changeSource from productChangeSourceContext on update`() {
        actionScoper.with(mapOf()) {
            val changeSource = createChangeSource()
            productChangeSourceContext.withChangeSource(changeSource) {
                transactor.callPrimary { session ->
                    val entity = session.load(trackedEntityId)
                    entity.trackedName = "Updated Name"
                    session.save(entity)
                }
            }

            val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
            assertThat(jobs).hasSize(1)
            assertThat(jobs.single().changeSource).isNotNull()

            with(jobs.single().changeSource!!) {
                assertThat(createdBy).isEqualTo(Product.CreatedBy.BRAND)
                assertThat(createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
                assertThat(createdByUserToken).isNotNull()
                assertThat(createdWithApiPartnerToken).isNotNull()
            }
        }
    }

    @Test
    fun `uses changeSource recorded before flush when context clears before update flush`() {
        actionScoper.with(mapOf()) {
            val changeSource = createChangeSource()

            transactor.callPrimary { session ->
                val dbEntity = session.load(trackedEntityId)
                productChangeSourceContext.withChangeSource(changeSource) {
                    dbEntity.trackedName = "Updated Name"
                    session.update(dbEntity)
                }
                session.flush()
            }

            val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
            assertThat(jobs).hasSize(1)
            assertThat(jobs.single().changeSource).isNotNull()

            with(jobs.single().changeSource!!) {
                assertThat(createdBy).isEqualTo(Product.CreatedBy.BRAND)
                assertThat(createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
                assertThat(createdByUserToken).isNotNull()
                assertThat(createdWithApiPartnerToken).isNotNull()
            }
        }
    }

    @Test
    fun `changeSource is null when not set in productChangeSourceContext`() {
        actionScoper.with(mapOf()) {
            transactor.callPrimary { session ->
                val entity = DbTestProductChangeHistoryEntity().apply {
                    id = Id.generate()
                    trackedName = "Product A"
                }
                session.save(entity)
            }

            val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
            assertThat(jobs).hasSize(1)
            assertThat(jobs.single().changeSource).isNull()
        }
    }

    @Test
    fun `does not publish product tokens for an entity without product references`() {
        transactor.callPrimary { session ->
            val dbEntity = session.load(trackedEntityId)
            dbEntity.trackedName = "Updated Name"
            session.save(dbEntity)
        }

        with(jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>().single()) {
            assertThat(productToken).isNull()
            assertThat(productOptionToken).isNull()
        }
    }

    @Test
    fun `publishes the product token on insert of an entity with a product reference`() {
        val expectedProductToken = Token.generate<TokenType.PRODUCT>()

        transactor.callPrimary { session ->
            session.save(DbTestProductReferenceEntity(expectedProductToken).apply { trackedField = "Tracked Value" })
        }

        with(jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>().single()) {
            assertThat(productToken).isEqualTo(expectedProductToken)
            assertThat(productOptionToken).isNull()
        }
    }

    @Test
    fun `publishes product, option and location tokens on insert and update of an option-level entity`() {
        val expectedProductToken = Token.generate<TokenType.PRODUCT>()
        val expectedProductOptionToken = Token.generate<TokenType.PRODUCT_OPTION>()
        val expectedInventoryLocationToken = Token.generate<TokenType.INVENTORY_LOCATION>()
        val entityId = transactor.callPrimary { session ->
            session.save(
                DbTestProductAndOptionReferenceEntity(
                    productToken = expectedProductToken,
                    productOptionToken = expectedProductOptionToken,
                    inventoryLocationToken = expectedInventoryLocationToken,
                ).apply { trackedField = "Initial Value" },
            ).id
        }
        assertJobCarriesTokens(expectedProductToken, expectedProductOptionToken, expectedInventoryLocationToken)
        jobPublisher.clearAllJobs()

        transactor.callPrimary { session ->
            val dbEntity = session.load(entityId)
            dbEntity.trackedField = "Tracked Value"
            session.save(dbEntity)
        }

        assertJobCarriesTokens(expectedProductToken, expectedProductOptionToken, expectedInventoryLocationToken)
    }

    private fun assertJobCarriesTokens(
        expectedProductToken: Token<TokenType.PRODUCT>,
        expectedProductOptionToken: Token<TokenType.PRODUCT_OPTION>,
        expectedInventoryLocationToken: Token<TokenType.INVENTORY_LOCATION>,
    ) {
        with(jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>().single()) {
            assertThat(productToken).isEqualTo(expectedProductToken)
            assertThat(productOptionToken).isEqualTo(expectedProductOptionToken)
            assertThat(inventoryLocationToken).isEqualTo(expectedInventoryLocationToken)
        }
    }

    @Test
    fun `a single job is published if the same field is changed multiple times in the same transaction`() {
        var creationTime: Long? = null

        transactor.callPrimary { session ->
            val dbEntity = DbTestProductChangeHistoryEntity().apply {
                id = Id.generate()
                trackedName = "Product A"
            }

            session.save(dbEntity)
            creationTime = clock.currentTimeMillis()

            clock.advance(Duration.millis(1))
            dbEntity.trackedName = "Second name"
            session.update(dbEntity)

            clock.advance(Duration.millis(1))
            dbEntity.trackedName = "Final name"
            session.update(dbEntity)
        }

        val jobs = jobPublisher.publishedJobs<RecordProductChangeHistoryLogJob>()
        assertThat(jobs).hasSize(1)

        with(jobs.single()) {
            assertThat(columnName).isEqualTo("trackedName")

            assertThat(changedAt).isEqualTo(creationTime)
            assertThat(oldValue).isNull()
            assertThat(changeType).isEqualTo(ADDED)

            assertThat(newValue).isEqualTo("Final name")
        }
    }

    private fun createChangeSource(): ProductCreationSource {
        return ProductCreationSource(
            createdBy = BRAND,
            createdByUserToken = Token.generate<TokenType.USER>(),
            createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
            createdWithApiPartnerToken = Token.generate<TokenType.API_PARTNER>(),
        )
    }

    private data class ProductChangeHistoryLogHibernateListenerTestScenario(
        val trackedEntityId: Id<DbTestProductChangeHistoryEntity>,
        val untrackedEntityId: Id<DbTestProductChangeHistoryEntity>,
        val nullTrackedEntityId: Id<DbTestProductChangeHistoryEntity>,
        val embeddedEntityId: Id<DbTestProductChangeHistoryEntity>,
    ) : TestScenario {
        @Singleton
        class Factory @Inject internal constructor(
            private val transactor: Transactor,
        ) : TestScenarioFactory<ProductChangeHistoryLogHibernateListenerTestScenario>() {
            override fun create(): ProductChangeHistoryLogHibernateListenerTestScenario {
                return transactor.callPrimary { session ->
                    val trackedEntity = createEntity(
                        trackedName = "Original Name",
                        trackedDescription = "Original Description",
                        untrackedField = "Original Untracked",
                    )
                    val untrackedEntity = createEntity(untrackedField = "Original")
                    val nullTrackedEntity = createEntity()
                    val embeddedEntity = createEntity(
                        untrackedField = "Direct",
                        embeddedData = DbTestEmbeddedData().apply {
                            trackedEmbeddedField = "Original Value"
                            anotherTrackedEmbeddedField = "Another Original"
                            untrackedEmbeddedField = "Untracked Original"
                        },
                    )

                    listOf(trackedEntity, untrackedEntity, nullTrackedEntity, embeddedEntity).forEach(session::save)

                    ProductChangeHistoryLogHibernateListenerTestScenario(
                        trackedEntityId = trackedEntity.id,
                        untrackedEntityId = untrackedEntity.id,
                        nullTrackedEntityId = nullTrackedEntity.id,
                        embeddedEntityId = embeddedEntity.id,
                    )
                }
            }

            private fun createEntity(
                trackedName: String? = null,
                trackedDescription: String? = null,
                untrackedField: String? = null,
                embeddedData: DbTestEmbeddedData? = null,
            ): DbTestProductChangeHistoryEntity {
                return DbTestProductChangeHistoryEntity().apply {
                    id = Id.generate()
                    this.trackedName = trackedName
                    this.trackedDescription = trackedDescription
                    this.untrackedField = untrackedField
                    this.embeddedData = embeddedData
                }
            }
        }
    }
}
