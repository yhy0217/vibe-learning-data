package com.faire.layout_compiler

import com.faire.api.RuntimeTimeoutException
import com.faire.category.CategoryTreeService
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.RetailerToken
import com.faire.common.lazyWithReentrantLock
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.layout.persistence.AccountUserQueries
import com.faire.layout_compiler.layout_calculator.LayoutCalculator
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.layout.LayoutRetailer
import com.faire.resilience.Resilience
import com.faire.retailers.RetailerZipCodeProtector
import com.faire.retailers.apparel.ApparelRetailerDefinition
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.brands.BrandExclusionRule
import com.faire.search.brands.createRulesForRetailer
import misk.scope.ActionScoped

private const val NAVIGATION_TREE_TIMEOUT = 500L

internal class RealLayoutCompilerContext(
    categoryTreeService: CategoryTreeService,
    navigationTreeService: NavigationTreeService,
    sessionDataProvider: SessionDataProvider,
    actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    apparelRetailerDefinition: ApparelRetailerDefinition,
    localeKeyProvider: ActionScoped<LocaleKey>,
    retailerZipCodeProtector: RetailerZipCodeProtector,
    brandExclusionRuleFactories: Set<BrandExclusionRule.Factory>,
    transactor: Transactor,
    retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
    resilience: Resilience,
) : LayoutCompilerContext() {
    override val retailerTokenOptional by lazyWithReentrantLock { retailerTokenProvider.getIfInScope()?.token }
    override val categoryTree by lazyWithReentrantLock { categoryTreeService.getTree(retailerTokenOptional) }
    override val navigationTree by lazyWithReentrantLock {
        try {
            resilience.timeLimiter(NAVIGATION_TREE_TIMEOUT).execute("LayoutCompilerContext.navigationTree") {
                navigationTreeService.getTree(retailerTokenOptional)
            }
        } catch (_: RuntimeTimeoutException) {
            navigationTreeService.getUnfilteredTree()
        }
    }
    override val sessionData by lazyWithReentrantLock { sessionDataProvider.getOrThrow() }
    override val requestInformation by lazyWithReentrantLock { actionScopedRequestInformation.getOrThrow() }
    override val isApparelRetailer by lazyWithReentrantLock {
        retailerTokenOptional != null && apparelRetailerDefinition.isApparelRetailer(retailerToken)
    }
    override val retailer: LayoutRetailer? by lazyWithReentrantLock {
        layoutRetailerProvider.getIfInScope()
    }

    override val userEmailAddress: String?
        get() = retailer?.emailAddress
    override val isMultiUserRetailer: Boolean by lazyWithReentrantLock {
        retailerTokenOptional?.let { token ->
            transactor.callReplicaReadOnly { session ->
                AccountUserQueries.retailerHasActiveSubUsers(session = session, retailerToken = token)
            }
        } ?: false
    }

    override val localeKey = localeKeyProvider.get()
    override val zipCodeProtectedBrands by lazyWithReentrantLock {
        retailerTokenOptional?.let { retailerZipCodeProtector.getBrands(it) } ?: setOf()
    }
    override val brandExclusionRules by lazyWithReentrantLock {
        brandExclusionRuleFactories.createRulesForRetailer(retailerTokenOptional)
    }

    override val layoutCompilerName: String
        get() = layoutCompiler!!::class.simpleName!!

    override val badgeRenderingConfig: LegacyRenderingConfig
        get() = layoutCompiler!!.badgeRenderingConfig(this)

    override fun getLayoutCalculator(): LayoutCalculator {
        return layoutCompiler!!.getLayoutCalculator()
    }
}
