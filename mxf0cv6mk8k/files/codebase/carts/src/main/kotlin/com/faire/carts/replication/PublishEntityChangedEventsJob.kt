package com.faire.carts.replication

import com.faire.carts.issues.auto_resolution.MarkAutoResolutionAsDeletableJob
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapToSet
import com.faire.core.event.EntityChangedEventJob
import com.faire.core.event.EntityDescriptor
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.PrimaryKeySerializer
import com.faire.persistence.SerializablePrimaryKeyToken
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.getTableName
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Bumps the entity version so that we emit an event for the entity.
 */
internal data class PublishEntityChangedEventsJob(
    val brandCartTokens: Set<Token<BRAND_CART>>,
    val entityChangedAt: DateTime,
) : MqJob

@Singleton
@TagProductArea(ProductArea.CART)
internal class PublishEntityChangedEventsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val primaryKeySerializer: PrimaryKeySerializer,
) : JobHandler<PublishEntityChangedEventsJob> {
    override fun handle(job: PublishEntityChangedEventsJob): JobRun {
        val brandCartTableName = DbBrandCart::class.getTableName()!!
        val cartItemTableName = DbCartItem::class.getTableName()!!
        val entityChangedEventJobs = transactor.callPrimary { session ->
            val brandCartTokenChunks = job.brandCartTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            val brandCartEntityChangedEventJobs = brandCartTokenChunks.map { chunk ->
                val brandCartInfo = session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                    addIn(brandCarts.token, chunk)
                    project(
                        PublishEntityChangedEventsJobHandler_BrandCartIdTokenAndVersionProjection.create(
                            id = brandCarts.id,
                            token = brandCarts.token,
                            version = brandCarts.version,
                        ),
                    )
                }.list()

                EntityChangedEventJob(
                    entityDescriptors = brandCartInfo.mapToSet { dbEntity ->
                        EntityDescriptor(
                            id = dbEntity.id,
                            version = dbEntity.version,
                            serializedPrimaryKey = primaryKeySerializer.serialize(
                                key = SerializablePrimaryKeyToken<DbBrandCart, BRAND_CART>(dbEntity.token),
                            ),
                        )
                    },
                    entityTableName = brandCartTableName,
                    entityChangedAt = job.entityChangedAt,
                    sourceDatabaseType = session.databaseType,
                    sourceCustomTransactorId = session.customTransactorId,
                )
            }

            val cartItemsInfoChunks = brandCartTokenChunks.map { chunk ->
                session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                    val brandCarts = join(cartItems.brandCart)
                    addIn(brandCarts.token, chunk)
                    project(
                        PublishEntityChangedEventsJobHandler_CartItemIdTokenAndVersionProjection.create(
                            id = cartItems.id,
                            token = cartItems.token,
                            version = cartItems.version,
                        ),
                    )
                }.list()
            }

            // set cart item issue resolution records as deletable when checked out
            val markAutoResolutionAsDeletableJobs = cartItemsInfoChunks.flatMap { cartItemsInfos ->
                cartItemsInfos.map { MarkAutoResolutionAsDeletableJob(it.token) }
            }

            jobPublisher.publishInBatch(markAutoResolutionAsDeletableJobs)

            val cartItemsEntityChangedEventJobs = cartItemsInfoChunks.map { chunk ->
                chunk.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).map { idTokenAndVersions ->
                    EntityChangedEventJob(
                        entityDescriptors = idTokenAndVersions.mapToSet { idTokenAndVersion ->
                            EntityDescriptor(
                                id = idTokenAndVersion.id,
                                version = idTokenAndVersion.version,
                                serializedPrimaryKey = primaryKeySerializer.serialize(
                                    key = SerializablePrimaryKeyToken<DbCartItem, CART_ITEM>(idTokenAndVersion.token),
                                ),
                            )
                        },
                        entityTableName = cartItemTableName,
                        entityChangedAt = job.entityChangedAt,
                        sourceDatabaseType = session.databaseType,
                        sourceCustomTransactorId = session.customTransactorId,
                    )
                }
            }.flatten()

            brandCartEntityChangedEventJobs + cartItemsEntityChangedEventJobs
        }

        jobPublisher.publishInBatch(entityChangedEventJobs)
        return JobRun.done()
    }

    @YawnProjection
    data class BrandCartIdTokenAndVersion(
        val id: Id<DbBrandCart>,
        val token: Token<BRAND_CART>,
        val version: Long,
    )

    @YawnProjection
    data class CartItemIdTokenAndVersion(
        val id: Id<DbCartItem>,
        val token: Token<CART_ITEM>,
        val version: Long,
    )
}
