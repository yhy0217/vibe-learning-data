package com.faire.layout.actions

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.common.TokenType.BRAND
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.post_atc_toast.PostAtcToastLayoutCompiler
import com.faire.layout.post_atc_toast.PostAtcToastTitleResolver
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.GetPostAtcToastRequest
import com.faire.proto.data.GetPostAtcToastResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

/** Complete Your Cart recommendations for the post-add-to-cart toast, anchored on the brand just added to. */
@Singleton
@OpenForTesting
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class GetLayoutV3PostAtcToastAction @Inject constructor(
    private val layoutCompiler: PostAtcToastLayoutCompiler,
    private val sessionDataProvider: SessionDataProvider,
    private val titleResolver: PostAtcToastTitleResolver,
) : WebAction {

    @Post("/api/v3/layout/post-atc-toast")
    @RequestContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @EnableInputValidation
    @LogRequest
    fun getPostAtcToast(
        @RequestBody request: GetPostAtcToastRequest,
    ): GetPostAtcToastResponse {
        val brandToken = request.brandToken
            ?.takeIf { it.isValidTokenOf(BRAND) }
            ?.toToken<BRAND>()
            ?: throw ApiException.badRequest(BAD_BRAND_TOKEN_MESSAGE)
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?: throw unauthorized()

        val viewLayout = layoutCompiler.getSDUIPage(
            identifier = PostAtcToastLayoutCompiler.buildIdentifier(retailerSessionData.retailerToken, brandToken),
            request = request,
        )
        return GetPostAtcToastResponse(
            viewLayout = viewLayout,
            faireSourceUnderMinimumViewLayout = titleResolver.faireSourceUnderMinimumVariant(viewLayout),
        )
    }

    companion object {
        const val BAD_BRAND_TOKEN_MESSAGE = "A valid brandToken is required"
    }
}
