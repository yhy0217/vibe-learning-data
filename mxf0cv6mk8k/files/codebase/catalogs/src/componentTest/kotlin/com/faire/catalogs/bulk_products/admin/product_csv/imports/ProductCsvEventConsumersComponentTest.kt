package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.brand.createBrand
import com.faire.brand.createUser
import com.faire.catalogs.bulk_products.ProductCsvErrorMigratingEvent
import com.faire.catalogs.bulk_products.ProductCsvImportJobMigratingEvent
import com.faire.catalogs.bulk_products.ProductCsvImportJobStatusMigratingEvent
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvError
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatus
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductCsvImportJobStatus.ResultType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val STATUS_EVENTS by ServiceEventFixture.eventIdentifier<String, ProductCsvImportJobStatusMigratingEvent>()
private val JOB_EVENTS by ServiceEventFixture.eventIdentifier<String, ProductCsvImportJobMigratingEvent>()
private val ERROR_EVENTS by ServiceEventFixture.eventIdentifier<String, ProductCsvErrorMigratingEvent>()

private const val SUCCESS_COUNT = 4L
private const val FAILURE_COUNT = 1L
private const val ROW_NUMBER = 7L
private const val COLUMN_NUMBER = 3L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCsvEventConsumersComponentTest {
    @MiskTestModule
    private val module = ProductCsvImportHelperTestModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Test
    fun `a status event creates the status with the monolith id and the catalogs brand and user ids`() {
        val brandToken = serviceEventFixture.createBrand().token
        val userToken = serviceEventFixture.createUser().token
        val event = statusEvent(brandToken, userToken)

        serviceEventFixture.createEvent(STATUS_EVENTS, event.id) { event }

        transactor.callPrimaryReadOnly { session ->
            with(checkNotNull(findStatus(session, event.id))) {
                assertThat(token).isEqualTo(event.token)
                assertThat(brandId).isEqualTo(BrandQueries.findIdByToken(session, brandToken))
                assertThat(userId).isEqualTo(UserQueries.findIdByToken(session, userToken))
                assertThat(fileName).isEqualTo(event.fileName)
                assertThat(startedAt?.millis).isEqualTo(event.startedAtMillis)
                assertThat(completedAt).isNull()
                assertThat(resultType).isNull()
                assertThat(successCount).isNull()
                assertThat(failureCount).isNull()
                assertThat(sourceVersion).isEqualTo(event.version)
            }
        }
    }

    @Test
    fun `a newer status event updates the stored status`() {
        val event = statusEvent(serviceEventFixture.createBrand().token, serviceEventFixture.createUser().token)
        serviceEventFixture.createEvent(STATUS_EVENTS, event.id) { event }
        val completedAtMillis = clock.currentDateTime().withMillisOfSecond(0).millis

        serviceEventFixture.updateEvent(STATUS_EVENTS, event.id) { previous ->
            previous.copy(
                completedAtMillis = completedAtMillis,
                resultType = ResultType.SUCCEEDED,
                successCount = SUCCESS_COUNT,
                failureCount = FAILURE_COUNT,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            with(checkNotNull(findStatus(session, event.id))) {
                assertThat(completedAt?.millis).isEqualTo(completedAtMillis)
                assertThat(resultType).isEqualTo(ResultType.SUCCEEDED)
                assertThat(successCount).isEqualTo(SUCCESS_COUNT)
                assertThat(failureCount).isEqualTo(FAILURE_COUNT)
                assertThat(sourceVersion).isEqualTo(event.version + 1)
            }
        }
    }

    @Test
    fun `a status event for a brand catalogs has not replicated fails without writing a status`() {
        val event = statusEvent(Token.generate(), serviceEventFixture.createUser().token)

        assertThatThrownBy { serviceEventFixture.createEvent(STATUS_EVENTS, event.id) { event } }
            .hasStackTraceContaining("must be replicated before product CSV import status")

        transactor.callPrimaryReadOnly { session -> assertThat(findStatus(session, event.id)).isNull() }
    }

    @Test
    fun `a job event links the job to its status and resolves the product id once the product is set`() {
        val brandToken = serviceEventFixture.createBrand().token
        val status = statusEvent(brandToken, serviceEventFixture.createUser().token)
        serviceEventFixture.createEvent(STATUS_EVENTS, status.id) { status }
        val job = jobEvent(status.id)
        serviceEventFixture.createEvent(JOB_EVENTS, job.id) { job }

        transactor.callPrimaryReadOnly { session ->
            with(findJob(session, job.id)) {
                assertThat(token).isEqualTo(job.token)
                assertThat(this.status.id).isEqualTo(Id.of<DbCatalogsProductCsvImportJobStatus>(status.id))
                assertThat(state).isEqualTo(DbCatalogsProductCsvImportJob.State.NOT_STARTED)
                assertThat(productId).isNull()
            }
        }

        val productToken = checkNotNull(productBuilderProvider.get().build(brandToken).token).toToken<PRODUCT>()
        val completedAtMillis = clock.currentDateTime().withMillisOfSecond(0).millis
        serviceEventFixture.updateEvent(JOB_EVENTS, job.id) { previous ->
            previous.copy(state = "COMPLETED", productToken = productToken, completedAtMillis = completedAtMillis)
        }

        transactor.callPrimaryReadOnly { session ->
            with(findJob(session, job.id)) {
                assertThat(state).isEqualTo(DbCatalogsProductCsvImportJob.State.COMPLETED)
                assertThat(completedAt?.millis).isEqualTo(completedAtMillis)
                assertThat(productId).isEqualTo(ProductQueries.findIdByToken(session, productToken))
            }
        }
    }

    @Test
    fun `an older status event than the stored one is ignored`() {
        val event = statusEvent(serviceEventFixture.createBrand().token, serviceEventFixture.createUser().token)
            .copy(version = 5)
        serviceEventFixture.createEvent(STATUS_EVENTS, event.id) { event }

        serviceEventFixture.createEvent(STATUS_EVENTS, event.id) {
            event.copy(version = 4, resultType = ResultType.FAILED)
        }

        transactor.callPrimaryReadOnly { session ->
            with(checkNotNull(findStatus(session, event.id))) {
                assertThat(resultType).isNull()
                assertThat(sourceVersion).isEqualTo(5)
            }
        }
    }

    @Test
    fun `a status event for a user catalogs has not replicated fails without writing a status`() {
        val event = statusEvent(serviceEventFixture.createBrand().token, Token.generate())

        assertThatThrownBy { serviceEventFixture.createEvent(STATUS_EVENTS, event.id) { event } }
            .hasStackTraceContaining("must be replicated before product CSV import status")

        transactor.callPrimaryReadOnly { session -> assertThat(findStatus(session, event.id)).isNull() }
    }

    @Test
    fun `a job event whose status has not been replicated fails without writing a job`() {
        val job = jobEvent(Id.generate<DbCatalogsProductCsvImportJobStatus>().longValue().toString())

        assertThatThrownBy { serviceEventFixture.createEvent(JOB_EVENTS, job.id) { job } }
            .hasStackTraceContaining("must be replicated before its job")

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.get(DbCatalogsProductCsvImportJob::class, Id.of(job.id))).isNull()
        }
    }

    @Test
    fun `a job event whose product has not been replicated fails and keeps the stored job unchanged`() {
        val status = statusEvent(serviceEventFixture.createBrand().token, serviceEventFixture.createUser().token)
        serviceEventFixture.createEvent(STATUS_EVENTS, status.id) { status }
        val job = jobEvent(status.id)
        serviceEventFixture.createEvent(JOB_EVENTS, job.id) { job }

        assertThatThrownBy {
            serviceEventFixture.updateEvent(JOB_EVENTS, job.id) { previous ->
                previous.copy(state = "COMPLETED", productToken = Token.generate())
            }
        }.hasStackTraceContaining("must be replicated before product CSV import job")

        transactor.callPrimaryReadOnly { session ->
            with(findJob(session, job.id)) {
                assertThat(state).isEqualTo(DbCatalogsProductCsvImportJob.State.NOT_STARTED)
                assertThat(productId).isNull()
            }
        }
    }

    @Test
    fun `an error event creates the error under its status and ignores redelivery`() {
        val status = statusEvent(serviceEventFixture.createBrand().token, serviceEventFixture.createUser().token)
        serviceEventFixture.createEvent(STATUS_EVENTS, status.id) { status }
        val error = errorEvent(status.id)

        serviceEventFixture.createEvent(ERROR_EVENTS, error.id) { error }
        serviceEventFixture.createEvent(ERROR_EVENTS, error.id) { error.copy(description = "changed") }

        transactor.callPrimaryReadOnly { session ->
            with(checkNotNull(findError(session, error.id))) {
                assertThat(statusId).isEqualTo(Id.of<DbCatalogsProductCsvImportJobStatus>(status.id))
                assertThat(type).isEqualTo(ProductCsvError.Type.INVALID_CELL_FORMAT)
                assertThat(description).isEqualTo("Price must be a number")
                assertThat(rowNumber).isEqualTo(ROW_NUMBER)
                assertThat(columnNumber).isEqualTo(COLUMN_NUMBER)
                assertThat(cellContents).isEqualTo("ten")
                assertThat(columnHeader).isEqualTo("Price")
            }
        }
    }

    @Test
    fun `an error event whose status has not been replicated fails without writing an error`() {
        val error = errorEvent(Id.generate<DbCatalogsProductCsvImportJobStatus>().longValue().toString())

        assertThatThrownBy { serviceEventFixture.createEvent(ERROR_EVENTS, error.id) { error } }
            .hasStackTraceContaining("must be replicated before its error")

        transactor.callPrimaryReadOnly { session -> assertThat(findError(session, error.id)).isNull() }
    }

    private fun statusEvent(brandToken: Token<BRAND>, userToken: Token<USER>): ProductCsvImportJobStatusMigratingEvent {
        val createdAtMillis = clock.currentDateTime().minusDays(1).withMillisOfSecond(0).millis
        return ProductCsvImportJobStatusMigratingEvent(
            version = 1,
            id = Id.generate<DbCatalogsProductCsvImportJobStatus>().longValue().toString(),
            token = Token.generate(),
            brandToken = brandToken,
            fileName = "products-${Token.generate<BRAND>().id}.csv",
            userToken = userToken,
            startedAtMillis = createdAtMillis,
            completedAtMillis = null,
            resultType = null,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = createdAtMillis,
        )
    }

    private fun jobEvent(statusId: String): ProductCsvImportJobMigratingEvent {
        val createdAtMillis = clock.currentDateTime().minusDays(1).withMillisOfSecond(0).millis
        return ProductCsvImportJobMigratingEvent(
            version = 1,
            id = Id.generate<DbCatalogsProductCsvImportJob>().longValue().toString(),
            token = Token.generate(),
            statusToken = null,
            state = "NOT_STARTED",
            completedAtMillis = null,
            productToken = null,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = createdAtMillis,
            statusId = statusId,
        )
    }

    private fun errorEvent(statusId: String): ProductCsvErrorMigratingEvent {
        val createdAtMillis = clock.currentDateTime().minusDays(1).withMillisOfSecond(0).millis
        return ProductCsvErrorMigratingEvent(
            id = Id.generate<DbCatalogsProductCsvError>().longValue().toString(),
            statusToken = null,
            type = ProductCsvError.Type.INVALID_CELL_FORMAT,
            description = "Price must be a number",
            rowNumber = ROW_NUMBER,
            columnNumber = COLUMN_NUMBER,
            cellContents = "ten",
            columnHeader = "Price",
            createdAtMillis = createdAtMillis,
            updatedAtMillis = createdAtMillis,
            statusId = statusId,
        )
    }

    private fun findStatus(session: ReadSession, id: String): DbCatalogsProductCsvImportJobStatus? =
        session.get(DbCatalogsProductCsvImportJobStatus::class, Id.of(id))

    private fun findJob(session: ReadSession, id: String): DbCatalogsProductCsvImportJob =
        checkNotNull(session.get(DbCatalogsProductCsvImportJob::class, Id.of(id)))

    private fun findError(session: ReadSession, id: String): DbCatalogsProductCsvError? =
        session.get(DbCatalogsProductCsvError::class, Id.of(id))
}
