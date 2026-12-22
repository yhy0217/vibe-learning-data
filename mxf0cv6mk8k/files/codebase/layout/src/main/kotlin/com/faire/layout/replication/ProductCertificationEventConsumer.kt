package com.faire.layout.replication

import com.faire.core.event.ReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProductCertification
import com.faire.layout.persistence.ProductCertificationQueries
import com.faire.persistence.ReadSession
import com.faire.products.ProductCertificationEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ProductCertificationEventConsumer @Inject constructor() :
    ReplicatedEntityEventConsumer<DbProductCertification, ProductCertificationEvent>() {
    override fun getEntityOrNull(
        session: ReadSession,
        event: ProductCertificationEvent,
    ): DbProductCertification? {
        return ProductCertificationQueries.findByTokenOrNull(session, event.token)
    }
}
