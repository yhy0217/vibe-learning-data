package com.faire.layout.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.stores_like_yours.StoresLikeYoursModuleData
import com.faire.layout.stores_like_yours.StoresLikeYoursPageLayoutFetcher
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@OpenForTesting
internal class GetLayoutV3StoresLikeYoursPageAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val storesLikeYoursModuleData: StoresLikeYoursModuleData,
    private val storesLikeYoursPageLayoutFetcher: StoresLikeYoursPageLayoutFetcher,
) : WebAction {
    @Get("/api/v3/layout/stores-like-yours")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    fun apiStoresLikeYoursPageSDUI(): ViewLayout {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: throw notFound()
        if (!storesLikeYoursModuleData.isInTreatment(retailerSessionData)) throw notFound()

        return storesLikeYoursPageLayoutFetcher.getPage(retailerSessionData.retailerToken)
    }
}
