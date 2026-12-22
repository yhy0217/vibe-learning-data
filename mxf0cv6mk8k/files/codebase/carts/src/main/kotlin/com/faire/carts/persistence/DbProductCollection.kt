package com.faire.carts.persistence

import com.faire.carts.v2.CartProductCollection
import com.faire.carts.v2.CartProductCollectionItem
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.product.prepacks.PrepackSellabilityResolver
import com.faire.proto.data.ProductCollection
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "product_collections")
@IdClass(DbProductCollection.PrimaryKey::class)
internal class DbProductCollection internal constructor() :
    DbReplicatedEntity<ProductCollectionEvent>,
    DbExposedEntity<PREPACK> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductCollection> {
        @Column(name = "token")
        private lateinit var token: Token<PREPACK>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PREPACK>
        protected set

    @Transient
    override val id: Id<DbProductCollection> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @RecomputeCartItemIssuesOnUpdate
    @Column
    @Enumerated(EnumType.STRING)
    var state: ProductCollection.State = ProductCollection.State.DRAFT

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: ProductCollection.Type
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_collection_token")
    private val items = mutableListOf<DbProductCollectionItem>()

    @Column
    var description: String? = null
        protected set

    val isActive: Boolean
        get() = state == ProductCollection.State.PUBLISHED

    fun getAllItems(): List<DbProductCollectionItem> = items

    fun getActiveItems(): List<DbProductCollectionItem> = items.filter { it.isActive() }

    fun isSellable(): Boolean {
        val activeItems = getActiveItems()
        return PrepackSellabilityResolver.isSellable(
            items = activeItems.map { item ->
                PrepackSellabilityResolver.Item(
                    availableUnits = item.productOption?.availableUnits,
                    quantityPerPack = item.quantity,
                )
            },
            allowSalesWhenOutOfStock = activeItems.firstOrNull()?.productOption?.product?.allowSalesWhenOutOfStock == true,
        )
    }

    val isPrePack: Boolean
        get() = type == ProductCollection.Type.PREPACK

    val brandToken: Token<BRAND>?
        get() = items.firstOrNull()?.productOption?.product?.brandToken

    /**
     * Get this prepack product collection's structure string (ie of the form 1–2–1; S–L).
     */
    fun getPrepackStructure(): String {
        check(isPrePack)
        return description!!
    }

    fun prepackTokenOrNull(): Token<PREPACK>? = if (isPrePack) token else null

    override fun sync(event: ProductCollectionEvent) {
        token = event.token
        sourceVersion = event.version
        state = event.state
        type = event.type
        description = event.description
    }

    override fun syncChildEntities(session: WriteSession, event: ProductCollectionEvent) {
        session.hibernateSession()
            .createNativeQuery("DELETE FROM product_collection_items WHERE product_collection_token = :pc_token")
            .setParameter("pc_token", event.token.id)
            .executeUpdate()
        session.flush()

        items.clear()
        items.addAll(
            (event.prepackItems + event.inactivePrepackItems).map { item ->
                DbProductCollectionItem.Factory.create(session, this, item)
            },
        )
    }

    override fun initialize(session: WriteSession, event: ProductCollectionEvent) = Unit

    fun toCartProductCollection(): CartProductCollection {
        return CartProductCollection(
            token = token,
            brandToken = brandToken,
            prepackStructure = getPrepackStructure(),
            isActive = isActive,
            isSellable = isActive && isSellable(),
            allItems = getAllItems().map {
                CartProductCollectionItem(it.token, it.productOptionToken, it.quantity)
            },
            activeItems = getActiveItems().map {
                CartProductCollectionItem(it.token, it.productOptionToken, it.quantity)
            },
        )
    }
}
