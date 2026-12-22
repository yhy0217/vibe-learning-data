package com.faire.carts.persistence

import com.faire.categories.CategoryTreeNodeBrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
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
internal data class CategoryTreeNodeBrandId(
    @Column(nullable = false, updatable = false)
    var brandToken: Token<BRAND>,

    @Column(nullable = false, updatable = false)
    var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,

    @Transient
    override val id: Id<DbCategoryTreeNodeBrand> = Id.of(0),
) : CompositeId<DbCategoryTreeNodeBrand>

@YawnEntity
@Entity
@Table(name = "category_tree_node_brands")
internal class DbCategoryTreeNodeBrand :
    DbEntity,
    DbReplicatedEntity<CategoryTreeNodeBrandEvent>,
    DbCompositeKeyEntity<CategoryTreeNodeBrandId, DbCategoryTreeNodeBrand> {
    @EmbeddedId
    override lateinit var cid: CategoryTreeNodeBrandId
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

    override fun sync(event: CategoryTreeNodeBrandEvent) {
        cid = CategoryTreeNodeBrandId(brandToken = event.brandToken, categoryTreeNodeToken = event.categoryTreeNodeToken)
        categoryTreeName = event.categoryTreeName
        categoryTreeNodePathIdentifier = event.categoryTreeNodePathIdentifier
        deleted = event.deleted
    }

    override fun initialize(session: WriteSession, event: CategoryTreeNodeBrandEvent) = Unit
}
