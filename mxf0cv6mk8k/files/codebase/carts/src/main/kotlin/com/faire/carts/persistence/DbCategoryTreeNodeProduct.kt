package com.faire.carts.persistence

import com.faire.catalogs.categories.CategoryTreeNodeProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class CategoryTreeNodeProductId(
    @Column(nullable = false, updatable = false)
    var productToken: Token<PRODUCT>,

    @Column(nullable = false, updatable = false)
    var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,

    @Transient
    override val id: Id<DbCategoryTreeNodeProduct> = Id.of(0),
) : CompositeId<DbCategoryTreeNodeProduct>

@YawnEntity
@Entity
@Table(name = "category_tree_node_products")
internal class DbCategoryTreeNodeProduct :
    DbEntity,
    DbReplicatedEntity<CategoryTreeNodeProductEvent>,
    DbCompositeKeyEntity<CategoryTreeNodeProductId, DbCategoryTreeNodeProduct> {
    @EmbeddedId
    override lateinit var cid: CategoryTreeNodeProductId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false, updatable = false)
    lateinit var categoryTreeName: String
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var categoryTreeNodePathIdentifier: String
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false

    override fun sync(event: CategoryTreeNodeProductEvent) {
        cid = CategoryTreeNodeProductId(
            productToken = event.productToken,
            categoryTreeNodeToken = event.categoryTreeNodeToken,
        )
        categoryTreeName = event.categoryTreeName
        categoryTreeNodePathIdentifier = event.categoryTreeNodePathIdentifier
        deleted = event.deleted
    }

    override fun initialize(session: WriteSession, event: CategoryTreeNodeProductEvent) = Unit
}
