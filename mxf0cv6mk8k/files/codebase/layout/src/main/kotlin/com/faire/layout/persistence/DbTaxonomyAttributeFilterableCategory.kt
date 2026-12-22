package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.taxonomy.TaxonomyAttributeFilterableCategoryEvent
import com.faire.yawn.YawnEntity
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
@Table(name = "taxonomy_attribute_filterable_categories")
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbTaxonomyAttributeFilterableCategory :
    DbEntity,
    DbReplicatedEntity<TaxonomyAttributeFilterableCategoryEvent>,
    DbCompositeKeyEntity<
        DbTaxonomyAttributeFilterableCategory.TaxonomyAttributeFilterableCategoryId,
        DbTaxonomyAttributeFilterableCategory,
        > {

    @Embeddable
    internal data class TaxonomyAttributeFilterableCategoryId(
        @Column(name = "taxonomy_attribute_token", nullable = false)
        var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,

        @Column(name = "category_tree_node_token", nullable = false)
        var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
    ) : CompositeId<DbTaxonomyAttributeFilterableCategory> {
        override val id: Id<DbTaxonomyAttributeFilterableCategory>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: TaxonomyAttributeFilterableCategoryId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var sequence: Int = 0
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "category_tree_node_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var categoryTreeNode: DbCategoryTreeNode? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var taxonomyAttribute: DbTaxonomyAttribute? = null

    override fun initialize(session: WriteSession, event: TaxonomyAttributeFilterableCategoryEvent) {
        this.cid = TaxonomyAttributeFilterableCategoryId(
            taxonomyAttributeToken = event.taxonomyAttributeToken,
            categoryTreeNodeToken = event.categoryTreeNodeToken,
        )
    }

    override fun sync(event: TaxonomyAttributeFilterableCategoryEvent) {
        sequence = event.sequence
        deleted = event.deleted
        sourceVersion = event.version
    }
}
