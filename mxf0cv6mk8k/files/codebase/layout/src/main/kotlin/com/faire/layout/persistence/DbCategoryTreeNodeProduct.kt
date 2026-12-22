package com.faire.layout.persistence

import com.faire.catalogs.categories.CategoryTreeNodeProductEvent
import com.faire.category.FaireCategoryTreeProvider.Companion.FAIRE_CATEGORY_TREE
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.layout.persistence.DbCategoryTreeNodeProduct.CategoryTreeNodeProductId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "category_tree_node_products")
internal class DbCategoryTreeNodeProduct :
    DbEntity,
    DbReplicatedEntity<CategoryTreeNodeProductEvent>,
    DbCompositeKeyEntity<CategoryTreeNodeProductId, DbCategoryTreeNodeProduct> {
    @Embeddable
    data class CategoryTreeNodeProductId(
        @Column(name = "category_tree_node_token", updatable = false, nullable = false)
        var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,

        @Column(name = "product_token", updatable = false, nullable = false)
        var productToken: Token<PRODUCT>,

        @Column(nullable = false)
        var categoryTreeNodePathIdentifier: String,
    ) : CompositeId<DbCategoryTreeNodeProduct> {
        override val id: Id<DbCategoryTreeNodeProduct>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: CategoryTreeNodeProductId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    var product: DbProduct? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_tree_node_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var categoryTreeNode: DbCategoryTreeNode? = null

    @Column(name = "category_tree_name", updatable = false, nullable = false)
    lateinit var categoryTreeName: String
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    override fun sync(event: CategoryTreeNodeProductEvent) {
        categoryTreeName = FAIRE_CATEGORY_TREE
        deleted = event.deleted
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: CategoryTreeNodeProductEvent) {
        this.cid = CategoryTreeNodeProductId(
            categoryTreeNodeToken = event.categoryTreeNodeToken,
            productToken = event.productToken,
            categoryTreeNodePathIdentifier = event.categoryTreeNodePathIdentifier,
        )
    }
}
