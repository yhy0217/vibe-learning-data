package com.faire.core.jobqueue

import com.faire.core.lifecycle.FaireLifecycleService

/**
 * Interface for a job queue service that manages lifecycle and other aspects of job queues.
 *
 * There is little use to inject this; it's to help you specify lifecycle services depending on jobs.
 */
interface JobQueueService : FaireLifecycleService
