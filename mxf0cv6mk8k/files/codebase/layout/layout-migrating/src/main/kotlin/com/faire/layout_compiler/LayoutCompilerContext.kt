package com.faire.layout_compiler

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.lazyWithReentrantLock
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.events.DataFetchIdentifiers
import com.faire.layout_compiler.layout_calculator.LayoutCalculator
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.localization.LocaleKey
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RetailerNuxGeo
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.brands.BrandExclusionRule
import com.squareup.wire.Message

/**
 * Context class for compiling a layout.
 *
 * Only add a field here for data that is genuinely needed across more than one [LayoutCompiler]'s
 * recommenders (e.g. session data, category tree). Data that is specific to a single compiler's
 * request type — including values derived from it — belongs on that request instead: read it via
 * [typedRequest], not as a new field/setter pair on this class.
 *
 * This context is for generic layout compiler infrastructure only. Do not add surface-specific
 * properties (home feed, search, brand page, etc.) here.
 *
 * Properties added here must be immutable for the duration of a compile: initialize them once at the
 * beginning, before any recommender runs, and never reassign them afterwards.
 */
abstract class LayoutCompilerContext {
    var requestId: String? = null
        private set

    /**
     * Boundary-minted root + service data fetch identifiers for this request.
     *
     * Nullable for backwards compatibility — only entry-points that opted into the
     * fan-out-friendly logging architecture populate it (the discover-page layout flow
     * does). Downstream consumers that need both IDs (e.g. recommenders that fan out to
     * search) should treat null as a bug and fail loudly.
     */
    var dataFetchIdentifiers: DataFetchIdentifiers? = null
        private set
    var request: Message<*, *>? = null
        private set
    var regenerateSyncIfEmpty: Boolean? = null
        private set
    var identifier: String? = null
        private set
    var secondaryIdentifier: String? = null
        private set
    var displayPage: LayoutElement.DisplayPage = LayoutElement.DisplayPage.CATEGORY_PAGE
        private set
    var platform: LayoutElement.Platform? = null
        private set
    var defaultContainerTileLimit: Int? = null
        protected set
    var parentImpressionId: String? = null
        protected set
    var pageTemplate: PageTemplate? = null
        protected set
    var product: LayoutProduct? = null
        protected set
    var brand: LayoutBrand? = null
        protected set
    var pageNumber: Int? = null
        protected set
    var pageSize: Int? = null
        protected set
    var catalogPageNumber: Long? = null
        protected set
    var catalogPageSize: Long? = null
        protected set
    var catalogTotalResults: Long? = null
        protected set
    var catalogPageCount: Long? = null
        protected set
    var catalogCachedRequestId: String? = null
        protected set
    var layoutCompiler: LayoutCompiler<*>? = null
        protected set

    /**
     * When true, LayoutElementRecommender.convert() will wrap LayoutElements in Components
     * using the layoutElement oneof field instead of converting to SDUI components.
     * This allows old code paths that need LayoutElements to extract them losslessly.
     */
    var convertToLegacyLayoutElementComponents: Boolean = false
        protected set

    var loggedOutGoogleStoreType: String? = null
        private set

    var loggedOutNuxGeo: RetailerNuxGeo? = null
        private set

    val retailerToken: Token<RETAILER> by lazyWithReentrantLock {
        retailerTokenOptional ?: throw IllegalStateException("Retailer token is required")
    }

    abstract val retailerTokenOptional: Token<RETAILER>?

    /**
     * The category tree contains only the category nodes that should be shown to the retailer.
     */
    abstract val categoryTree: CategoryTree

    /**
     * The navigation tree contains only the navigation nodes that should be shown to the retailer.
     * This is different from the category tree. Usually containing both category and non-category nodes.
     */
    abstract val navigationTree: CategoryTree
    abstract val sessionData: SessionData
    abstract val requestInformation: RequestInformation
    abstract val isApparelRetailer: Boolean
    abstract val retailer: LayoutRetailer?
    abstract val localeKey: LocaleKey
    abstract val zipCodeProtectedBrands: Set<Token<BRAND>>
    abstract val brandExclusionRules: Set<BrandExclusionRule>
    abstract val layoutCompilerName: String
    abstract val badgeRenderingConfig: LegacyRenderingConfig
    abstract val userEmailAddress: String?
    abstract val isMultiUserRetailer: Boolean

    private val modifiedRecoveryKeys = mutableMapOf<RecommenderData, List<*>>()
    private val mutableRetrievalDebugInfoQueries = linkedSetOf<RetrievalQuery>()

    fun setRequestId(requestId: String): LayoutCompilerContext {
        this.requestId = requestId
        return this
    }

    fun setDataFetchIdentifiers(dataFetchIdentifiers: DataFetchIdentifiers?): LayoutCompilerContext {
        this.dataFetchIdentifiers = dataFetchIdentifiers
        return this
    }

    fun setRequest(request: Message<*, *>?): LayoutCompilerContext {
        this.request = request
        return this
    }

    fun setRegenerateSyncIfEmpty(forceRegenerate: Boolean): LayoutCompilerContext {
        this.regenerateSyncIfEmpty = forceRegenerate
        return this
    }

