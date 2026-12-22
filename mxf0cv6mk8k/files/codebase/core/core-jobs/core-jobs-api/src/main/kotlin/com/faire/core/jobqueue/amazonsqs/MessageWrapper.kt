package com.faire.core.jobqueue.amazonsqs

import org.joda.time.Duration

/**
 * A simple wrapper for software.amazon.awssdk.services.sqs.model.Message to avoid leaking the AWS SDK into
 * other modules.
 *
 * See [DiscardPolicy] for usage.
 */
data class MessageWrapper(val age: Duration)
