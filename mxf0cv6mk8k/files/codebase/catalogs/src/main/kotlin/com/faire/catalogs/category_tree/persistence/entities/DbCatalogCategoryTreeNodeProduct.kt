package com.faire.catalogs.category_tree.persistence.entities

import com.faire.catalogs.categories.CategoryTreeNodeProductEvent
import com.faire.catalogs.persistence.entities.DbProductReference
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
@Entity
@Table(name = "category_tree_node_products")
class DbCatalogCategoryTreeNodeProduct :
    DbTimestampedEntity,
    DbEntity,
    PublishableEntity<CategoryTreeNodeProductEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogCategoryTreeNodeProduct>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "category_tree_node_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var categoryTreeNode: DbCatalogCategoryTreeNode
        protected set

    @Column(name = "category_tree_node_token")
    lateinit var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>
        protected set

    @Column(name = "product_token")
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var product: DbProductReference
        protected set

    val brandToken: Token<BRAND>
        get() = product.brandToken

    @Column
    var deleted: Boolean = false

    override fun getEvent(wireAdapter: WireAdapter): CategoryTreeNodeProductEvent {
        return CategoryTreeNodeProductEvent(
            brandToken = brandToken,
            productToken = productToken,
            categoryTreeNodeToken = categoryTreeNodeToken,
            categoryTreeName = categoryTreeNode.categoryTreeName,
            categoryTreeNodePathIdentifier = categoryTreeNode.pathIdentifier,
            deleted = deleted,
            version = version,
        )
    }

    internal constructor(
        categoryTreeNode: DbCatalogCategoryTreeNode,
        product: DbProductReference,
    ) : super() {
        this.id = Id.generate()
        this.categoryTreeNode = categoryTreeNode
        this.categoryTreeNodeToken = categoryTreeNode.token
        this.product = product
        this.productToken = product.token
    }

    @Singleton
    class Factory @Inject constructor() {
        fun link(
            session: WriteSession,
            categoryTreeNode: DbCatalogCategoryTreeNode,
            product: DbProductReference,
        ): DbCatalogCategoryTreeNodeProduct {
            return session.save(
                DbCatalogCategoryTreeNodeProduct(
                    categoryTreeNode = categoryTreeNode,
                    product = product,
                ),
            )
        }
    }
}
