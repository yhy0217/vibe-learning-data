package com.faire.layout

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.notImplemented
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculator
import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.brands.BrandExclusionRule

/**
 * This context can be used as a base with all properties throwing [NotImplementedError] when
 * accessed. You can extend this to override certain properties if needed.
 */
open class UnimplementedLayoutCompilerContext : LayoutCompilerContext() {
    override val navigationTree: CategoryTree by notImplemented()
    override val categoryTree: CategoryTree by notImplemented()
    override val retailerTokenOptional: Token<TokenType.RETAILER>? by notImplemented()
    override val sessionData: SessionData by notImplemented()
    override val requestInformation: RequestInformation by notImplemented()
    override val isApparelRetailer: Boolean by notImplemented()
    override val retailer: LayoutRetailer? by notImplemented()
    override val localeKey: LocaleKey by notImplemented()
    override val zipCodeProtectedBrands: Set<Token<TokenType.BRAND>> by notImplemented()
    override val brandExclusionRules: Set<BrandExclusionRule> by notImplemented()
    override val layoutCompilerName: String by notImplemented()
    override val badgeRenderingConfig: LegacyRenderingConfig by notImplemented()
    override val userEmailAddress: String? by notImplemented()
    override val isMultiUserRetailer: Boolean by notImplemented()

    override fun getLayoutCalculator(): LayoutCalculator {
        TODO("Not yet implemented")
    }

    fun setProduct(product: LayoutProduct?): UnimplementedLayoutCompilerContext {
        this.product = product
        return this
    }

    fun setBrand(brand: LayoutBrand?): UnimplementedLayoutCompilerContext {
        this.brand = brand
        return this
    } }
