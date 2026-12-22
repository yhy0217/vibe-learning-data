package com.faire.catalogs.category_tree.persistence.entities

import com.faire.categories.CategoryTreeNodeBrandEvent
import com.faire.category.FaireCategoryTreeProvider.Companion.FAIRE_CATEGORY_TREE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "category_tree_node_brands")
class DbCatalogCategoryTreeNodeBrand :
    DbTimestampedEntity(),
    DbEntity,
    PublishableEntity<CategoryTreeNodeBrandEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogCategoryTreeNodeBrand>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column(name = "category_tree_node_token")
    lateinit var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "category_tree_node_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var categoryTreeNode: DbCatalogCategoryTreeNode? = null
        protected set

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    var deleted: Boolean = false

    @Column
    var estimatedProductCount: Long = 0L

    override fun getEvent(wireAdapter: WireAdapter): CategoryTreeNodeBrandEvent {
        return CategoryTreeNodeBrandEvent(
            brandToken = brandToken,
            categoryTreeNodeToken = categoryTreeNodeToken,
            categoryTreeName = FAIRE_CATEGORY_TREE,
            categoryTreeNodePathIdentifier = checkNotNull(categoryTreeNode).pathIdentifier,
            deleted = deleted,
            estimatedProductCount = estimatedProductCount,
            version = version,
            createdAt = createdAt,
        )
    }

    companion object {
        fun create(
            brandToken: Token<BRAND>,
            categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
            estimatedProductCount: Long,
        ): DbCatalogCategoryTreeNodeBrand {
            return DbCatalogCategoryTreeNodeBrand().apply {
                this.id = Id.generate()
                this.brandToken = brandToken
                this.categoryTreeNodeToken = categoryTreeNodeToken
                this.estimatedProductCount = estimatedProductCount
            }
        }
    }
}
