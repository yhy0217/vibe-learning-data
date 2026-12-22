package com.faire.layout.browse.utility

import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.ViewLayout
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrowsePageTestUtil @Inject constructor(
    private val actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
    private val layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction,
    private val taskRunner: TestTaskRunner,
) {
    fun getSDUICategoryPageViewLayout(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        isMobile: Boolean = false,
        shouldRefresh: Boolean = true,
    ): ViewLayout {
        if (shouldRefresh) {
            taskRunner.runTask<GlobalLayoutCalculatorTask>()
        }

        return if (isMobile) {
            actionScopedRequestInformationProvider.asMobileClient {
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
