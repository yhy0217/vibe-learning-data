package com.faire.layout.actions.seo

import com.faire.api.requireRequestNotNullOrBlank
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.ExternalServiceName
import com.faire.core.session.ExternalServiceSession
import com.faire.layout.seo.GetNectivAeoMonitoringSignedUploadUrlRequest
import com.faire.layout.seo.GetNectivAeoMonitoringSignedUploadUrlResponse
import com.faire.layout.seo.NectivAeoMonitoringService
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/**
 * Endpoint used by Nectiv (a third-party AEO monitoring vendor) to mint a pre-signed S3 PUT URL
 * for uploading a single monitoring file.
 *
 * Authentication is performed by the [ExternalServiceSession] framework: the request must include
 * an `X-IF-EXTERNAL-SERVICE: NECTIV_AEO=<shared-secret>` header that matches the secret stored in
 * `BackendSecretConfigKey.NECTIV_AEO_SECRET`. Anything else — missing header, wrong service name,
 * wrong secret — results in a generic 401 from `ExternalServiceSessionAuthorizerFilter` before this
 * action runs, so the response intentionally does not disclose why authentication failed.
 *
 * There is no `@UserSession`/`@RequiredCapabilities` here on purpose: this endpoint is reachable by
 * logged-out callers as long as the shared-secret header is correct, matching the pattern used by
 * other `@ExternalServiceSession`-only endpoints (e.g. `CriteoRetargetingFeedApi`,
 * the SCIM/Okta APIs).
 *
 * Rate limiting is intentionally omitted: this matches the dominant pattern for
 * `@ExternalServiceSession`-protected endpoints in the codebase. The shared-secret gate plus the
 * fact that each call only mints a pre-signed URL (S3 itself enforces the destination key) is
 * sufficient for Nectiv's expected load of ~10k uploads/day.
 */
@Singleton
@TagProductArea(ProductArea.SEO)
@OpenForTesting
internal class NectivAeoMonitoringAction @Inject constructor(
    private val nectivAeoMonitoringService: NectivAeoMonitoringService,
) : WebAction {
    @Post("/api/v3/layout/aeo/nectiv/signed-upload-url")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ExternalServiceSession(allowedServices = [ExternalServiceName.NECTIV_AEO])
    @EndpointPriority(Priority.LOW)
    @LogRequest
    fun getSignedUploadUrl(
        @RequestBody request: GetNectivAeoMonitoringSignedUploadUrlRequest,
    ): GetNectivAeoMonitoringSignedUploadUrlResponse {
        val fileName = requireRequestNotNullOrBlank(request.fileName) { "Invalid file name" }
        val signedUploadUrl = nectivAeoMonitoringService.getSignedUploadUrl(fileName)
        return GetNectivAeoMonitoringSignedUploadUrlResponse(
            signedUploadUrl = signedUploadUrl.toString(),
        )
    }
}
