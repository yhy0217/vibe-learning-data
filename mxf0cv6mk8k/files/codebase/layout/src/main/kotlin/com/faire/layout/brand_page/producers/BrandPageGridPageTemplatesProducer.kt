package com.faire.layout.brand_page.producers

import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.brand_page.BrandPageGridPageTemplates
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPageGridPageTemplatesProducer @Inject constructor(
    private val pageTemplatesResolver: BrandPageGridPageTemplatesResolver,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData, requestInformation: RequestInformation): BrandPageGridPageTemplates =
        pageTemplatesResolver.resolve(sessionData = sessionData, requestInformation = requestInformation)
}
