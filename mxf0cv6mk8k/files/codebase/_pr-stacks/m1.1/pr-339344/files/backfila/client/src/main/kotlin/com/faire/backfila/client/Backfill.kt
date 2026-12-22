package com.faire.backfila.client

import com.faire.persistence.DbEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.TypedCriteria
import com.google.inject.TypeLiteral
import com.squareup.moshi.Types
import java.lang.reflect.ParameterizedType
import kotlin.reflect.KClass

/**
 * Implement this for each or your backfills. Install with your [BackfilaModule].
 */
abstract class Backfill<E : DbEntity, Pkey : Any, Param : Any> : app.cash.backfila.client.Backfill {
    private val entityClass: KClass<E>
    val pkeyClass: KClass<Pkey>

  /*
   * Extract the type parameters from the subtype's generic declaration. This uses Guice magic to
   * read the first ("E") and second ("Pkey") type parameters.
   */
    init {
        // Like MyBackfill.
        val thisType = TypeLiteral.get(this::class.java)

        // Like Backfill<MyEntity, Id<MyEntity>.
        val supertype = thisType.getSupertype(Backfill::class.java).type as ParameterizedType

        // Like MyEntity.
        @Suppress("UNCHECKED_CAST")
        entityClass = (Types.getRawType(supertype.actualTypeArguments[0]) as Class<E>).kotlin

        // Like Id.
        @Suppress("UNCHECKED_CAST")
        pkeyClass = (Types.getRawType(supertype.actualTypeArguments[1]) as Class<Pkey>).kotlin
    }

    /** Allow overriding entity type based on parameters to support generic backfills. */
    open fun entityClass(config: BaseBackfillConfig<Param>): Class<E> {
        return entityClass.java
    }

    /**
     * Returns a partition provider that is used for database connectivity.
     */
    abstract fun partitionProvider(): PartitionProvider

    /**
     * Criteria that filters which records are selected to backfill from the table.
     *
     * This must return a new instance of Query in every invocation.
     */
    abstract fun backfillCriteria(session: ReadSession, config: BackfillConfig<Param>): TypedCriteria<E>

    /**
     * The name of the column that the backfill is keyed off of. Usually the primary key of the table.
     * Column must be unique and define an ordering.
     */
    open fun primaryKeyName(): String = "id"

    /**
     * The SQL column name used when computing bounding ranges via native SQL.
     * Defaults to [primaryKeyName]. Override when the column depends on backfill parameters.
     */
    open fun primaryKeyName(config: BaseBackfillConfig<Param>): String = primaryKeyName()

    /**
     * The name of the hibernate property that the backfill is keyed off of.
     * Separate from primaryKeyName() as the casing is usually different.
     */
    open fun primaryKeyHibernateName(): String = "id"

    /**
     * The Hibernate property name used when querying and projecting the backfill primary key.
     * Defaults to [primaryKeyHibernateName]. Override when the property depends on backfill parameters.
     */
    open fun primaryKeyHibernateName(config: BaseBackfillConfig<Param>): String = primaryKeyHibernateName()

    @Deprecated("Use a data class generic argument")
    open fun parameters(): List<BackfillParameter> = listOf()

    /**
     * Override this and throw an exception to prevent the backfill from being created.
     * This is also a good place to do any prep work before batches are run.
     * Parameters returned here are added to the backfill for all subsequent calls.
     */
    open fun validate(config: BaseBackfillConfig<Param>): CreateBackfillConfig = CreateBackfillConfig()

    /**
     * Called for each batch of matching records.
     * Override in a backfill to process all records in a batch.
     */
    abstract fun runBatch(keys: @JvmSuppressWildcards List<Pkey>, config: BackfillConfig<Param>)
}
