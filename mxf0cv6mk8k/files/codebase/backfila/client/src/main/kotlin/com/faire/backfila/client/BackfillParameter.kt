package com.faire.backfila.client

import app.cash.backfila.protos.service.Parameter

data class BackfillParameter(
    val name: String,
    val description: String = "",
    val required: Boolean,
) {
    internal fun toApi(): Parameter {
        return Parameter.Builder()
            .name(name)
            .description(description)
            .build()
    }
}
