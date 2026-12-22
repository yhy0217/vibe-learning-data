package com.faire.layout_compiler

import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.events.DataFetchIdentifiers
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider.Companion.GLOBAL
import com.faire.layout_compiler.events.LayoutImpressionsRecorder.ImpressionPagination
import com.faire.layout_compiler.layout_calculator.LayoutCalculator
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.ViewLayout
import com.faire.scope.LegacyRenderingConfig
import com.squareup.wire.Message
import jakarta.inject.Inject
import misk.scope.ActionScoped
import kotlin.reflect.KClass

/**
 * Compiles layout elements for a given display page.
 *
 * Recommenders are resolved from the Guice bindings registered via
 * [LayoutRecommendersModule.bindRecommendersFromSource] for the concrete compiler class.
 * No qualifier annotations are required on subclass constructors.
 */
abstract class LayoutCompiler<REQUEST>(
    private val displayPage: DisplayPage,
    private val displayPageType: DisplayPageType,
    val badgeRenderingConfig: (LayoutCompilerContext) -> LegacyRenderingConfig,
    private val viewInstanceIdentifier: (REQUEST?) -> String? = { null },
    private val containerIdentifier: (REQUEST?) -> String? = { null },
    private val regenerateSyncIfEmpty: Boolean = false,
) where REQUEST : Message<REQUEST, *> {
    @Inject
    private lateinit var contextProvider: ActionScoped<LayoutCompilerContext>

    @Inject
    private lateinit var actionScopedRequestInformation: ActionScopedOptional<RequestInformation>

    @Inject
    private lateinit var layoutCalculatorFactory: LayoutCalculator.Factory

    @Inject
    private lateinit var layoutElementsAdapter: LayoutElementsAdapter

    @Inject
    private lateinit var actionScopedLayoutCalculatorContext: ActionScoped<LayoutCalculatorContext>

    @Inject
    private lateinit var recommenderLookup: LayoutCompilerRecommendersLookup

    val identifierBasedRecommenders: List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>> by lazy {
        getIdentifierBasedRecommendersForCompiler()
    }

    val globalRecommenders: List<GlobalComponentRecommender<out RecommenderData, out RecommenderData>> by lazy {
        getGlobalRecommendersForCompiler()
    }

    val producerBasedRecommenders: List<ComponentProducerRecommender<out RecommenderData>> by lazy {
        getProducerBasedRecommendersForCompiler()
    }

    /**
     * Returns the identifier-based recommenders for this compiler. Subclasses may override
     * to provide recommenders directly (e.g. in tests using @AssistedInject).
     */
    protected open fun getIdentifierBasedRecommendersForCompiler():
        List<IdentifierBasedComponentRecommender<out RecommenderData, out RecommenderData>> =
        recommenderLookup.getIdentifierBasedRecommenders(this::class.java)

    /**
     * Returns the global recommenders for this compiler. Subclasses may override
     * to provide recommenders directly (e.g. in tests using @AssistedInject).
     */
    protected open fun getGlobalRecommendersForCompiler():
        List<GlobalComponentRecommender<out RecommenderData, out RecommenderData>> =
        recommenderLookup.getGlobalRecommenders(this::class.java)

    /**
     * Returns the producer-based recommenders for this compiler. Subclasses may override
     * to provide recommenders directly (e.g. in tests using @AssistedInject).
     */
    protected open fun getProducerBasedRecommendersForCompiler():
        List<ComponentProducerRecommender<out RecommenderData>> =
        recommenderLookup.getProducerBasedRecommenders(this::class.java)

    @get:JvmName("getLayoutCalculatorLazy")
    private val layoutCalculator by lazy {
        layoutCalculatorFactory.create(displayPage, identifierBasedRecommenders, globalRecommenders)
    }

    fun getLayoutElements(
        identifier: String = GLOBAL,
        secondaryIdentifier: String? = null,
        pageTemplate: PageTemplate? = null,
        defaultContainerTileLimit: Int? = null,
        enableSyncRegenerate: Boolean = true,
        request: REQUEST? = null,
        requestId: String? = null,
        dataFetchIdentifiers: DataFetchIdentifiers? = null,
    ): List<LayoutElement> {
        val platform = if (actionScopedRequestInformation.getOrThrow().isMobileApp) APP else Platform.WEB

        val context = contextProvider.get()
            .setLayoutCompiler(this)
            .setRequestId(requestId ?: TokenCharGenerators.SECURE.generate(25))
            .setDataFetchIdentifiers(dataFetchIdentifiers)
            .setRequest(request)
            .setIdentifier(identifier)
            .setSecondaryIdentifier(secondaryIdentifier)
            .setDisplayPage(displayPage)
            .setPlatform(platform)
            .setDefaultContainerTileLimit(defaultContainerTileLimit)
            .setRegenerateSyncIfEmpty(regenerateSyncIfEmpty && enableSyncRegenerate)
            .setPageTemplate(pageTemplate)
            .run { setAdditionalContext(context = this, request = request) }

        // make sure retailerTokenProvider is initialized
        require(context.retailerTokenOptional == context.sessionData.retailerToken)

        val layoutCalculatorContext = actionScopedLayoutCalculatorContext.get()
            .setRetailerToken(context.retailerTokenOptional)
            .setDisplayPage(displayPage)
            .setAsyncGeneration(false)

        return layoutElementsAdapter.getLayoutElements(
            context = context,
            layoutCalculatorContext = layoutCalculatorContext,
            identifierBasedRecommenders = identifierBasedRecommenders,
        )
    }

    open fun setAdditionalContext(context: LayoutCompilerContext, request: REQUEST?): LayoutCompilerContext = context

    open fun getSDUIPage(
        identifier: String,
        request: REQUEST,
        secondaryIdentifier: String? = null,
        pageTemplate: PageTemplate? = null,
        defaultContainerTileLimit: Int? = null,
        enableSyncRegenerate: Boolean = true,
        requestId: String? = null,
        dataFetchIdentifiers: DataFetchIdentifiers? = null,
    ): ViewLayout {
        val resolvedRequestId = requestId
            ?: dataFetchIdentifiers?.rootDataFetchId
            ?: TokenCharGenerators.SECURE.generate(25)
        val context = buildSDUIPageContext(
            identifier = identifier,
            request = request,
            requestId = resolvedRequestId,
            secondaryIdentifier = secondaryIdentifier,
            pageTemplate = pageTemplate,
            defaultContainerTileLimit = defaultContainerTileLimit,
            enableSyncRegenerate = enableSyncRegenerate,
            dataFetchIdentifiers = dataFetchIdentifiers,
        )
            .run { setAdditionalContext(context = this, request = request) }

        return layoutElementsAdapter.getViewLayout(
            context = context,
            layoutCalculatorContext = buildLayoutCalculatorContext(context),
        )
    }

    /**
     * FPS entry point: runs the normal compile and converts the rendered [ViewLayout] into the
     * filtered-components batch response. Impressions are recorded by the regular compile pipeline;
     * setting the context's page number and size makes the compile record with
     * [LayoutImpressionsRecorder.ImpressionPagination], so tile positions are absolute across the
     * whole feed.
     *
     * @param requestId shared across all batches of one feed session so recorded positions form a
     *   single 1..N sequence per feed; a new one is generated when null (first batch behavior).
     */
    fun getSDUIFilteredComponents(
        identifier: String,
        request: REQUEST,
        pageNumber: Int,
        pageSize: Int,
        totalResults: Int,
        requestId: String? = null,
    ): GetSDUIFilteredComponentsResponse {
        val resolvedRequestId = requestId ?: TokenCharGenerators.SECURE.generate(25)
        val pageContext = buildSDUIPageContext(
            identifier = identifier,
            request = request,
            requestId = resolvedRequestId,
        )
            .setPageNumber(pageNumber)
            .setPageSize(pageSize)
        val context = setAdditionalContext(context = pageContext, request = request)

        val viewLayout = layoutElementsAdapter.getViewLayout(
            context = context,
            layoutCalculatorContext = buildLayoutCalculatorContext(context),
        )

        return FilteredComponentsResponseConverter.convert(
            viewLayout = viewLayout,
            pageNumber = pageNumber,
            pageSize = pageSize,
            totalResults = totalResults,
            retrievalDebugInfoQueries = context.retrievalDebugInfoQueries,
        )
    }

    private fun buildSDUIPageContext(
        identifier: String,
        request: REQUEST,
        requestId: String,
        secondaryIdentifier: String? = null,
        pageTemplate: PageTemplate? = null,
        defaultContainerTileLimit: Int? = null,
        enableSyncRegenerate: Boolean = true,
        dataFetchIdentifiers: DataFetchIdentifiers? = null,
    ): LayoutCompilerContext {
        val platform = if (actionScopedRequestInformation.getOrThrow().isMobileApp) APP else Platform.WEB

        return contextProvider.get()
            .setLayoutCompiler(this)
            .setRequestId(requestId)
            .setDataFetchIdentifiers(dataFetchIdentifiers)
            .setRequest(request)
            .setIdentifier(identifier)
            .setSecondaryIdentifier(secondaryIdentifier)
            .setDisplayPage(displayPage)
            .setPlatform(platform)
            .setDefaultContainerTileLimit(defaultContainerTileLimit)
            .setRegenerateSyncIfEmpty(regenerateSyncIfEmpty && enableSyncRegenerate)
            .setPageTemplate(pageTemplate)
    }

    private fun buildLayoutCalculatorContext(context: LayoutCompilerContext): LayoutCalculatorContext {
        return actionScopedLayoutCalculatorContext.get()
            .setRetailerToken(context.retailerTokenOptional)
            .setDisplayPage(displayPage)
            .setAsyncGeneration(false)
    }

    open fun getImpressionBasePath(context: LayoutCompilerContext): String? = null

    fun getImpressionPagination(context: LayoutCompilerContext): ImpressionPagination? {
        val pageNumber = context.pageNumber ?: return null
        val pageSize = context.pageSize ?: return null
        return ImpressionPagination(pageNumber = pageNumber, pageSize = pageSize)
    }

    abstract fun getPageTemplate(context: LayoutCompilerContext): PageTemplate

    /**
     * Transforms a recommender's non-empty list of converted [Component]s before page-template
     * rendering loads them into the template source map. Not called for recommenders that produced
     * no components. Subclasses override this to apply slot-level framing, dividers, or sizing
     * without coupling shared recommenders to a specific compiler.
     */
    open fun decorateRecommenderComponents(
        context: LayoutCompilerContext,
        recommenderClass: KClass<out ComponentRecommender<*, *>>,
        components: List<Component>,
    ): List<Component> = components

    /**
     * Per-component style adjustments applied to every component rendered by the page-template path
     * (see [PageComponentStyleApplier]), keyed by the component's index within its own section's
     * component list — [PageComponentStyleApplier] invokes this once per section, so the index is
     * never a running count across the whole page. A present entry replaces that component's
     * [Component.ComponentStyle] outright — build it from [Component.toComponentStyle] and
     * `.copy(...)` to preserve or clear fields as needed.
     */
    open val componentStyleAdjustments: (List<Component>) -> Map<Int, Component.ComponentStyle?> =
        { mapOf() }

    fun getDisplayPageType(): DisplayPageType = displayPageType

    fun getViewInstanceIdentifier(context: LayoutCompilerContext): String? {
        @Suppress("UNCHECKED_CAST")
        return viewInstanceIdentifier(context.request as REQUEST?)
    }

    fun getContainerIdentifier(context: LayoutCompilerContext): String? {
        @Suppress("UNCHECKED_CAST")
        return containerIdentifier(context.request as REQUEST?)
    }

    /**
     * Generate layout elements for the given identifier.
     * If [recommendersToRefresh] is null, all recommenders will be refreshed.
     */
    open fun generateElements(
        identifier: String = GLOBAL,
        recommendersToRefresh: List<ComponentRecommender<out RecommenderData, out RecommenderData>>? = null,
        isAsyncGeneration: Boolean = true,
        retailerToken: Token<RETAILER>? = null,
    ) {
        layoutCalculator.generateLayoutElements(
            identifier = identifier,
            retailerToken = retailerToken,
            recommendersToRefresh = recommendersToRefresh,
            isAsyncGeneration = isAsyncGeneration,
        )
    }

    fun getLayoutCalculator(): LayoutCalculator {
        return layoutCalculator
    }

    /**
     * Returns the offline-generated component recommenders for this compiler.
     *
     * @param identifierBased include identifier-based recommenders (keyed per retailer/identifier)
     * @param global include global recommenders (shared across all identifiers)
     *
     * Producer-based recommenders are never included; they have no offline-generated Dynamo data.
     */
    fun getComponentRecommenders(
        identifierBased: Boolean = true,
        global: Boolean = true,
    ): List<ComponentRecommender<out RecommenderData, out RecommenderData>> {
        val result = mutableListOf<ComponentRecommender<out RecommenderData, out RecommenderData>>()
        if (identifierBased) result.addAll(identifierBasedRecommenders)
        if (global) result.addAll(globalRecommenders)
        return result
    }
}
