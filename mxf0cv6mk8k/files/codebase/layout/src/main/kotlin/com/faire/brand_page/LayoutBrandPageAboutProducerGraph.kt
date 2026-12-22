package com.faire.brand_page

import com.faire.brand.about.BrandViewAboutComposite
import com.faire.brand.about.BrandViewAboutProducerGraphExecutor
import com.faire.brand_view.BrandViewAboutResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces

@TagProductArea(ProductArea.BRAND_PAGE)
@ProducerGraph
@BrandViewAboutProducerGraphExecutor
@Dependency(BrandViewAboutComposite::class)
@Dependency(LayoutBrandPageBrandProducer::class)
@Dependency(SessionDataProducer::class)
internal interface LayoutBrandPageAboutProducerGraph : Producer {
    @Produces
    fun getAbout(brandToken: Token<BRAND>): BrandViewAboutResponse
}
