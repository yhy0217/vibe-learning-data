package com.faire.catalogs.pricing_parity.msrp_review.jobs

import com.faire.core.jobqueue.MqJob

/**
 * Async job that performs the heavy lifting of one MSRP enqueue tick. Empty payload because the
 * handler re-reads candidate prices from the source table on each run, just like the previous
 * inline task body did.
 */
internal class MsrpReviewEnqueueJob : MqJob
