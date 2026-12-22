package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.session.RequestInformation
import com.faire.layout.brand_page.BrandPageNavCarouselComposer
import com.faire.layout.brand_page.BrandPageNavigationFetcher
import com.faire.layout.brand_page.producers.GatesProducer.BrandPageGridGates
import com.faire.layout.brand_page.producers.qualifiers.RequestId
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.SearchMakerProductsRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NavCarouselProducer @Inject constructor(
    private val brandPageNavigationFetcher: BrandPageNavigationFetcher,
    private val navigationLinkResolver: SDUINavigationLinkResolver,
) : Producer {
    @Produces
    fun produces(
        gates: BrandPageGridGates,
        brandToken: Token<BRAND>,
        requestInformation: RequestInformation,
        urlFactory: UrlFactory,
        @RequestId requestId: String,
    ): NavCarousel {
        if (!gates.showNavCarousel) return NavCarousel(component = null)

        val navResponse = brandPageNavigationFetcher.getNavigation(
            brandToken = brandToken,
            clientSize = SearchMakerProductsRequest.ClientSize.MOBILE,
            selectedCategoryKey = null,
            query = null,
        )
        val component = BrandPageNavCarouselComposer.compose(
            response = navResponse,
            brandToken = brandToken,
            urlFactory = urlFactory,
            navigationLinkResolver = navigationLinkResolver,
            isMobileApp = requestInformation.isMobileApp,
            requestId = requestId,
        )

        return NavCarousel(component = component)
    }

    data class NavCarousel(val component: Component?)
}
