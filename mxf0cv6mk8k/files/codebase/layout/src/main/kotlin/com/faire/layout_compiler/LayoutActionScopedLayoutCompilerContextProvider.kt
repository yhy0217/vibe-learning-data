package com.faire.layout_compiler

import com.faire.category.CategoryTreeService
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.RetailerToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.layout.LayoutRetailer
import com.faire.resilience.Resilience
import com.faire.retailers.RetailerZipCodeProtector
import com.faire.retailers.apparel.ApparelRetailerDefinition
import com.faire.search.brands.BrandExclusionRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.scope.ActionScopedProvider

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutActionScopedLayoutCompilerContextProvider @Inject internal constructor(
    private val categoryTreeService: CategoryTreeService,
    private val navigationTreeService: NavigationTreeService,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val brandExclusionRuleFactories: Set<BrandExclusionRule.Factory>,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val resilience: Resilience,
    private val apparelRetailerDefinition: ApparelRetailerDefinition,
    private val retailerZipCodeProtector: RetailerZipCodeProtector,
    private val transactor: Transactor,
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
) : ActionScopedProvider<LayoutCompilerContext> {
    override fun get(): LayoutCompilerContext {
        return RealLayoutCompilerContext(
            categoryTreeService = categoryTreeService,
            navigationTreeService = navigationTreeService,
            sessionDataProvider = sessionDataProvider,
            actionScopedRequestInformation = actionScopedRequestInformation,
            localeKeyProvider = localeKeyProvider,
            brandExclusionRuleFactories = brandExclusionRuleFactories,
            retailerTokenProvider = retailerTokenProvider,
            resilience = resilience,
            apparelRetailerDefinition = apparelRetailerDefinition,
            retailerZipCodeProtector = retailerZipCodeProtector,
            transactor = transactor,
            layoutRetailerProvider = layoutRetailerProvider,
        )
    }
}
