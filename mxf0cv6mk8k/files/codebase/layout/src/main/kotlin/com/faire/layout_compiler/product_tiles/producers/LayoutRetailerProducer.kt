package com.faire.layout_compiler.product_tiles.producers

import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.retailers.fromSessionInfo
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRetailerProducer @Inject constructor(
    private val currentSessionInfoProvider: ActionScopedOptional<CurrentSessionInfo>,
) : Producer {
    @Produces
    fun produces(): LayoutRetailer? = currentSessionInfoProvider.getIfInScope()
        ?.let { LayoutRetailer.fromSessionInfo(it) }
}