    fun setIdentifier(identifier: String): LayoutCompilerContext {
        this.identifier = identifier
        return this
    }

    fun setSecondaryIdentifier(secondaryIdentifier: String?): LayoutCompilerContext {
        this.secondaryIdentifier = secondaryIdentifier
        return this
    }

    fun setDisplayPage(displayPage: LayoutElement.DisplayPage): LayoutCompilerContext {
        this.displayPage = displayPage
        return this
    }

    fun setPlatform(platform: LayoutElement.Platform): LayoutCompilerContext {
        this.platform = platform
        return this
    }

    fun setDefaultContainerTileLimit(defaultContainerTileLimit: Int?): LayoutCompilerContext {
        this.defaultContainerTileLimit = defaultContainerTileLimit
        return this
    }

    fun setPageTemplate(pageTemplate: PageTemplate?): LayoutCompilerContext {
        this.pageTemplate = pageTemplate
        return this
    }

    fun withParentImpressionId(parentImpressionId: String?): LayoutCompilerContext {
        this.parentImpressionId = parentImpressionId
        return this
    }

    fun setPageNumber(pageNumber: Int?): LayoutCompilerContext {
        this.pageNumber = pageNumber
        return this
    }

    fun setPageSize(pageSize: Int?): LayoutCompilerContext {
        this.pageSize = pageSize
        return this
    }

    fun setCatalogPagination(
        pageNumber: Long,
        pageSize: Long,
        totalResults: Long,
        pageCount: Long,
        cachedRequestId: String?,
    ): LayoutCompilerContext {
        this.catalogPageNumber = pageNumber
        this.catalogPageSize = pageSize
        this.catalogTotalResults = totalResults
        this.catalogPageCount = pageCount
        this.catalogCachedRequestId = cachedRequestId
        return this
    }

    fun setLayoutCompiler(layoutCompiler: LayoutCompiler<*>): LayoutCompilerContext {
        this.layoutCompiler = layoutCompiler
        return this
    }

    fun setLayoutProduct(product: LayoutProduct): LayoutCompilerContext {
        this.product = product
        return this
    }

    fun setLayoutBrand(brand: LayoutBrand): LayoutCompilerContext {
        this.brand = brand
        return this
    }

    fun setConvertToLegacyLayoutElementComponents(convertToLegacyLayoutElementComponents: Boolean): LayoutCompilerContext {
        this.convertToLegacyLayoutElementComponents = convertToLegacyLayoutElementComponents
        return this
    }

    fun setLoggedOutGoogleStoreType(storeType: String): LayoutCompilerContext {
        this.loggedOutGoogleStoreType = storeType
        return this
    }

    fun setLoggedOutNuxGeo(geo: RetailerNuxGeo): LayoutCompilerContext {
        this.loggedOutNuxGeo = geo
        return this
    }

    val recommenderByClassName by lazy {
        val identifierBasedRecommenders = layoutCompiler?.identifierBasedRecommenders ?: listOf()
        val globalRecommenders = layoutCompiler?.globalRecommenders ?: listOf()
        val producerBasedRecommenders = layoutCompiler?.producerBasedRecommenders ?: listOf()

        (identifierBasedRecommenders + globalRecommenders + producerBasedRecommenders)
            .associateBy { it.getRecommenderClassName() } +
            identifierBasedRecommenders
                .filter { it.recommenderClassNameOverride() != null }
                .associateBy { it::class.simpleName }
    }

    abstract fun getLayoutCalculator(): LayoutCalculator

    fun <T> setModifiedRecoveryKeys(recommenderData: RecommenderData, keys: List<T>) {
        modifiedRecoveryKeys[recommenderData] = keys
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> getEffectiveRecoveryKeys(recommenderData: WithTileRecoveryKeys<T>): List<T> {
        return (modifiedRecoveryKeys[recommenderData as RecommenderData] as? List<T>) ?: recommenderData.recoveryKeys
    }

    /**
     * Retrieval debug info accumulated across every recommender that fetched some this compile,
     * de-duped, read back by [LayoutCompiler.getSDUIFilteredComponents] once compilation finishes.
     * Accumulating rather than overwriting matters once a compiler's page template has more than
     * one recommender independently fetching debug info (e.g. multiple carousels each doing their
     * own RPC): each reports its own via [addRetrievalDebugInfoQueries] without clobbering the rest.
     */
    val retrievalDebugInfoQueries: List<RetrievalQuery>
        get() = mutableRetrievalDebugInfoQueries.toList()

    fun addRetrievalDebugInfoQueries(queries: List<RetrievalQuery>) {
        mutableRetrievalDebugInfoQueries.addAll(queries)
    }
}

/**
 * Type-safe accessor for [LayoutCompilerContext.request], scoped to the [REQUEST] type of the
 * [LayoutCompiler] currently compiling. Recommenders that need page-specific data should read it
 * off the typed request here rather than adding a dedicated field to [LayoutCompilerContext].
 */
inline fun <reified REQUEST : Message<REQUEST, *>> LayoutCompilerContext.typedRequest(): REQUEST? =
    request as? REQUEST
