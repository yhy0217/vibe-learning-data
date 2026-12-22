package com.faire.core.jobqueue

import com.google.inject.TypeLiteral

fun <J : MqJob> JobHandler<J>.asProvider(): JobHandlerProvider<MqJob> {
    @Suppress("UNCHECKED_CAST")
    return JobHandlerProvider(TypeLiteral.get(this::class.java)) { this } as JobHandlerProvider<MqJob>
}
