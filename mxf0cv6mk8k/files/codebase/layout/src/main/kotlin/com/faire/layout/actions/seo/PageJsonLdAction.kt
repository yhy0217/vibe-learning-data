package com.faire.layout.actions.seo

import com.faire.LocaleKeyUtils
import com.faire.api.QueryParamSpec
import com.faire.api.QueryParams
import com.faire.api.requireRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.seo.AeoArticleSchemaResponse
import com.faire.seo.PageJsonLdService
import com.faire.seo.support.CoreSeoSettings.ENABLE_HUB_ARTICLE_JSON_LD_261208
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
@TagProductArea(ProductArea.SEO)
@OpenForTesting
internal class PageJsonLdAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val localeKeyUtils: LocaleKeyUtils,
    private val pageJsonLdService: PageJsonLdService,
) : WebAction {
    /**
     * Returns the Article JSON-LD of an AEO article to robots (crawlers) and Faire workers. The response is empty,
     * never an error, for any other caller, when [ENABLE_HUB_ARTICLE_JSON_LD_261208] is off, when the article is
     * unknown and when its schema cannot be built. Only a blank or non-slash-prefixed urlIdentifier is a bad request.
     */
    @Get("/api/v3/layout/aeo-article/schema")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowPublic = true)
    @QueryParams(
        QueryParamSpec(name = "qp", type = Any::class),
    )
    fun getAeoArticleSchema(
        @QueryParam("urlIdentifier") urlIdentifier: String,
    ): AeoArticleSchemaResponse {
        requireRequest(urlIdentifier.isNotBlank()) { "urlIdentifier must not be blank" }
        requireRequest(urlIdentifier.startsWith("/")) { "urlIdentifier must start with '/'" }

        val sessionData = sessionDataProvider.getOrThrow()
        val isRobotOrFaireWorker = sessionData.isRobot || sessionData.isFaireWorker
        if (!isRobotOrFaireWorker || !settings.get(ENABLE_HUB_ARTICLE_JSON_LD_261208)) {
            return AeoArticleSchemaResponse()
        }
        return AeoArticleSchemaResponse(
            articleSchema = pageJsonLdService.getAeoArticleSchemaJson(
                urlIdentifier = urlIdentifier,
                localeKey = localeKeyUtils.getSEOLocaleKey(),
            ),
        )
    }
}
