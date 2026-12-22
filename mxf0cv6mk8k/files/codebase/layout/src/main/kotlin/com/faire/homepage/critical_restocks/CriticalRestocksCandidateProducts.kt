package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand

internal data class CriticalRestocksCandidateProducts(val products: List<LayoutProduct>)

internal data class CriticalRestocksCandidateBrands(val brands: Map<Token<BRAND>, LayoutBrand>)
