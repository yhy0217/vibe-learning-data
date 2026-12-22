package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.DbReplicatedEntity
import com.faire.layout.persistence.DbCategoryTreeNodeTaxonomyType.CategoryTreeNodeTaxonomyTypeId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.taxonomy.CategoryTreeNodeTaxonomyTypeEvent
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
@Table(name = "category_tree_node_taxonomy_types")
internal class DbCategoryTreeNodeTaxonomyType :
    DbReplicatedEntity<CategoryTreeNodeTaxonomyTypeEvent>,
    DbCompositeKeyEntity<CategoryTreeNodeTaxonomyTypeId, DbCategoryTreeNodeTaxonomyType> {
    @Embeddable
    data class CategoryTreeNodeTaxonomyTypeId(
        @Column(name = "category_tree_node_token", updatable = false, nullable = false)
        var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,

        @Column(name = "taxonomy_type_token", updatable = false, nullable = false)
        var taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ) : CompositeId<DbCategoryTreeNodeTaxonomyType> {
        override val id: Id<DbCategoryTreeNodeTaxonomyType>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: CategoryTreeNodeTaxonomyTypeId
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_tree_node_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    lateinit var categoryTreeNode: DbCategoryTreeNode // any missing entries should be transient due to replication lag
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomy_type_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE) // any missing entries should be transient due to replication lag
    lateinit var taxonomyType: DbTaxonomyType
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    override fun sync(event: CategoryTreeNodeTaxonomyTypeEvent) {
        deleted = event.deleted
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: CategoryTreeNodeTaxonomyTypeEvent) {
        this.cid = CategoryTreeNodeTaxonomyTypeId(event.categoryTreeNodeToken, event.taxonomyTypeToken)
    }
}
