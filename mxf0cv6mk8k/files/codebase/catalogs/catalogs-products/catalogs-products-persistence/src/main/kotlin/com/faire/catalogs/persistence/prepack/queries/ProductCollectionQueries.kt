package com.faire.catalogs.persistence.prepack.queries

import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.TypedCriteria
import com.faire.persistence.asTypedCriteria
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.yawn.Yawn
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnSubQueryRestrictions

private val PUBLISHED_PRODUCT_COLLECTION_STATES = listOf(ProductCollection.State.PUBLISHED)

private val NON_DELETED_PRODUCT_COLLECTION_STATES = ProductCollection.State.entries -
    setOf(ProductCollection.State.DELETED, ProductCollection.State.STATE_UNKNOWN)

object ProductCollectionQueries :
    EntityWithTokenQueries<DbCatalogProductCollection, PREPACK>(DbCatalogProductCollection::class.java) {
    /**
     * Every item of this product's prepack collections in [states], with the pack it belongs to and how many units
     * of its option one pack contains.
     */
    fun prepackItemsOfProductByStates(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        states: Collection<ProductCollection.State>,
    ): List<PrepackItemOfProduct> {
        return session.createYawnProjectedCriteria(DbCatalogProductCollectionTable) { collection ->
            val items = join(collection.items)
            val productOptions = join(items._productOption)
            addEq(productOptions.productToken, productToken)
            addEq(collection.brandToken, brandToken)
            addIn(collection.state, states)
            project(
                ProductCollectionQueries_PrepackItemOfProductProjection.create(
                    state = collection.state,
                    prepackToken = collection.token,
                    optionToken = productOptions.token,
                    quantity = items.quantity,
                ),
            )
        }.list()
    }

    fun prepackItemsOfProductsByStates(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
        states: Collection<ProductCollection.State>,
    ): Map<Token<PRODUCT>, List<PrepackItemOfProduct>> {
        if (productTokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbCatalogProductCollectionTable) { collection ->
            val items = join(collection.items)
            val productOptions = join(items._productOption)
            addIn(productOptions.productToken, productTokens)
            addEq(collection.brandToken, brandToken)
            addIn(collection.state, states)
            project(
                ProductCollectionQueries_PrepackItemOfProductsProjection.create(
                    productToken = productOptions.productToken,
                    state = collection.state,
                    prepackToken = collection.token,
                    optionToken = productOptions.token,
                    quantity = items.quantity,
                ),
            )
        }.list().groupBy(
            keySelector = { it.productToken },
            valueTransform = {
                PrepackItemOfProduct(
                    state = it.state,
                    prepackToken = it.prepackToken,
                    optionToken = it.optionToken,
                    quantity = it.quantity,
                )
            },
        )
    }

    @YawnProjection
    internal data class PrepackItemOfProducts(
        val productToken: Token<PRODUCT>,
        val state: ProductCollection.State,
        val prepackToken: Token<PREPACK>,
        val optionToken: Token<PRODUCT_OPTION>,
        val quantity: Long,
    )

    @YawnProjection
    data class PrepackItemOfProduct(
        val state: ProductCollection.State,
        val prepackToken: Token<PREPACK>,
        val optionToken: Token<PRODUCT_OPTION>,
        val quantity: Long,
    )

    fun findRecentPrePacksByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        limit: Int,
    ): List<DbCatalogProductCollection> {
        return session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
            addEq(collection.brandToken, brandToken)
            addEq(collection.state, ProductCollection.State.PUBLISHED)
            orderDesc(collection.createdAt)
        }.maxResults(limit)
            .list()
    }

    fun findPrePacksByProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Collection<DbCatalogProductCollection> {
        return session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
            val items = join(collection.items)
            val productOptions = join(items._productOption)
            addIn(productOptions.productToken, productToken)
            addEq(collection.state, ProductCollection.State.PUBLISHED)
            orderAsc(collection.token)
        }.list()
            .distinctBy { it.id }
    }

    fun findPrePacksByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        states: Collection<ProductCollection.State> = PUBLISHED_PRODUCT_COLLECTION_STATES,
    ): List<DbCatalogProductCollection> {
        return productOptionTokens.asSequence()
            .chunked(PRODUCT_OPTION_CHUNK_SIZE)
            .flatMap { chunk ->
                findPrePackByOptionTokenCriteria(
                    session = session,
                    productOptionTokens = chunk,
                    states = states,
                ).list().asSequence()
            }
            .toList()
    }

    /**
     * The active item signatures for prepacks in [states] that share at least one option in [productOptionTokens].
     *
     * This intentionally returns every active item for each candidate prepack, not just the item rows that matched
     * [productOptionTokens]. Duplicate validation needs the full candidate signature so it can prove exact item equality
     * without hydrating [DbCatalogProductCollection] entities. "Active" follows prepack display semantics: items whose
     * product option is soft-deleted are omitted.
     *
     * [excludedPrepackToken] lets update paths ignore the prepack currently being validated.
     */
    fun findActiveItemSignaturesForPrepacksByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        states: Collection<ProductCollection.State>,
        excludedPrepackToken: Token<PREPACK>?,
    ): List<PrepackItemSignature> {
        if (productOptionTokens.isEmpty() || states.isEmpty()) return listOf()

        return productOptionTokens.asSequence()
            .chunked(PRODUCT_OPTION_CHUNK_SIZE)
            .flatMap { chunk ->
                findActiveItemSignaturesForPrepacksByProductOptionTokenChunk(
                    session = session,
                    productOptionTokens = chunk,
                    states = states,
                    excludedPrepackToken = excludedPrepackToken,
                ).asSequence()
            }
            .distinctBy { it.prepackItemToken }
            .toList()
    }

    private fun findActiveItemSignaturesForPrepacksByProductOptionTokenChunk(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        states: Collection<ProductCollection.State>,
        excludedPrepackToken: Token<PREPACK>?,
    ): List<PrepackItemSignature> {
        val candidatePrepackIds = Yawn.createProjectedDetachedCriteria(DbCatalogProductCollectionTable) { collections ->
            val items = join(collections.items)
            addIn(items.productOptionToken, productOptionTokens)
            addIn(collections.state, states)
            if (excludedPrepackToken != null) {
                addNotEq(collections.token, excludedPrepackToken)
            }
            project(collections.id)
        }

        return session.createYawnProjectedCriteria(DbCatalogProductCollectionTable) { collections ->
            val items = join(collections.items)
            val productOptions = join(items._productOption)
            add(YawnSubQueryRestrictions.`in`(collections.id, candidatePrepackIds))
            addNotEq(productOptions.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
            project(
                ProductCollectionQueries_PrepackItemSignatureProjection.create(
                    prepackToken = collections.token,
                    prepackItemToken = items.token,
                    productOptionToken = productOptions.token,
                    quantity = items.quantity,
                ),
            )
        }.list()
    }

    fun findPrePackByOptionTokenCriteria(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        states: Collection<ProductCollection.State> = PUBLISHED_PRODUCT_COLLECTION_STATES,
    ): TypedCriteria<DbCatalogProductCollection> {
        // Using a subquery so that the createAlias usages don't blow up the SQL statement size.
        val subquery = Yawn.createProjectedDetachedCriteria(DbCatalogProductCollectionTable) { collections ->
            val items = join(collections.items)
            if (productOptionTokens.isNotEmpty()) {
                addIn(items.productOptionToken, productOptionTokens)
            }
            addIn(collections.state, states)
            project(collections.id)
        }

        return session.createYawnCriteria(DbCatalogProductCollectionTable) { collections ->
            add(YawnSubQueryRestrictions.`in`(collections.id, subquery))
        }.asTypedCriteria()
    }

    fun findPublishedPrePacksByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Collection<DbCatalogProductCollection> {
        return findPrePacksByProductTokens(
            session = session,
            productTokens = setOf(productToken),
            states = PUBLISHED_PRODUCT_COLLECTION_STATES,
        )
    }

    fun findNonDeletedPrePacksByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Collection<DbCatalogProductCollection> {
        return findPrePacksByProductTokens(
            session = session,
            productTokens = setOf(productToken),
            states = NON_DELETED_PRODUCT_COLLECTION_STATES,
        )
    }

    fun findPrePacksByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        states: List<ProductCollection.State>,
    ): Collection<DbCatalogProductCollection> {
        return productTokens.asSequence()
            .chunked(500)
            .flatMap { productTokensChunk ->
                session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                    val items = join(collection.items)
                    val productOptions = join(items._productOption)
                    addIn(productOptions.productToken, productTokensChunk)
                    addIn(collection.state, states)
                    addNotEq(collection.state, ProductCollection.State.DELETED)
                    orderAsc(collection.token)
                }.list().asSequence()
            }
            .distinctBy { it.id }
            .toList()
    }

    fun brandOwnsAllPrepacks(
        session: ReadSession,
        brandToken: Token<BRAND>,
        prepackTokens: Collection<Token<PREPACK>>,
    ): Boolean {
        return prepackTokens.asSequence()
            .chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE) { chunk ->
                val ownedCount = session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
                    addEq(collection.brandToken, brandToken)
                    addIn(collection.token, chunk)
                }.rowCount()
                ownedCount == chunk.size.toLong()
            }
            .all { it }
    }

    fun findPrepackByTokenAndBrandTokenAndProductToken(
        session: ReadSession,
        token: Token<PREPACK>,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductCollection? {
        return session.createYawnCriteria(DbCatalogProductCollectionTable) { collection ->
            val items = join(collection.items)
            val productOptions = join(items._productOption)
            addEq(collection.token, token)
            addEq(productOptions.productToken, productToken)
            addEq(collection.brandToken, brandToken)
            addNotEq(collection.state, ProductCollection.State.DELETED)
        }.uniqueResult()
    }

    /**
     * Lightweight projection of a prepack item row used to compare prepack contents without loading full entities.
     *
     * [prepackItemToken] identifies the physical item row so callers can dedupe chunked candidate queries without
     * collapsing legitimately repeated `(productOptionToken, quantity)` signatures.
     */
    @YawnProjection
    data class PrepackItemSignature(
        val prepackToken: Token<PREPACK>,
        val prepackItemToken: Token<PREPACK_ITEM>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val quantity: Long,
    )

    private const val PRODUCT_OPTION_CHUNK_SIZE: Int = 100
}
