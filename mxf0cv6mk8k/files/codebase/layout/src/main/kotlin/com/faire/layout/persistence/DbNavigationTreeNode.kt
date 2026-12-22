package com.faire.layout.persistence

import com.faire.categories.navigations.NavigationTreeNodeEvent
import com.faire.categories.navigations.NavigationTreeNodeLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.NAVIGATION_TREE_NODE
import com.faire.common.mapToSet
import com.faire.core.event.DbReplicatedEntity
import com.faire.layout.persistence.DbCategoryTreeNode.DbLocalizedData
import com.faire.localization.LocaleKey
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.AlgotorialTrigger
import com.faire.proto.data.Image
import com.faire.proto.data.NavigationCatNavFilter
import com.faire.proto.data.NavigationTreeNode
import com.faire.yawn.YawnEntity
import javax.persistence.CascadeType
import javax.persistence.CollectionTable
import javax.persistence.Column
import javax.persistence.ElementCollection
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "navigation_tree_nodes")
internal class DbNavigationTreeNode :
    DbReplicatedEntity<NavigationTreeNodeEvent>,
    DbExposedEntity<NAVIGATION_TREE_NODE> {
    override val id: Id<DbNavigationTreeNode>
        get() = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<NAVIGATION_TREE_NODE>
        protected set

    @Column(name = "parent_category_node_token")
    var parentCategoryNodeToken: Token<CATEGORY_TREE_NODE>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "parent_category_node_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var parentCategoryNode: DbCategoryTreeNode? = null

    @Column(name = "parent_navigation_node_token")
    var parentNavigationNodeToken: Token<NAVIGATION_TREE_NODE>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "parent_navigation_node_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var parentNavigationNode: DbNavigationTreeNode? = null

    @Column
    var active: Boolean = false

    @Column
    var deleted: Boolean = true

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var nodeContentType: NavigationTreeNode.NodeContentType

    @Column
    @Enumerated(EnumType.STRING)
    var featuredStatus: NavigationTreeNode.FeaturedStatus = NavigationTreeNode.FeaturedStatus.NOT_FEATURED

    @Column
    lateinit var pathIdentifier: String

    @Column
    var layoutOrder: Int = 0

    @Column
    var urlId: String? = null
        protected set

    @Column
    lateinit var displayName: String

    @Column
    var uniqueDisplayName: String? = null

    @ElementCollection(fetch = FetchType.LAZY, targetClass = NavigationCatNavFilter.NavigationCatNavFilterKey::class)
    @CollectionTable(
        name = "navigation_catnav_filters",
        joinColumns = [JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token")],
    )
    @Column(name = "navigation_tree_node_filter_enum")
    @Enumerated(EnumType.STRING)
    val filters: MutableSet<NavigationCatNavFilter.NavigationCatNavFilterKey> = mutableSetOf()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "navigation_tree_node_navigation_criteria",
        joinColumns = [JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "category_navigation_criteria_token", referencedColumnName = "token")],
    )
    // Private access to prevent updates
    // Updating navigationCriteria must be done through backend DbCategoryNavigationCriteria
    // To ensure sync events are published
    private lateinit var navigationCriteria: MutableSet<DbCategoryNavigationCriteria>

    fun getNavigationCriteria(): Set<DbCategoryNavigationCriteria> {
        return navigationCriteria
    }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "navigation_tree_node_backing_categories",
        joinColumns = [JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "category_tree_node_token", referencedColumnName = "token")],
    )
    /**
     * The backing categories of the filter navigation node.
     * These are the categories that will be used by search to retrieve candidates.
     */
    var backingCategories: MutableSet<DbCategoryTreeNode> = mutableSetOf()

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
        name = "navigation_node_curated_brand_list",
        joinColumns = [JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token")],
    )
    @Column(name = "brand_token")
    var curatedBrandTokens: MutableSet<Token<BRAND>> = mutableSetOf()

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
        name = "navigation_tree_node_redirect_keywords",
        joinColumns = [JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token")],
    )
    /**
     * When a search request is made using one of these keywords, the user will be given the option to be redirected to
     * this node.
     */
    @Column(name = "redirect_keyword")
    var redirectKeywords: MutableSet<String> = mutableSetOf()

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
        name = "navigation_tree_node_keywords",
        joinColumns = [JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token")],
    )
    /**
     * These keywords are used for search ranking.
     */
    @Column(name = "keyword")
    var keywords: MutableSet<String> = mutableSetOf()

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "navigationTreeNode", cascade = [CascadeType.ALL], orphanRemoval = true)
    var algotorialTriggers: MutableSet<DbNavigationTreeNodeAlgotorialTrigger> = mutableSetOf()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "navigation_tree_node_images",
        joinColumns = [JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token")],
    )
    var images = mutableSetOf<DbLayoutImage>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token")
    var localizedData = mutableListOf<DbLocalizedData>()

    override fun sync(event: NavigationTreeNodeEvent) {
        parentCategoryNodeToken = event.parentCategoryNodeToken
        parentNavigationNodeToken = event.parentNavigationNodeToken
        active = event.active
        deleted = event.deleted
        pathIdentifier = event.pathIdentifier
        layoutOrder = event.layoutOrder
        urlId = event.urlId
        displayName = event.displayName
        uniqueDisplayName = event.uniqueDisplayName
        nodeContentType = event.nodeContentType
        featuredStatus = event.featuredStatus ?: featuredStatus
        filters.clear()
        filters.addAll(event.filters)
        curatedBrandTokens = event.brandTokens?.toMutableSet() ?: mutableSetOf()
        redirectKeywords = event.redirectKeywords?.toMutableSet() ?: mutableSetOf()
        keywords = event.keywords?.toMutableSet() ?: mutableSetOf()
        sourceVersion = event.version
    }

    override fun syncChildEntities(session: WriteSession, event: NavigationTreeNodeEvent) {
        syncBackingCategories(session, event.backingCategoryTokens)
        syncAlgotorialTriggers(session, event.algotorialTriggers ?: setOf())
        syncImages(session, event.images)
    }

    private fun syncImages(session: WriteSession, eventImages: Set<Image>?) {
        // `images` was added to NavigationTreeNodeEvent later; treat null as "no change" and
        // empty set as "clear images" so producers that don't yet emit the field stay backward compatible.
        if (eventImages == null) return
        val newImages = DbLayoutImage.syncImages(session, images, eventImages)
        images.clear()
        images.addAll(newImages)
    }

    override fun initialize(session: WriteSession, event: NavigationTreeNodeEvent) {
        token = event.token
    }

    fun syncBackingCategories(session: WriteSession, backingCategoryTokens: Set<Token<CATEGORY_TREE_NODE>>?) {
        if (backingCategoryTokens.isNullOrEmpty()) return

        val dbCategoryTreeNodes = session.createYawnCriteria(DbCategoryTreeNodeTable) { row ->
            addIn(row.token, backingCategoryTokens)
        }.list()

        backingCategories = dbCategoryTreeNodes.toMutableSet()
    }

    fun syncAlgotorialTriggers(
        session: WriteSession,
        algotorialTriggersFromEvent: Set<AlgotorialTrigger.AlgotorialTriggerKey>,
    ) {
        val existingAlgotorialTriggers = algotorialTriggers.mapToSet { it.algotorialTrigger }
        val algotorialTriggersToAdd = algotorialTriggersFromEvent - existingAlgotorialTriggers
        val algotorialTriggersToRemove = existingAlgotorialTriggers - algotorialTriggersFromEvent

        algotorialTriggers.removeIf { algotorialTriggersToRemove.contains(it.algotorialTrigger) }

        val dbAlgotorialTriggersToAdd = algotorialTriggersToAdd.map { algotorialTriggerToAdd ->
            DbNavigationTreeNodeAlgotorialTrigger.create(
                session,
                algotorialTriggerToAdd,
                this,
            )
        }
        algotorialTriggers.addAll(dbAlgotorialTriggersToAdd)
    }

    @YawnEntity
    @Entity
    @Table(name = "navigation_tree_nodes_localized_data")
    internal class DbLocalizedData :
        DbReplicatedEntity<NavigationTreeNodeLocalizedDataEvent>,
        DbCompositeKeyEntity<DbLocalizedData.DbLocalizedDataId, DbLocalizedData> {
        @Embeddable
        data class DbLocalizedDataId(
            @Column(updatable = false, nullable = false)
            var localeId: LocaleKey,

            @Column(name = "navigation_tree_node_token", nullable = false)
            var navigationTreeNodeToken: Token<NAVIGATION_TREE_NODE>,
        ) : CompositeId<DbLocalizedData> {
            override val id: Id<DbLocalizedData>
                get() = Id.of(0)
        }

        @EmbeddedId
        override lateinit var cid: DbLocalizedDataId

        @Column
        @Version
        var version: Long = 0
            protected set

        @Column
        override var sourceVersion: Long = 0

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn(
            name = "navigation_tree_node_token",
            referencedColumnName = "token",
            insertable = false,
            updatable = false,
        )
        lateinit var navigationTreeNode: DbNavigationTreeNode

        @Column
        lateinit var displayName: String

        @Column
        var uniqueDisplayName: String? = null

        override fun sync(event: NavigationTreeNodeLocalizedDataEvent) {
            displayName = event.displayNameTranslation.text
            uniqueDisplayName = event.uniqueDisplayNameTranslation?.text
            sourceVersion = event.version
        }

        override fun initialize(session: WriteSession, event: NavigationTreeNodeLocalizedDataEvent) {
            cid = DbLocalizedDataId(
                localeId = event.localeKey,
                navigationTreeNodeToken = event.parentToken,
            )
        }
    }
}
