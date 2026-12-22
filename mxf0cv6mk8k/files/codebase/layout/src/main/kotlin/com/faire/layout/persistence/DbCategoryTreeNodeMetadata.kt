package com.faire.layout.persistence

import com.faire.categories.CategoryTreeNodeMetadataEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "category_tree_node_metadata")
internal class DbCategoryTreeNodeMetadata : DbReplicatedEntity<CategoryTreeNodeMetadataEvent> {
    @Transient
    override val id: Id<DbCategoryTreeNodeMetadata> = Id.of(0)

    @javax.persistence.Id
    @Column(name = "category_tree_node_token", nullable = false)
    lateinit var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "category_tree_node_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var categoryTreeNode: DbCategoryTreeNode

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var categoryGroup: CategoryGroup

    @Column
    var isAlcoholCategory: Boolean = false

    @Column
    var showVerticalTile: Boolean = false

    override fun sync(event: CategoryTreeNodeMetadataEvent) {
        categoryGroup = event.categoryGroup
        isAlcoholCategory = event.isAlcoholCategory
        showVerticalTile = event.showVerticalTile
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: CategoryTreeNodeMetadataEvent) {
        categoryTreeNodeToken = event.parentToken
    }
}
