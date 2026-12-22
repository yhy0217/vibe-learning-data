package com.faire.shop_integration.faire.brand.admin

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.ApiException.Companion.tooManyRequests
import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.END
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.MINT
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationClaims
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonationTokenVerifier
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEvent
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEventRecorder
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.UnauthenticatedException
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val SESSION_ID_LENGTH = 32
private const val TOKEN_ID_LENGTH = 32
private const val UNSUPPORTED_ACTION_MESSAGE = "action must be MINT or END"
private const val TOKEN_REQUIRED_MESSAGE = "token is required to end an impersonation session"
private const val STORE_LOOKUP_FAILURE_MESSAGE =
    "Failed to resolve a Shopify impersonation store while ending a session; recording END without one"

private const val SURVEY_TRIGGER_FAILURE_MESSAGE =
    "Failed to trigger the DX survey for an ended Shopify impersonation session"
private const val SESSION_STARTED_SURVEY_TRIGGER_FAILURE_MESSAGE =
    "Failed to trigger the DX survey for a started Shopify impersonation session"

private val logger = Logger.getLogger(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)

/**
 * Whole lifecycle of a Shopify brand impersonation credential: start, renew, elevate, downgrade and end. With no
 * server-side session record every operation is "verify the presented token, re-authorize, issue a new one", so the
 * kill-switch, the expiry-ignoring verification and the capability gate each exist exactly once, in that order.
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
@Singleton
internal class ShopifyImpersonationService @Inject internal constructor(
    private val accessChecker: ShopifyImpersonationAccessChecker,
    private val tokenVerifier: ShopifyImpersonationTokenVerifier,
    private val storesResolver: ShopifyImpersonateStoresResolver,
    private val tokenMinter: ShopifyImpersonateTokenMinter,
    private val rateLimiter: ShopifyImpersonateTokenRateLimiter,
    private val eventRecorder: ShopifyImpersonationEventRecorder,
    private val surveyTrigger: ShopifyImpersonationSurveyTrigger,
    private val clock: Clock,
) {
    /**
     * Authorization runs before the requested action is looked at. A caller the kill-switch, the session or the
     * presented token already disqualifies is refused on those grounds, so an unsupported action cannot be used to
     * probe which of them would have rejected the request.
     */
    fun execute(request: SessionRequest): SessionOutcome {
        accessChecker.requireFeatureEnabled()

        val actorToken = accessChecker.requireActorToken()
        val priorClaims = verifyPresentedToken(request.presentedToken, request.brandToken, actorToken)

        return when (request.action) {
            MINT -> mint(request, actorToken, priorClaims)
            END -> end(request.brandToken, actorToken, priorClaims)
            else -> throw badRequest(message = UNSUPPORTED_ACTION_MESSAGE, fieldName = "action")
        }
    }

    private fun mint(
        request: SessionRequest,
        actorToken: Token<USER>,
        priorClaims: ImpersonationClaims?,
    ): MintedSession {
        requireWithinRateLimit(priorClaims, actorToken)

        val grantedWriteMode = ShopifyImpersonateWriteModeResolver.resolveGrantedWriteMode(
            requestedWriteMode = request.requestedWriteMode,
            priorWriteMode = priorClaims?.writeMode,
        )
        accessChecker.requireCapabilityForWriteMode(grantedWriteMode)

        // The store is chosen once, at start: a session already pinned to a link keeps it, so a renewal can never
        // move an operator to a different store without a new session and its own START event.
        val posLinkId = ShopifyImpersonateStoreValidator.selectPosLinkId(
            activeStores = storesResolver.resolve(request.brandToken),
            requestedPosLinkId = priorClaims?.posLinkId ?: request.requestedPosLinkId,
        )

        val sid = priorClaims?.sid ?: SecureRandomString.random(SESSION_ID_LENGTH)
        val jti = SecureRandomString.random(TOKEN_ID_LENGTH)

        val grantsNewAccess = priorClaims == null || priorClaims.writeMode != grantedWriteMode
        if (grantsNewAccess) {
            eventRecorder.recordOrDeny(
                auditEvent(
                    eventType = ShopifyImpersonationEventProto.EventType.START,
                    sid = sid,
                    jti = jti,
                    writeMode = grantedWriteMode,
                    actorToken = actorToken,
                    brandToken = request.brandToken,
                    posLinkId = posLinkId,
                ),
            )
        }

        val minted = tokenMinter.mint(
            brandToken = request.brandToken,
            actorToken = actorToken,
            sid = sid,
            jti = jti,
            writeMode = grantedWriteMode,
            posLinkId = posLinkId,
        )
        if (priorClaims == null) {
            runCatching {
                surveyTrigger.onSessionStarted(
                    sid = sid,
                    actorToken = actorToken,
                    brandToken = request.brandToken,
                    writeMode = grantedWriteMode,
                    posLinkId = posLinkId,
                )
            }.onFailure {
                logger.warn(it, SESSION_STARTED_SURVEY_TRIGGER_FAILURE_MESSAGE, CustomLogDetails.metadata("sid" to sid))
            }
        }
        return MintedSession(
            token = minted.token,
            writeMode = grantedWriteMode,
            sid = sid,
            expiresAtMillis = minted.expiresAtMillis,
        )
    }

    /**
     * Teardown is deliberately not gated on anything a start needs. A validly signed token is the whole authority: a
     * brand delinked mid-session or a capability revoked mid-session must still be able to end cleanly and leave an END
     * event behind, since an operator who cannot end a session is the case where the audit trail matters most. The
     * cross-brand check still applies, and the store is reported when it is known rather than being required.
     */
    private fun end(
        brandToken: Token<BRAND>,
        actorToken: Token<USER>,
        priorClaims: ImpersonationClaims?,
    ): SessionEnded {
        val claims = priorClaims ?: throw badRequest(message = TOKEN_REQUIRED_MESSAGE, fieldName = "token")
        val posLinkId = claims.posLinkId ?: soleActivePosLinkIdOrNull(brandToken)
        eventRecorder.record(
            auditEvent(
                eventType = ShopifyImpersonationEventProto.EventType.END,
                sid = claims.sid,
                jti = claims.jti,
                writeMode = claims.writeMode,
                actorToken = actorToken,
                brandToken = brandToken,
                posLinkId = posLinkId,
            ),
        )
        triggerSurvey(claims, actorToken, brandToken, posLinkId)
        return SessionEnded
    }

    private fun triggerSurvey(
        claims: ImpersonationClaims,
        actorToken: Token<USER>,
        brandToken: Token<BRAND>,
        posLinkId: String?,
    ) {
        runCatching {
            surveyTrigger.onSessionEnded(
                sid = claims.sid,
                actorToken = actorToken,
                brandToken = brandToken,
                writeMode = claims.writeMode,
                posLinkId = posLinkId,
            )
        }.onFailure {
            logger.warn(it, SURVEY_TRIGGER_FAILURE_MESSAGE, CustomLogDetails.metadata("sid" to claims.sid))
        }
    }

    /**
     * Store attribution for a token minted before the pos link travelled in the claims; ambiguity yields null.
     *
     * This is the one database read on the teardown path, and it exists only to enrich an optional field on an event
     * whose own emit is best effort here. Letting it throw would gate ending a session on the replica being reachable,
     * which is the same class of start-time gate that [end] deliberately drops, so a failed lookup yields null and the
     * END event is still recorded without a store.
     */
    private fun soleActivePosLinkIdOrNull(brandToken: Token<BRAND>): String? {
        return runCatching { storesResolver.resolve(brandToken).singleOrNull()?.posLinkId }
            .onFailure {
                logger.warn(it, STORE_LOOKUP_FAILURE_MESSAGE, CustomLogDetails.metadata("brandToken" to brandToken.id))
            }
            .getOrNull()
    }

    /**
     * The renewal path deliberately ignores expiry: the outgoing token has normally just lapsed, which is the common
     * case rather than an edge case. Everything else the verifier enforces — kill-switch, signature, issuer, algorithm
     * and audience — still applies, and both the brand and the operator are re-authorized against the request rather
     * than trusted from the token.
     *
     * Rejecting a token whose `sub` is a different operator is what keeps expiry-ignoring verification safe: a
     * still-signed token picked up from a HAR file, a screenshare or a bug report would otherwise be renewable
     * indefinitely by its finder, riding the original operator's session rate limit and — when the mode is unchanged —
     * minting a replacement under their `sid` without emitting a single START event.
     */
    private fun verifyPresentedToken(
        presentedToken: String?,
        brandToken: Token<BRAND>,
        actorToken: Token<USER>,
    ): ImpersonationClaims? {
        val token = presentedToken?.takeIf { it.isNotBlank() } ?: return null
        val claims = try {
            tokenVerifier.validateIgnoringExpiration(token)
        } catch (_: UnauthenticatedException) {
            throw forbidden()
        }
        if (claims.dest != brandToken.id || claims.sub != actorToken.id) {
            throw forbidden()
        }
        return claims
    }

    private fun requireWithinRateLimit(priorClaims: ImpersonationClaims?, actorToken: Token<USER>) {
        val allowed = if (priorClaims == null) {
            rateLimiter.tryAcquireForSessionStart(actorToken)
        } else {
            rateLimiter.tryAcquireForSession(priorClaims.sid)
        }
        if (!allowed) {
            throw tooManyRequests()
        }
    }

    private fun auditEvent(
        eventType: ShopifyImpersonationEventProto.EventType,
        sid: String,
        jti: String,
        writeMode: WriteMode,
        actorToken: Token<USER>,
        brandToken: Token<BRAND>,
        posLinkId: String?,
    ): ShopifyImpersonationEvent {
        return ShopifyImpersonationEvent(
            sid = sid,
            eventType = eventType,
            writeMode = writeMode,
            actorToken = actorToken.id,
            brandToken = brandToken.id,
            posLinkId = posLinkId,
            jti = jti,
            occurredAt = clock.currentInstant(),
        )
    }

    data class SessionRequest(
        val action: Action?,
        val brandToken: Token<BRAND>,
        val presentedToken: String?,
        val requestedWriteMode: WriteMode?,
        val requestedPosLinkId: String?,
    )

    sealed interface SessionOutcome

    data class MintedSession(
        val token: String,
        val writeMode: WriteMode,
        val sid: String,
        val expiresAtMillis: Long,
    ) : SessionOutcome

    data object SessionEnded : SessionOutcome
}
