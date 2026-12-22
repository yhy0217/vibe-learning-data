package com.faire.layout.actions.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.UserSession
import com.faire.layout.logged_out_store_type_page.GoogleStoreTypeSlugResolver
import com.faire.localization.LocaleKey
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.seo.GetStoreTypesForSitemapResponse
import com.faire.proto.seo.StoreTypeSitemapEntry
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.SEO)
@OpenForTesting
internal class HtmlSitemapAction @Inject constructor(
    private val googleStoreTypeSlugResolver: GoogleStoreTypeSlugResolver,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : WebAction {
    @Get("/api/v3/layout/sitemap/store-types")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @EndpointPriority(priority = Priority.LOW)
    @UserSession(allowPublic = true)
    fun getStoreTypes(): GetStoreTypesForSitemapResponse {
        val storeTypes = googleStoreTypeSlugResolver.activeStoreTypes(localeKeyProvider.get()).map { storeType ->
            StoreTypeSitemapEntry(
                slug = storeType.slug,
                displayName = storeType.displayName,
            )
        }

        return GetStoreTypesForSitemapResponse(storeTypes = storeTypes)
    }
}
