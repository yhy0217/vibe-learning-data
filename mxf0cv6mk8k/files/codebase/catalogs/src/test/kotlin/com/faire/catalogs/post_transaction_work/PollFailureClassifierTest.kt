package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.PollFailure.Reason
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.sql.SQLException
import java.sql.SQLTransientConnectionException

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PollFailureClassifierTest {
    @Test
    fun `a shutdown interrupt is INTERRUPTED, not an infrastructure failure`() {
        assertThat(PollFailureClassifier.classify(InterruptedException())).isEqualTo(Reason.INTERRUPTED)
    }

    @Test
    fun `an interrupt wrapped deeper in the cause chain is still INTERRUPTED`() {
        assertThat(PollFailureClassifier.classify(RuntimeException(InterruptedException())))
            .isEqualTo(Reason.INTERRUPTED)
    }

    @Test
    fun `a CRDB serialization failure is CONTENTION`() {
        val serializationFailure = RuntimeException(SQLException("restart transaction", "40001"))
        assertThat(PollFailureClassifier.classify(serializationFailure)).isEqualTo(Reason.CONTENTION)
    }

    @Test
    fun `a serialization failure wrapped several layers deep is still CONTENTION`() {
        val deeplyNested =
            RuntimeException(IllegalStateException(RuntimeException(SQLException("restart transaction", "40001"))))
        assertThat(PollFailureClassifier.classify(deeplyNested)).isEqualTo(Reason.CONTENTION)
    }

    @Test
    fun `a transient connection failure is INFRASTRUCTURE`() {
        assertThat(PollFailureClassifier.classify(SQLTransientConnectionException("pool acquire timeout")))
            .isEqualTo(Reason.INFRASTRUCTURE)
    }

    @Test
    fun `a programming error in the lease path is BUG`() {
        assertThat(PollFailureClassifier.classify(NullPointerException("null claim"))).isEqualTo(Reason.BUG)
    }

    @Test
    fun `an unrecognized failure falls back to OTHER`() {
        assertThat(PollFailureClassifier.classify(Exception("something odd"))).isEqualTo(Reason.OTHER)
    }
}
