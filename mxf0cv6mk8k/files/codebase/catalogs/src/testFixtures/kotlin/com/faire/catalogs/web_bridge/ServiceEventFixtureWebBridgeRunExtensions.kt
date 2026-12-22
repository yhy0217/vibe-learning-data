@file:TagProductArea(ProductArea.WEB_BRIDGE)

package com.faire.catalogs.web_bridge

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.WEB_BRIDGE_RUN
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.event.brands.web_bridge.WebBridgeRunEvent
import com.faire.proto.web_bridge.WebBridgePipelineState
import com.faire.proto.web_bridge.WebBridgeRun

private val WEB_BRIDGE_RUN_EVENTS by
    eventIdentifier<Token<WEB_BRIDGE_RUN>, WebBridgeRunEvent>()

fun ServiceEventFixture.createWebBridgeRun(
    token: Token<WEB_BRIDGE_RUN> = Token.generate(),
    brandToken: Token<BRAND>,
    status: WebBridgeRun.Status = WebBridgeRun.Status.SCHEDULED,
    pipelineType: WebBridgePipelineState.PipelineType = WebBridgePipelineState.PipelineType.EXISTING_BRANDS,
): WebBridgeRunEvent {
    val now = clock.currentDateTime()
    return createEvent(WEB_BRIDGE_RUN_EVENTS, token) {
        WebBridgeRunEvent(
            token = token,
            version = 1,
            brandToken = brandToken,
            status = status,
            pipelineType = pipelineType,
            externalRunToken = null,
            runType = WebBridgeRun.RunType.BASELINE,
            provider = WebBridgeRun.Provider.FIRECRAWL,
            auditRequired = false,
            scheduledAt = now,
            scrapeStartAt = null,
            scrapeEndAt = null,
            parserStartAt = null,
            parserEndAt = null,
            entityResolutionStartAt = null,
            entityResolutionEndAt = null,
            createdAt = now,
            updatedAt = now,
        )
    }
}

fun ServiceEventFixture.updateWebBridgeRunStatus(
    token: Token<WEB_BRIDGE_RUN>,
    status: WebBridgeRun.Status,
): WebBridgeRunEvent = updateEvent(WEB_BRIDGE_RUN_EVENTS, token) { event ->
    event.copy(
        status = status,
        updatedAt = clock.currentDateTime(),
    )
}
