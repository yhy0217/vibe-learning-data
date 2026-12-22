package com.faire.shop_integration.faire.brand.admin

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.BLOCK_SHOPIFY_IMPERSONATION_DX_EVENTS_FOR_USER
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY
import com.faire.users.InternalUserInformationClient
import com.faire.vendor.dx.DxManager
import com.faire.vendor.dx.DxManager.DxException
import com.faire.writemode.WriteMode
import com.faire.writemode.WriteMode.WRITE_MODE_RO
import com.faire.writemode.WriteMode.WRITE_MODE_RW
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SHOPIFY_IMPERSONATION_SESSION_STARTED_DX_EVENT = "shopify_impersonation_session_started"
private const val SHOPIFY_IMPERSONATION_SESSION_ENDED_DX_EVENT = "shopify_impersonation_session_ended"

private const val READ_ONLY = "read_only"
private const val READ_WRITE = "read_write"
private const val UNKNOWN = "unknown"

private val logger = Logger.getLogger(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)

/**
 * Emits the DX events that let DX send the operator a delayed survey about an impersonation session: one when a new
 * session starts and one when it ends. DX owns delay, sampling and frequency caps, so the only local suppression is one
 * ended event per session: an explicit END and the frame's unload beacon for the same `sid` must count once in DX
 * reports. A started event needs none, since every start mints a new `sid`.
 *
 * Sessions that end without any END request (a crashed tab, lost network) still produce their started event.
 */
@Singleton
internal class ShopifyImpersonationSurveyTrigger @Inject constructor(
    private val settings: Settings,
    private val accessChecker: ShopifyImpersonationAccessChecker,
    private val internalUserInformationClient: InternalUserInformationClient,
    private val deduplicator: ShopifyImpersonationSurveyDeduplicator,
    @ForShopifyImpersonationSurvey private val dxManager: DxManager,
    private val env: Env,
) {
    fun onSessionStarted(
        sid: String,
        actorToken: Token<USER>,
        brandToken: Token<BRAND>,
        writeMode: WriteMode,
        posLinkId: String?,
    ) {
        send(
            eventName = SHOPIFY_IMPERSONATION_SESSION_STARTED_DX_EVENT,
            sid = sid,
            actorToken = actorToken,
            brandToken = brandToken,
            writeMode = writeMode,
            posLinkId = posLinkId,
            deduplicate = false,
        )
    }

    fun onSessionEnded(
        sid: String,
        actorToken: Token<USER>,
        brandToken: Token<BRAND>,
        writeMode: WriteMode,
        posLinkId: String?,
    ) {
        send(
            eventName = SHOPIFY_IMPERSONATION_SESSION_ENDED_DX_EVENT,
            sid = sid,
            actorToken = actorToken,
            brandToken = brandToken,
            writeMode = writeMode,
            posLinkId = posLinkId,
            deduplicate = true,
        )
    }

    private fun send(
        eventName: String,
        sid: String,
        actorToken: Token<USER>,
        brandToken: Token<BRAND>,
        writeMode: WriteMode,
        posLinkId: String?,
        deduplicate: Boolean,
    ) {
        if (!settings.get(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY)) {
            return
        }
        if (settings.get(actorToken, BLOCK_SHOPIFY_IMPERSONATION_DX_EVENTS_FOR_USER)) {
            logger.info(
                "Skipped the Shopify impersonation DX survey: operator is blocked",
                mapOf("sid" to sid, "event" to eventName),
            )
            return
        }
        val email = internalUserInformationClient.getUserInformationByTokenRequest(actorToken).emailAddress
            ?.takeIf { it.isNotBlank() }
        if (email == null) {
            logger.info(
                "Skipped the Shopify impersonation DX survey: operator has no email",
                mapOf("sid" to sid, "event" to eventName),
            )
            return
        }
        val metadata = mapOf(
            "sid" to sid,
            "brand_token" to brandToken.id,
            "pos_link_id" to posLinkId.orEmpty(),
            "write_mode" to writeMode.surveyValue(),
            "admin_capability" to if (accessChecker.hasReadWriteCapability()) READ_WRITE else READ_ONLY,
        )
        if (deduplicate && !deduplicator.tryClaim(sid)) {
            logger.info(
                "Skipped the Shopify impersonation DX survey: already sent for this session",
                mapOf("sid" to sid, "event" to eventName),
            )
            return
        }
        val testData = !env.isProductionOnly
        try {
            dxManager.trackEvent(
                name = eventName,
                email = email,
                metadata = metadata,
                testData = testData,
            )
        } catch (e: DxException) {
            if (deduplicate) {
                deduplicator.release(sid)
            }
            throw e
        }
        logger.info(
            "Sent the Shopify impersonation DX survey event",
            metadata + ("event" to eventName) + ("test_data" to testData),
        )
    }

    private fun WriteMode.surveyValue(): String {
        return when (this) {
            WRITE_MODE_RO -> READ_ONLY
            WRITE_MODE_RW -> READ_WRITE
            else -> UNKNOWN
        }
    }
}
