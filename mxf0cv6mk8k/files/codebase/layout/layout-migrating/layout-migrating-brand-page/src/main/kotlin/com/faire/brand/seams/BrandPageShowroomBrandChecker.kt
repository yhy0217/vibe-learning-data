package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.BRAND

interface BrandPageShowroomBrandChecker {
    /**
     * Whether the brand gets the showroom experience.
     *
     * Semantics to reproduce (`ShowroomExperienceChecker.isShowroomBrand`): membership in the cached
     * set of all showroom brands, which is a cached snapshot rather than a live query. A brand that is not in the
     * snapshot, or an empty or unavailable snapshot, is false rather than an error.
     */
    fun isShowroomBrand(brandToken: Token<BRAND>): Boolean
}
