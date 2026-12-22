package com.faire.core.jobqueue

import com.faire.api.isIllegalArgumentException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.JOBS)
internal class JobRunTest {

    @Test
    fun `require positive duration`() {
        val bad = Duration.ofSeconds(-1)

        assertThatThrownBy { JobRun.tryLater(duration = bad) }.isIllegalArgumentException()
        assertThatThrownBy { JobRun.tryLater(duration = bad, cause = Exception("intentional")) }.isIllegalArgumentException()
        assertThatThrownBy { JobRun.tryLater(duration = bad, message = "message") }.isIllegalArgumentException()
    }

    @Test
    fun `test skip constructs correctly`() {
        val run = JobRun.skip("message")
        assertThat(run.message).isEqualTo("message")
        assertThat(run.cause).isNull()
        assertThat(run.failed).isFalse()
        assertThat(run.minRetryDelaySeconds).isNull()
        assertThat(run.final).isTrue()
        assertThat(run.retry).isFalse()
        assertThat(run.state).isEqualTo(RunState.SKIPPED)
        assertThat(run.succeeded).isTrue()
    }

    @Test
    fun `test done constructs correctly`() {
        val run = JobRun.done("message")
        assertThat(run.message).isEqualTo("message")
        assertThat(run.cause).isNull()
        assertThat(run.failed).isFalse()
        assertThat(run.minRetryDelaySeconds).isNull()
        assertThat(run.final).isTrue()
        assertThat(run.retry).isFalse()
        assertThat(run.state).isEqualTo(RunState.DONE)
        assertThat(run.succeeded).isTrue()
    }

    @Test
    fun `test try later constructs correctly`() {
        assertThat(JobRun.tryLater().minRetryDelaySeconds).isEqualTo(0)

        val futureDelay = JobRun.tryLater(duration = Duration.ofSeconds(1))
        assertThat(futureDelay.minRetryDelaySeconds).isEqualTo(1)
        assertThat(futureDelay.cause).isNull()
        assertThat(futureDelay.failed).isFalse()
        assertThat(futureDelay.final).isFalse()
        assertThat(futureDelay.retry).isTrue()
        assertThat(futureDelay.state).isEqualTo(RunState.NOT_READY)
        assertThat(futureDelay.succeeded).isTrue()
    }

    @Test
    fun `test noarg retry`() {
        val run = JobRun.retry()

        assertThat(run.cause).isNull()
        assertThat(run.failed).isTrue()
        assertThat(run.minRetryDelaySeconds).isNull()
        assertThat(run.final).isFalse()
        assertThat(run.retry).isTrue()
        assertThat(run.state).isEqualTo(RunState.RETRY)
        assertThat(run.succeeded).isFalse()
        assertThat(run.message).isNotNull()
    }

    @Test
    fun `test retry with cause`() {
        val exception = Exception("ex")
        val run = JobRun.retry(exception)

        assertThat(run.cause).isEqualTo(exception)
        assertThat(run.failed).isTrue()
        assertThat(run.minRetryDelaySeconds).isNull()
        assertThat(run.final).isFalse()
        assertThat(run.retry).isTrue()
        assertThat(run.state).isEqualTo(RunState.RETRY)
        assertThat(run.succeeded).isFalse()
        assertThat(run.message).isEqualTo("ex")
    }

    @Test
    fun `test retry with cause and message`() {
        val exception = Exception("ex")
        val run = JobRun.retry("message", exception)

        assertThat(run.cause).isEqualTo(exception)
        assertThat(run.failed).isTrue()
        assertThat(run.minRetryDelaySeconds).isNull()
        assertThat(run.final).isFalse()
        assertThat(run.retry).isTrue()
        assertThat(run.state).isEqualTo(RunState.RETRY)
        assertThat(run.succeeded).isFalse()
        assertThat(run.message).isEqualTo("message")
    }

    @Test
    fun `test abort with cause`() {
        val exception = Exception("ex")
        val run = JobRun.abort(exception)

        assertThat(run.cause).isEqualTo(exception)
        assertThat(run.failed).isTrue()
        assertThat(run.minRetryDelaySeconds).isNull()
        assertThat(run.final).isTrue()
        assertThat(run.retry).isFalse()
        assertThat(run.state).isEqualTo(RunState.ABORTED)
        assertThat(run.succeeded).isFalse()
        assertThat(run.message).isEqualTo("ex")
    }

    @Test
    fun `test abort with cause and message`() {
        val exception = Exception("ex")
        val run = JobRun.abort("message", exception)

        assertThat(run.cause).isEqualTo(exception)
        assertThat(run.failed).isTrue()
        assertThat(run.minRetryDelaySeconds).isNull()
        assertThat(run.final).isTrue()
        assertThat(run.retry).isFalse()
        assertThat(run.state).isEqualTo(RunState.ABORTED)
        assertThat(run.succeeded).isFalse()
        assertThat(run.message).isEqualTo("message")
    }
}
