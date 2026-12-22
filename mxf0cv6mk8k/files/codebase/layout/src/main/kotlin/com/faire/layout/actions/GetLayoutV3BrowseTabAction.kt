package com.faire.layout.actions

import com.faire.api.DarkReads
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.UserSession
import com.faire.layout.browse_landing_page.BrowseTabCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.BrowseLandingPageLayoutRequest
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
@OpenForTesting
internal class GetLayoutV3BrowseTabAction @Inject constructor(
    private val contextProvider: ActionScoped<LayoutCompilerContext>,
    private val browseTabCompiler: BrowseTabCompiler,
    private val originatingClientRequestOverrides: OriginatingClientRequestOverrides,
) : WebAction {
    @Get("/api/v3/layout/browse-tab")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL])
    @MonitorLatency
    @DarkReads
    fun apiGetBrowseTabSDUI(): ViewLayout = apiGetBrowseTabSDUI(appOsOverride = null)

    /**
     * [appOsOverride] lets the RPC caller (the monolith) thread through the retailer's real
     * App-OS header value explicitly. Several Browse tab recommenders
     * (via [com.faire.layout_compiler.LayoutCompilerContext.requestInformation]) gate on device
     * type, and this RPC hop's own ambient [RequestInformation] isn't a reliable substitute for
     * the originating request's device type. A null override (e.g. from the direct `@Get` caller
     * above) means "unknown", so this falls back to whatever this service's own ambient headers
     * say; an empty string means "definitely not a mobile app," clearing any ambient App-OS.
     */
    fun apiGetBrowseTabSDUI(appOsOverride: String?): ViewLayout {
        return originatingClientRequestOverrides.withOverrides(appOs = appOsOverride) {
            val context = contextProvider.get()
            val retailerToken = context.retailerTokenOptional ?: return@withOverrides ViewLayout()

            browseTabCompiler.getSDUIPage(
                request = BrowseLandingPageLayoutRequest(),
                identifier = retailerToken.id,
            )
        }
    }
}
