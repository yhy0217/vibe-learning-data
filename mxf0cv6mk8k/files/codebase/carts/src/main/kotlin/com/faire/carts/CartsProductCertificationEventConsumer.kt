package com.faire.carts

import com.faire.carts.persistence.DbCartProductCertification
import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.ProductCertificationEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class CartsProductCertificationEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbCartProductCertification, ProductCertificationEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductCertificationEvent,
    ): DbCartProductCertification? {
        return ProductCertificationQueries.findByTokenOrNull(session, event.token)
    }
}
