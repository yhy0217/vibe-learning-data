package com.faire.core.jobqueue

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.DatabaseType
import com.faire.persistence.MultiTransactorUtil
import com.faire.persistence.PersistenceInternal
import com.faire.persistence.Transactor
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.Rule
import org.junit.Test

@OptIn(PersistenceInternal::class)
@TagProductArea(ProductArea.JOBS)
internal class JobTicketDeleterTaskTest {

    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val clock = TestClock()

    @Test
    fun `doWork succeeds when all databases succeed`() {
        val transactor = mockk<Transactor> {
            every { callPrimary<Int>(any(), any()) } returns 0
        }
        val multiTransactorUtil = mockk<MultiTransactorUtil> {
            every { getAllTransactors() } returns mapOf(DatabaseType.MYSQL to transactor)
        }
        val task = JobTicketDeleterTask(clock, multiTransactorUtil)

        assertThatCode { task.doWork() }.doesNotThrowAnyException()
    }

    @Test
    fun `doWork does not throw and attempts all databases when one fails`() {
        val mysqlTransactor = mockk<Transactor> {
            every { callPrimary<Int>(any(), any()) } returns 0
        }
        val crdbTransactor = mockk<Transactor> {
            every { callPrimary<Any>(any(), any()) } throws RuntimeException("CRDB connection failed")
        }

        val multiTransactorUtil = mockk<MultiTransactorUtil> {
            every { getAllTransactors() } returns mapOf(
                DatabaseType.CRDB to crdbTransactor,
                DatabaseType.MYSQL to mysqlTransactor,
            )
        }
        val task = JobTicketDeleterTask(clock, multiTransactorUtil)

        assertThatCode { task.doWork() }.doesNotThrowAnyException()
        verify(exactly = 1) { crdbTransactor.callPrimary<Any>(any(), any()) }
        verify(exactly = 1) { mysqlTransactor.callPrimary<Int>(any(), any()) }
    }

    @Test
    fun `doWork does not throw when all databases fail`() {
        val mysqlTransactor = mockk<Transactor> {
            every { callPrimary<Any>(any(), any()) } throws RuntimeException("MySQL down")
        }
        val crdbTransactor = mockk<Transactor> {
            every { callPrimary<Any>(any(), any()) } throws RuntimeException("CRDB down")
        }

        val multiTransactorUtil = mockk<MultiTransactorUtil> {
            every { getAllTransactors() } returns mapOf(
                DatabaseType.MYSQL to mysqlTransactor,
                DatabaseType.CRDB to crdbTransactor,
            )
        }
        val task = JobTicketDeleterTask(clock, multiTransactorUtil)

        assertThatCode { task.doWork() }.doesNotThrowAnyException()
        verify(exactly = 1) { mysqlTransactor.callPrimary<Any>(any(), any()) }
        verify(exactly = 1) { crdbTransactor.callPrimary<Any>(any(), any()) }
    }
}
