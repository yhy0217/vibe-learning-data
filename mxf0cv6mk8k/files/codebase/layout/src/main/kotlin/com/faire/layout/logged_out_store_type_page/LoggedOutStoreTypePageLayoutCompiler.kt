package com.faire.layout.logged_out_store_type_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSessionLocation
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LoggedOutStoreTypePageLayoutRequest
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePageLayoutCompiler @Inject constructor(
    private val googleStoreTypeSlugResolver: GoogleStoreTypeSlugResolver,
    private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
) : LayoutCompiler<LoggedOutStoreTypePageLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.LOGGED_OUT_STORE_TYPE_PAGE,
    displayPageType = DisplayPageType.LOGGED_OUT_STORE_TYPE_PAGE,
    viewInstanceIdentifier = { it?.googleStoreTypeSlug },
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {
    override fun setAdditionalContext(
        context: LayoutCompilerContext,
        request: LoggedOutStoreTypePageLayoutRequest?,
    ): LayoutCompilerContext {
        val slug = request?.googleStoreTypeSlug?.takeIf { it.isNotBlank() } ?: return context
        val storeType = googleStoreTypeSlugResolver.resolveSlug(slug) ?: return context
        val geo = RetailerNuxGeoFromCountry.resolve(userSessionLocationProvider.get().country)
        return context
            .setLoggedOutGoogleStoreType(storeType)
            .setLoggedOutNuxGeo(geo)
    }

    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        return pageTemplate(LoggedOutStoreTypePageRecommenderSource) { recs, _ ->
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.uniform(Spacing.R),
            ) {
                componentGroup(recs.all)
            }
        }
    }
}
