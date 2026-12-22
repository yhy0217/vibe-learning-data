package com.faire.layout.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.common.TokenType.THEMATIC_IDEA
import com.faire.common.isValidTokenOf
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.thematic_idea_page.ThematicIdeaPageLayoutFetcher
import com.faire.layout.thematic_ideas.ThematicIdeasRetailerEligibilityResolver
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.proto.layout.LayoutRetailer
import com.faire.search.thematic_ideas.ThematicIdeasSetting.THEMATIC_IDEAS_HUB_260819
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@OpenForTesting
internal class GetLayoutV3ThematicIdeaPageAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val thematicIdeaPageLayoutFetcher: ThematicIdeaPageLayoutFetcher,
    private val thematicIdeasRetailerEligibilityResolver: ThematicIdeasRetailerEligibilityResolver,
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
) : WebAction {
    @Get("/api/v3/layout/thematic-idea-page")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.ALL])
    fun apiThematicIdeaPageSDUI(@QueryParam("ideaToken") ideaToken: String?): ViewLayout {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: throw notFound()
        if (
            !settings.get(retailerSessionData, THEMATIC_IDEAS_HUB_260819) ||
            !thematicIdeasRetailerEligibilityResolver.isCreatedAtEligible(
                layoutRetailerProvider.getIfInScope()?.createdAtMillis,
            )
        ) {
            throw notFound()
        }

        val ideaTokenString = requireRequestNotNullOrBlank(ideaToken) { "ideaToken is required" }
        requireRequest(ideaTokenString.isValidTokenOf(THEMATIC_IDEA)) { "ideaToken must be a valid thematic idea token" }

        return thematicIdeaPageLayoutFetcher.getSDUIPage(
            identifier = retailerSessionData.retailerToken.id,
            ideaToken = ideaTokenString,
        )
    }
}
