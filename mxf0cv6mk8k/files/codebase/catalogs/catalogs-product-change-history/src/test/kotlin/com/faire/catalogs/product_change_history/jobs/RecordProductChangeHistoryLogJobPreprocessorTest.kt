package com.faire.catalogs.product_change_history.jobs

import com.faire.catalogs.product_change_history.jobs.metrics.JobPreprocessingCounterMetric
import com.faire.catalogs.proto.ProductCreationSource
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.toToken
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.proto.data.ProductFieldChange
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Duration

@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@ExtendWith(TestMetricsExtension::class)
internal class RecordProductChangeHistoryLogJobPreprocessorTest {
    private val preprocessor = RecordProductChangeHistoryLogJobPreprocessor()

    @Test
    fun `single job passes through unchanged`() {
        val job = createJob(
            token = "pche_token1",
            entityName = "products",
            entityId = Id.of(100L),
            columnName = "name",
            oldValue = "Old Name",
            newValue = "New Name",
            changedAt = 1000L,
            changeType = ProductFieldChange.ChangeOperation.MODIFIED,
        )

        val result = preprocessor.prepublish(listOf(job))

        assertThat(result).containsExactly(job)
    }

    @Test
    fun `merges multiple jobs for same field with oldValue from first and newValue from last`() {
        val jobs = listOf(
            createJob(
                token = "pche_token1",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Original Name",
                newValue = "First Update",
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            createJob(
                token = "pche_token2",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "First Update",
                newValue = "Second Update",
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            createJob(
                token = "pche_token3",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Second Update",
                newValue = "Final Name",
                changedAt = 3000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(1)
        val mergedJob = result.first().job
        assertThat(mergedJob.token.toString()).isEqualTo("pche_token1") // Token from first job
        assertThat(mergedJob.oldValue).isEqualTo("Original Name") // Old value from first job
        assertThat(mergedJob.newValue).isEqualTo("Final Name") // New value from last job
        assertThat(mergedJob.changedAt).isEqualTo(1000L) // Timestamp from first job
        assertThat(mergedJob.changeType).isEqualTo(ProductFieldChange.ChangeOperation.MODIFIED)
    }

    @Test
    fun `derives changeType from the merged oldValue and newValue`() {
        val jobs = listOf(
            createJob(
                token = "pche_token2",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = null,
                newValue = "Added Value",
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.ADDED,
            ),
            createJob(
                token = "pche_token1",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Some Value",
                newValue = "Modified Value",
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(1)
        val mergedJob = result.first().job
        assertThat(mergedJob.changeType).isEqualTo(ProductFieldChange.ChangeOperation.ADDED)
    }

    @Test
    fun `recomputes changeType to MODIFIED when a clear is followed by a set`() {
        val jobs = listOf(
            createJob(
                token = "pche_token1",
                entityName = "product_options",
                entityId = Id.of(100L),
                columnName = "backorderedUntilDate",
                oldValue = "2026-11-01T00:00:00.000Z",
                newValue = null,
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.REMOVED,
            ),
            createJob(
                token = "pche_token2",
                entityName = "product_options",
                entityId = Id.of(100L),
                columnName = "backorderedUntilDate",
                oldValue = null,
                newValue = "2026-12-24T00:00:00.000Z",
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.ADDED,
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(1)
        with(result.first().job) {
            assertThat(oldValue).isEqualTo("2026-11-01T00:00:00.000Z")
            assertThat(newValue).isEqualTo("2026-12-24T00:00:00.000Z")
            assertThat(changeType).isEqualTo(ProductFieldChange.ChangeOperation.MODIFIED)
        }
    }

    @Test
    fun `recomputes changeType to REMOVED when a set is followed by a clear`() {
        val jobs = listOf(
            createJob(
                token = "pche_token1",
                entityName = "product_options",
                entityId = Id.of(100L),
                columnName = "backorderedUntilDate",
                oldValue = "2026-11-01T00:00:00.000Z",
                newValue = "2026-12-24T00:00:00.000Z",
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            createJob(
                token = "pche_token2",
                entityName = "product_options",
                entityId = Id.of(100L),
                columnName = "backorderedUntilDate",
                oldValue = "2026-12-24T00:00:00.000Z",
                newValue = null,
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.REMOVED,
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(1)
        with(result.first().job) {
            assertThat(oldValue).isEqualTo("2026-11-01T00:00:00.000Z")
            assertThat(newValue).isNull()
            assertThat(changeType).isEqualTo(ProductFieldChange.ChangeOperation.REMOVED)
        }
    }

    @Test
    fun `drops the merged job when a field is added and cleared in the same transaction`() {
        val jobs = listOf(
            createJob(
                token = "pche_token1",
                entityName = "product_options",
                entityId = Id.of(100L),
                columnName = "backorderedUntilDate",
                oldValue = null,
                newValue = "2026-11-01T00:00:00.000Z",
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.ADDED,
            ),
            createJob(
                token = "pche_token2",
                entityName = "product_options",
                entityId = Id.of(100L),
                columnName = "backorderedUntilDate",
                oldValue = "2026-11-01T00:00:00.000Z",
                newValue = null,
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.REMOVED,
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).isEmpty()
    }

    @Test
    fun `does not merge jobs for different fields`() {
        val jobs = listOf(
            createJob(
                token = "pche_token1",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Old Name",
                newValue = "New Name",
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            createJob(
                token = "pche_token2",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "description",
                oldValue = "Old Description",
                newValue = "New Description",
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(2)
        assertThat(result.map { it.job.columnName }).containsExactlyInAnyOrder("name", "description")
    }

    @Test
    fun `does not merge jobs for different entities`() {
        val jobs = listOf(
            createJob(
                token = "pche_token1",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Old Name 1",
                newValue = "New Name 1",
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            createJob(
                token = "pche_token2",
                entityName = "products",
                entityId = Id.of(200L),
                columnName = "name",
                oldValue = "Old Name 2",
                newValue = "New Name 2",
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(2)
        assertThat(result.map { it.job.entityId.toString() }).containsExactlyInAnyOrder("100", "200")
    }

    @Test
    fun `does not merge jobs for different entity tables`() {
        val jobs = listOf(
            createJob(
                token = "pche_token1",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Old Product Name",
                newValue = "New Product Name",
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            createJob(
                token = "pche_token2",
                entityName = "product_options",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Old Option Name",
                newValue = "New Option Name",
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(2)
        assertThat(result.map { it.job.entityName }).containsExactlyInAnyOrder("products", "product_options")
    }

    @Test
    fun `preserves other fields from earlies job when merging`() {
        val jobs = listOf(
            createJob(
                token = "pche_token1",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                fieldType = ProductFieldChange.FieldType.WHOLESALE_PRICE,
                oldValue = "Old Name",
                newValue = "Mid Name",
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
                mdcOp = "op1",
                mdcRop = "rop1",
            ),
            createJob(
                token = "pche_token2",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                fieldType = ProductFieldChange.FieldType.WHOLESALE_PRICE,
                oldValue = "Mid Name",
                newValue = "New Name",
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
                mdcOp = "op2",
                mdcRop = "rop2",
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(1)
        val mergedJob = result.first().job

        assertThat(mergedJob.token.toString()).isEqualTo("pche_token1")
        assertThat(mergedJob.oldValue).isEqualTo("Old Name")
        assertThat(mergedJob.changedAt).isEqualTo(1000L)
        assertThat(mergedJob.fieldType).isEqualTo(ProductFieldChange.FieldType.WHOLESALE_PRICE)
        assertThat(mergedJob.mdcOp).isEqualTo("op1")
        assertThat(mergedJob.mdcRop).isEqualTo("rop1")

        // from last job
        assertThat(mergedJob.newValue).isEqualTo("New Name")
    }

    @Test
    fun `uses max delay from grouped jobs`() {
        val jobs = listOf(
            createJob(
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                delay = Duration.ZERO,
            ),
            createJob(
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                delay = Duration.ofSeconds(1),
            ),
            createJob(
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                delay = Duration.ofSeconds(5),
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(1)
        assertThat(result.single().delay).isEqualTo(Duration.ofSeconds(5))
    }

    @Test
    fun `handles empty job list`() {
        val result = preprocessor.prepublish(listOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `handles complex scenario with multiple entities and fields`() {
        val jobs = listOf(
            // Product 100, field name - should merge 3 jobs
            createJob(
                token = "pche_token1",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Name v1",
                newValue = "Name v2",
                changedAt = 1000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            createJob(
                token = "pche_token2",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Name v2",
                newValue = "Name v3",
                changedAt = 2000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            createJob(
                token = "pche_token3",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "name",
                oldValue = "Name v3",
                newValue = "Name v4",
                changedAt = 3000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            // Product 100, field description - standalone
            createJob(
                token = "pche_token4",
                entityName = "products",
                entityId = Id.of(100L),
                columnName = "description",
                oldValue = "Old Desc",
                newValue = "New Desc",
                changedAt = 4000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
            // Product 200, field name - should merge 2 jobs
            createJob(
                token = "pche_token5",
                entityName = "products",
                entityId = Id.of(200L),
                columnName = "name",
                oldValue = null,
                newValue = "Name 200 v1",
                changedAt = 5000L,
                changeType = ProductFieldChange.ChangeOperation.ADDED,
            ),
            createJob(
                token = "pche_token6",
                entityName = "products",
                entityId = Id.of(200L),
                columnName = "name",
                oldValue = "Name 200 v1",
                newValue = "Name 200 v2",
                changedAt = 6000L,
                changeType = ProductFieldChange.ChangeOperation.MODIFIED,
            ),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(3)

        val product100Name = result.firstOrNull { it.job.entityId.toString() == "100" && it.job.columnName == "name" }?.job
        assertThat(product100Name).isNotNull()
        assertThat(product100Name!!.oldValue).isEqualTo("Name v1")
        assertThat(product100Name.newValue).isEqualTo("Name v4")
        assertThat(product100Name.token.toString()).isEqualTo("pche_token1")

        val product100Description = result.firstOrNull {
            it.job.entityId.toString() == "100" && it.job.columnName == "description"
        }?.job
        assertThat(product100Description).isNotNull()
        assertThat(product100Description!!.token.toString()).isEqualTo("pche_token4")

        val product200Name = result.firstOrNull { it.job.entityId.toString() == "200" && it.job.columnName == "name" }?.job
        assertThat(product200Name).isNotNull()
        assertThat(product200Name!!.oldValue).isNull()
        assertThat(product200Name.newValue).isEqualTo("Name 200 v2")
        assertThat(product200Name.changeType).isEqualTo(ProductFieldChange.ChangeOperation.ADDED)
        assertThat(product200Name.token.toString()).isEqualTo("pche_token5")
    }

    @Test
    fun `records metric with correct input and output counts when no merging occurs`() {
        val jobs = listOf(
            createJob(entityName = "products", entityId = Id.of(100L), columnName = "name"),
            createJob(entityName = "products", entityId = Id.of(200L), columnName = "name"),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(2)

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.INPUT,
            )
            .hasCountOf(2)

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.OUTPUT,
            )
            .hasCountOf(2)
    }

    @Test
    fun `records metric with correct input and output counts when merging occurs`() {
        val jobs = listOf(
            createJob(entityName = "products", entityId = Id.of(100L), columnName = "name"),
            createJob(entityName = "products", entityId = Id.of(100L), columnName = "name"),
            createJob(entityName = "products", entityId = Id.of(100L), columnName = "name"),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(1)

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.INPUT,
            )
            .hasCountOf(3)

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.OUTPUT,
            )
            .hasCountOf(1)
    }

    @Test
    fun `records metric with correct counts for empty job list`() {
        val result = preprocessor.prepublish(listOf())

        assertThat(result).isEmpty()

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.INPUT,
            )
            .hasCountOf(0)

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.OUTPUT,
            )
            .hasCountOf(0)
    }

    @Test
    fun `records metric for single job`() {
        val job = createJob(entityName = "products", entityId = Id.of(100L), columnName = "name")

        val result = preprocessor.prepublish(listOf(job))

        assertThat(result).hasSize(1)

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.INPUT,
            )
            .hasCountOf(1)

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.OUTPUT,
            )
            .hasCountOf(1)
    }

    @Test
    fun `records metric showing merge efficiency in complex scenario`() {
        val jobs = listOf(
            createJob(entityName = "products", entityId = Id.of(100L), columnName = "name"),
            createJob(entityName = "products", entityId = Id.of(100L), columnName = "name"),

            createJob(entityName = "products", entityId = Id.of(200L), columnName = "name"),
            createJob(entityName = "products", entityId = Id.of(200L), columnName = "name"),

            createJob(entityName = "products", entityId = Id.of(100L), columnName = "description"),
            createJob(entityName = "products", entityId = Id.of(100L), columnName = "description"),
        )

        val result = preprocessor.prepublish(jobs)

        assertThat(result).hasSize(3)

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.INPUT,
            )
            .hasCountOf(6)

        assertThatMetric(JobPreprocessingCounterMetric)
            .withLabels(
                JobPreprocessingCounterMetric.Labels.PROCESSING_STAGE withValue JobPreprocessingCounterMetric.ProcessingStage.OUTPUT,
            )
            .hasCountOf(3)
    }

    private fun createJob(
        token: String = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>().id,
        entityName: String = "products",
        entityId: Id<out DbEntity> = Id.of(100L),
        columnName: String = "name",
        oldValue: Any? = "Old Value",
        newValue: Any? = "New Value",
        changedAt: Long = 1000L,
        changeType: ProductFieldChange.ChangeOperation = ProductFieldChange.ChangeOperation.MODIFIED,
        fieldType: ProductFieldChange.FieldType = ProductFieldChange.FieldType.WHOLESALE_PRICE,
        changeSource: ProductCreationSource? = null,
        mdcOp: String? = null,
        mdcRop: String? = null,
        delay: Duration = Duration.ZERO,
    ): JobWithDelay<RecordProductChangeHistoryLogJob> {
        return JobWithDelay(
            job = RecordProductChangeHistoryLogJob(
                token = token.toToken(),
                entityName = entityName,
                entityId = entityId,
                columnName = columnName,
                fieldType = fieldType,
                oldValue = oldValue,
                newValue = newValue,
                changedAt = changedAt,
                changeType = changeType,
                changeSource = changeSource,
                mdcOp = mdcOp,
                mdcRop = mdcRop,
            ),
            delay = delay,
        )
    }
}
