package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches SDUI browse layout for a category [pathIdentifier], matching how monolith
 * [BrowsePageLayoutTestUtil.getSDUICategoryPageViewLayout] refreshes via layout helper — here the caller
 * must regenerate Dynamo layout before calling when needed.
 */
@Singleton
internal class CategoryPageBrowseLayoutTestHelpers @Inject internal constructor(
    private val actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
    private val layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction,
) {
    fun getSduiCategoryPageViewLayout(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        isMobile: Boolean = false,
    ): ViewLayout {
        return if (isMobile) {
            actionScopedRequestInformationProvider.asMobileClient(appVersion = "23.7.0") {
                retailer.inSession {
                    layoutBrowseAndCategoryPageAction.browsePage(
                        navigationPath = pathIdentifier,
                        filterKeys = listOf(),
                    )
                }
            }
        } else {
            retailer.inSession {
                layoutBrowseAndCategoryPageAction.browsePage(
                    navigationPath = pathIdentifier,
                    filterKeys = listOf(),
                )
            }
        }
    }
}
