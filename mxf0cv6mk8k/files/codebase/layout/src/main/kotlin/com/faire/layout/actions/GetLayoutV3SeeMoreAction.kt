package com.faire.layout.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.DarkReads
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.layout.see_more.MigratedSeeMoreLayoutFetcher
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.data.SeeMoreRecommenderType.SEE_MORE_RECOMMENDER_TYPE_UNKNOWN
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.SEE_MORE_PAGE)
@OpenForTesting
internal class GetLayoutV3SeeMoreAction @Inject constructor(
    private val contextProvider: ActionScoped<LayoutCompilerContext>,
    private val migratedSeeMoreLayoutFetcher: MigratedSeeMoreLayoutFetcher,
) : WebAction {
    @Get("/api/v3/layout/see-more")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(priority = Priority.NORMAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DarkReads
    fun apiGetSeeMoreSDUI(
        @QueryParam("seeMoreType") seeMoreType: String,
    ): ViewLayout {
        val seeMoreRecommenderType = try {
            SeeMoreRecommenderType.fromValue(seeMoreType.toInt())
        } catch (_: Exception) {
            throw badRequest("Unable to resolve enum value")
        }

        return seeMorePage(seeMoreRecommenderType)
    }

    fun seeMorePage(seeMoreRecommenderType: SeeMoreRecommenderType?): ViewLayout {
        val context = contextProvider.get()
        val retailerToken = context.retailerTokenOptional ?: return ViewLayout()

        if (seeMoreRecommenderType == SEE_MORE_RECOMMENDER_TYPE_UNKNOWN || seeMoreRecommenderType == null) {
            throw badRequest("Unable to resolve enum value")
        }

        return migratedSeeMoreLayoutFetcher.getSDUIPage(
            identifier = retailerToken.id,
            seeMoreRecommenderType = seeMoreRecommenderType,
        )
    }
}
