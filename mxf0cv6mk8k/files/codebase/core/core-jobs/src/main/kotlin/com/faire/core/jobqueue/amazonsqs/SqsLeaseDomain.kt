package com.faire.core.jobqueue.amazonsqs

import com.faire.core.env.Env

internal object SqsLeaseDomain {
    fun forQueue(queueName: String, env: Env): String {
        return if (env.isProduction) {
            "sqs:$queueName"
        } else {
            "sqs:${env.name}:$queueName"
        }
    }
}
