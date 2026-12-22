package com.faire.layout.homepage.market_specials_based_recommenders

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculator
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.LocaleKey
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.brands.BrandExclusionRule
import io.mockk.mockk

internal class MarketHeroBannerTestLayoutCalculatorContext(
    retailerToken: Token<RETAILER>,
) : LayoutCalculatorContext() {
    override val retailer: LayoutRetailer = LayoutRetailer()
    override val isApparelRetailer: Boolean = false
    override val daysFromRetailerSignUp: Int = 0
    override val retailerPreSignUpActivity: RetailerPreSignUpActivity? = null

    init {
        setRetailerToken(retailerToken)
    }
}

internal class MarketHeroBannerTestLayoutCompilerContext(
    override val retailerTokenOptional: Token<RETAILER>?,
) : LayoutCompilerContext() {
    override val categoryTree: CategoryTree = mockk(relaxed = true)
    override val navigationTree: CategoryTree = mockk(relaxed = true)
    override val sessionData: SessionData = mockk(relaxed = true)
    override val requestInformation: RequestInformation = mockk(relaxed = true)
    override val isApparelRetailer: Boolean = false
    override val retailer: LayoutRetailer = LayoutRetailer()
    override val localeKey: LocaleKey = LocaleKey.ENGLISH
    override val zipCodeProtectedBrands: Set<Token<BRAND>> = setOf()
    override val brandExclusionRules: Set<BrandExclusionRule> = setOf()
    override val layoutCompilerName: String = "test-layout-compiler"
    override val badgeRenderingConfig: LegacyRenderingConfig = mockk(relaxed = true)
    override val userEmailAddress: String? = null
    override val isMultiUserRetailer: Boolean = false

    override fun getLayoutCalculator(): LayoutCalculator = mockk(relaxed = true)
}
