package com.faire.layout_compiler.page_template

import com.faire.proto.data.WebClientSize

/**
 * One [SourceConsumer] per web viewport, each over [sources] without the components gated to other viewports, so a
 * gated component neither renders nor takes a slot on those viewports.
 */
internal class ViewportConsumers(sources: SourceComponentMap) {
    private val consumers = viewports().associateWith { sources.forViewport(it).consumer() }

    operator fun get(viewport: WebClientSize): SourceConsumer = consumers.getValue(viewport)
}
