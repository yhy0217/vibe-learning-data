package com.faire.carts

import com.faire.carts.persistence.DbCartItem
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartItemsEntityListener @Inject internal constructor() :
    PostInsertEventListener, PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbCartItem = (event.entity as? DbCartItem) ?: return
        val dbCart = dbCartItem.cart
        dbCart.updatedAt = maxOf(dbCart.updatedAt, dbCartItem.updatedAt)
    }

    override fun onPostInsert(event: PostInsertEvent) {
        val dbCartItem = (event.entity as? DbCartItem) ?: return
        val dbCart = dbCartItem.cart
        dbCart.updatedAt = maxOf(dbCart.updatedAt, dbCartItem.updatedAt)
    }
}
