package com.faire.core.jobqueue

import java.time.Duration

// JobStatus denotes the success or failure of a job, on failure an error
// cause is present.
data class JobRun private constructor(
    val state: RunState,
    val minRetryDelaySeconds: Int? = null,
    val message: String? = null,
    val cause: Throwable? = null,
) {

    private constructor(
        state: RunState,
        message: String? = null,
        cause: Throwable? = null,
    ) : this(state, null, message, cause) {
        require(state != RunState.NOT_READY) { "NOT_READY states all require a retry delay" }

        if (cause != null) {
            require(this.state.failed) { "non-null cause only allowed for failure states" }
        }
    }

    private constructor(
        state: RunState,
        minRetryDelaySeconds: Duration,
        message: String? = null,
        cause: Throwable? = null,
    ) : this(state, minRetryDelaySeconds.seconds.toInt(), message, cause) {
        require(state == RunState.NOT_READY) { "retry delays are only supported with NOT_READY states" }
        require(!minRetryDelaySeconds.isNegative) { "a retry delay >= is is required" }
    }

    // Job run completed without error.
    val succeeded: Boolean
        get() {
            return !this.state.failed
        }

    // Job run failed with an error.
    val failed: Boolean
        get() {
            return this.state.failed
        }

    // Job should be retried.
    val retry: Boolean
        get() {
            return this.state.retry
        }

    // Job has completed and should not be retried.
    val final: Boolean
        get() {
            return !this.state.retry
        }

    companion object {

        private const val defaultError = "job error"

        // Skip the job (currently the same as done, but different metrics tag).
        fun skip(message: String? = null): JobRun {
            return JobRun(RunState.SKIPPED, message = message)
        }

        // Indicate the job finished.
        fun done(message: String? = null): JobRun {
            return JobRun(RunState.DONE, message = message)
        }

        /**
         * Some resource is not ready, try again in a fixed amount of time. Exponential backoff settings take precedence
         * here so if the job executes several times it may actually take more than the configured time period to retry.
         *
         * @param message A message to associated with the job retry attempt.
         * @param cause A source exception that was thrown/caught and causes the job to be retried.
         * @param duration The minimum amount of time to wait before retrying this job. Must be non-negative.
         */
        fun tryLater(message: String? = null, cause: Throwable? = null, duration: Duration = Duration.ZERO): JobRun {
            return JobRun(RunState.NOT_READY, duration, message, cause)
        }

        fun tryLater(cause: Throwable, duration: Duration = Duration.ZERO): JobRun {
            return JobRun(RunState.NOT_READY, duration, cause.message, cause)
        }

        // Fail this job run due to a potentially transient error and request a later retry.
        fun retry(message: String? = defaultError, cause: Throwable? = null): JobRun {
            return JobRun(RunState.RETRY, message = message, cause = cause)
        }

        fun retry(cause: Throwable): JobRun {
            return retry(cause.message, cause)
        }

        // Fail this job run and abort further job processing (no retries).
        fun abort(message: String?, cause: Throwable? = null): JobRun {
            return JobRun(RunState.ABORTED, message = message, cause = cause)
        }

        fun abort(cause: Throwable): JobRun {
            return abort(cause.message, cause)
        }
    }
}
