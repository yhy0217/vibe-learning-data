package com.faire.catalogs.category_tree.persistence.entities

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.taxonomy.CategoryTreeNodeTaxonomyTypeEvent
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
@Table(name = "category_tree_node_taxonomy_types")
class DbCatalogCategoryTreeNodeTaxonomyType : DbReplicatedEntity<CategoryTreeNodeTaxonomyTypeEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogCategoryTreeNodeTaxonomyType>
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

    @Column(name = "taxonomy_type_token", updatable = false, nullable = false)
    lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomy_type_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var taxonomyType: DbCatalogTaxonomyType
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
        categoryTreeNodeToken = event.categoryTreeNodeToken
        taxonomyTypeToken = event.taxonomyTypeToken
        deleted = event.deleted
    }

    override fun initialize(session: WriteSession, event: CategoryTreeNodeTaxonomyTypeEvent) {
        this.id = Id.generate()
    }
}
