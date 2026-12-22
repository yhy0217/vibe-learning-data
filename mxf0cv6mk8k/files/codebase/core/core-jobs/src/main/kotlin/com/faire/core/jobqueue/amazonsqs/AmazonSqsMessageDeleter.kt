package com.faire.core.jobqueue.amazonsqs

internal interface AmazonSqsMessageDeleter {
    /** Depending on the implementation, this may or may not block. */
    fun deleteMessage(queueUrl: String, receiptHandle: String)
}
