package com.faire.core.jobqueue

// RunState is the final outcome of a job run.
enum class RunState(
    val failed: Boolean, // Job run did not complete as intended.
    val retry: Boolean, // Job should be retried if possible.
) {
    NOT_READY(false, true), // Retry later due some resources not ready.
    SKIPPED(false, false),
    DONE(false, false),
    RETRY(true, true), // Transient failure
    ABORTED(true, false), // Permanent failure
}
