package com.faire.layout.util

import com.faire.common.RetailerToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CategoryPageLayoutRequestNormalizer
import com.faire.layout.category_page.CategoryPageLayoutFetcher
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.search.filters.SearchFilterKeys.NAVIGATION_PATH_PREFIX
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
class BrowsePageContentUtil @Inject internal constructor(
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val categoryPageLayoutRequestNormalizer: CategoryPageLayoutRequestNormalizer,
    private val categoryPageLayoutFetcher: CategoryPageLayoutFetcher,
    private val layoutCompilerContextProvider: ActionScoped<LayoutCompilerContext>,
) {
    fun fetchSDUIBrowsePage(
        navigationPath: String?,
        filterKeys: List<String>?,
        logger: Logger,
        placement: ViewLayoutPlacement? = null,
        freshlyEnrolledInsider: Boolean = false,
    ): ViewLayout {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token ?: return ViewLayout()
        val requestId = ImpressionsRecorder.generateRequestId()
        val normalizedFilterKeys = filterKeys ?: listOf()

        // If `navigationPath` is null, this could be PREORDER page or not a valid category. Will log this and return empty.
        if (navigationPath.isNullOrEmpty() && normalizedFilterKeys.none { it.startsWith(NAVIGATION_PATH_PREFIX) }) {
            logger.info(
                "SDUIBrowsePageComposer.getSections navigationPath is null " +
                    "$retailerToken $requestId ${normalizedFilterKeys.joinToString()}",
            )
            return ViewLayout()
        }

        val normalizedRequest = categoryPageLayoutRequestNormalizer.normalize(
            request = CategoryPageLayoutRequest(
                pathIdentifier = navigationPath,
                filterKeys = normalizedFilterKeys,
                viewLayoutPlacement = placement,
                freshlyEnrolledInsider = freshlyEnrolledInsider,
                // Rely on navigation path to tell the PageType
                pageType = null,
            ),
            getNavigationTree = { layoutCompilerContextProvider.get().navigationTree },
        )

        return categoryPageLayoutFetcher.getSDUIPage(normalizedRequest, requestId)
    }
}
