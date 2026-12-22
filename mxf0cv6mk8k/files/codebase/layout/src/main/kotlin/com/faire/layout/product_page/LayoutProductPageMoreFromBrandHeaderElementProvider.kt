package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.persistence.BrandProductCountQueries
import com.faire.localization.StringTranslator
import com.faire.messenger.MessengerServiceClient
import com.faire.persistence.Transactor
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutProductPageMoreFromBrandHeaderElementProvider @Inject constructor(
    stringTranslator: StringTranslator,
    layoutEntitiesProvider: LayoutEntitiesProvider,
    urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    sessionDataProvider: SessionDataProvider,
    messengerServiceClient: MessengerServiceClient,
    settings: Settings,
    private val transactor: Transactor,
) : ProductPageMoreFromBrandHeaderElementProvider(
    stringTranslator = stringTranslator,
    layoutEntitiesProvider = layoutEntitiesProvider,
    urlFactoryBuilderProvider = urlFactoryBuilderProvider,
    actionScopedRequestInformation = actionScopedRequestInformation,
    sessionDataProvider = sessionDataProvider,
    messengerServiceClient = messengerServiceClient,
    settings = settings,
) {

    override fun hasBrandHiddenChat(brand: LayoutBrand): Boolean {
        // TODO: Implement once hideChat field is synced to layout service database
        return false
    }

    /**
     * Layout service implementation that uses the layout's BrandProductCountQueries with transactor.
     */
    override fun getPublishedProductsCount(brandToken: Token<BRAND>): Long? {
        return transactor.callReplicaReadOnly { session ->
            BrandProductCountQueries.getPublishedProductsCount(
                session = session,
                brandToken = brandToken,
            )
        }?.totalCount
    }
}
