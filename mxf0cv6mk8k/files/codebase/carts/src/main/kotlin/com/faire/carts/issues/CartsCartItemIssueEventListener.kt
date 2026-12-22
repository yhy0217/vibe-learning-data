@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.carts.issues

import com.faire.carts.persistence.DbBrand
import com.faire.carts.persistence.DbBrandCustomer
import com.faire.carts.persistence.DbProduct
import com.faire.carts.persistence.DbProductBasedCollectionPromo
import com.faire.carts.persistence.DbProductCollection
import com.faire.carts.persistence.DbProductCollectionItem
import com.faire.carts.persistence.DbProductCustomization
import com.faire.carts.persistence.DbProductCustomizationAdditionalChargeAmount
import com.faire.carts.persistence.DbProductOption
import com.faire.carts.persistence.DbProductOptionInventoryUnit
import com.faire.carts.persistence.DbProductOptionPrice
import com.faire.carts.persistence.DbProductTesterPrice
import com.faire.carts.persistence.DbRestrictedGeo
import com.faire.carts.persistence.DbRetailer
import com.faire.carts.persistence.DbShopPreferences
import com.faire.carts.persistence.DbUser
import com.faire.carts.persistence.RecomputeCartItemIssuesOnUpdate
import com.faire.core.jobqueue.JobPublisher
import com.faire.metrics.MetricsClient
import com.faire.metrics.SafeMetricLabel
import com.faire.metrics.SnakeCaseSimpleClassNameMetricLabel
import com.faire.persistence.DbEntity
import com.faire.persistence.getNewPropertyValue
import com.faire.persistence.getOldPropertyValue
import com.faire.persistence.haveColumnsChanged
import com.faire.persistence.utils.AnnotatedFieldsComputer
import com.faire.products.inventory.InventoryQuantity
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostDeleteEvent
import org.hibernate.event.spi.PostDeleteEventListener
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister
import org.joda.money.CurrencyUnit
import kotlin.reflect.KClass

private const val JOB_PUBLISHED = "faire.carts.identify_stale_job"

@Singleton
internal class CartsCartItemIssueEventListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
    private val metricsClient: MetricsClient,
) : PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {
    private val fieldsComputer = AnnotatedFieldsComputer(RecomputeCartItemIssuesOnUpdate::class)

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister?): Boolean = false

    override fun onPostInsert(event: PostInsertEvent?) {
        if (event == null) return
        val jobPublisher = jobPublisherProvider.get()

        when (val entity = event.entity) {
            is DbProductOptionPrice -> {
                jobPublisher.publish(
                    IdentifyStaleCartItemsJob(
                        productOptionToken = entity.productOption.token,
                        triggerSource = CartItemIssueTriggerSource.PRICE,
                        priceChange = CartItemIssuePriceChange(entity.priceRegion, null, entity.toShadowPriceRow()),
                    ),
                )
                incMetricInsert(entity::class)
            }
            is DbProductOptionInventoryUnit -> {
                jobPublisher.publish(
                    IdentifyStaleCartItemsJob(
                        productOptionToken = entity.productOptionToken,
                        ignoreStalenessCheck = true,
                        triggerSource = CartItemIssueTriggerSource.INVENTORY,
                        inventoryChange = CartItemIssueInventoryChange(null, entity.availableUnits.getQuantityOrNull()),
                    ),
                )
                incMetricInsert(entity::class)
            }
            is DbRestrictedGeo -> {
                jobPublisher.publish(
                    IdentifyStaleCartItemsJob(brandToken = entity.brand.token),
                )
                incMetricInsert(entity::class)
            }
            is DbProductCustomization -> {
                jobPublisher.publish(IdentifyStaleCartItemsJob(productToken = entity.product.token))
                incMetricInsert(entity::class)
            }
            is DbProductCustomizationAdditionalChargeAmount -> {
                jobPublisher.publish(IdentifyStaleCartItemsJob(productToken = entity.productCustomization.product.token))
                incMetricInsert(entity::class)
            }
            is DbProductCollectionItem -> {
                jobPublisher.publish(IdentifyStaleCartItemsJob(productCollectionToken = entity.productCollection.token))
                incMetricInsert(entity::class)
            }
            is DbProductTesterPrice -> {
                jobPublisher.publish(IdentifyStaleCartItemsJob(productToken = entity.product.token))
                incMetricInsert(entity::class)
            }
            is DbShopPreferences -> {
                jobPublisher.publish(IdentifyStaleCartItemsJob(brandToken = entity.brandToken))
                incMetricInsert(entity::class)
            }
            is DbBrandCustomer -> {
                jobPublisher.publish(IdentifyStaleCartItemsJob(brandCustomerToken = entity.token))
                incMetricInsert(entity::class)
            }
            else -> return
        }
    }

    override fun onPostUpdate(event: PostUpdateEvent?) {
        if (event == null) return
        val jobPublisher = jobPublisherProvider.get()

        when (val entity = event.entity) {
            is DbProduct -> {
                handlePostUpdate(jobPublisher, event, entity, IdentifyStaleCartItemsJob(productToken = entity.token))
            }
            is DbProductCollectionItem -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(productCollectionToken = entity.productCollection.token),
                )
            }
            is DbProductCollection -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(productCollectionToken = entity.token),
                )
            }
            is DbProductOption -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(
                        productOptionToken = entity.token,
                    ),
                )
            }
            is DbProductOptionInventoryUnit -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(
                        productOptionToken = entity.productOptionToken,
                        ignoreStalenessCheck = true,
                        triggerSource = CartItemIssueTriggerSource.INVENTORY,
                        inventoryChange = event.inventoryChange(),
                    ),
                )
            }
            is DbProductOptionPrice -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(
                        productOptionToken = entity.productOption.token,
                        triggerSource = CartItemIssueTriggerSource.PRICE,
                        priceChange = event.priceChange(entity),
                    ),
                )
            }
            is DbProductCustomization -> {
                jobPublisher.publish(IdentifyStaleCartItemsJob(productToken = entity.product.token))
                incMetricUpdate(entity::class)
            }
            is DbProductCustomizationAdditionalChargeAmount -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(productToken = entity.productCustomization.product.token),
                )
            }
            is DbRetailer -> {
                val cartToken = entity.cartToken
                if (cartToken != null) {
                    handlePostUpdate(
                        jobPublisher = jobPublisher,
                        event = event,
                        dbEntity = entity,
                        job = IdentifyStaleCartItemsJob(cartToken = cartToken),
                    )
                }
            }
            is DbUser -> {
                val retailer = entity.accountUsers.singleOrNull()?.retailer
                val cartToken = retailer?.cartToken
                if (retailer?.ownerUserToken == entity.token && cartToken != null) {
                    handlePostUpdate(
                        jobPublisher = jobPublisher,
                        event = event,
                        dbEntity = entity,
                        job = IdentifyStaleCartItemsJob(cartToken = cartToken),
                    )
                }
            }
            is DbBrand -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(brandToken = entity.token),
                )
            }
            is DbProductTesterPrice -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(productToken = entity.product.token),
                )
            }
            is DbShopPreferences -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(brandToken = entity.brandToken),
                )
            }
            is DbBrandCustomer -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(brandCustomerToken = entity.token),
                )
            }
            is DbProductBasedCollectionPromo -> {
                handlePostUpdate(
                    jobPublisher = jobPublisher,
                    event = event,
                    dbEntity = entity,
                    job = IdentifyStaleCartItemsJob(productToken = entity.displayProductToken),
                )
            }
            else -> return
        }
    }

    override fun onPostDelete(event: PostDeleteEvent?) {
        if (event == null) return
        val jobPublisher = jobPublisherProvider.get()

        when (val entity = event.entity) {
            is DbProductCollectionItem -> {
                jobPublisher.publish(IdentifyStaleCartItemsJob(productCollectionToken = entity.productCollection.token))
            }
            is DbProductOptionPrice -> {
                jobPublisher.publish(
                    IdentifyStaleCartItemsJob(
                        productOptionToken = entity.productOption.token,
                        triggerSource = CartItemIssueTriggerSource.PRICE,
                        priceChange = CartItemIssuePriceChange(entity.priceRegion, entity.toShadowPriceRow(), null),
                    ),
                )
                incMetricDelete(entity::class)
            }
            is DbBrandCustomer -> {
                jobPublisher.publish(IdentifyStaleCartItemsJob(brandCustomerToken = entity.token))
                incMetricDelete(entity::class)
            }
            else -> return
        }
    }

    private fun handlePostUpdate(
        jobPublisher: JobPublisher,
        event: PostUpdateEvent,
        dbEntity: DbEntity,
        job: IdentifyStaleCartItemsJob,
    ) {
        val relevantFields = fieldsComputer.getAnnotatedPropertiesForClass(dbEntity::class)
        val haveColumnsChanged = event.haveColumnsChanged(relevantFields)
        if (haveColumnsChanged) {
            jobPublisher.publish(job)
            incMetricUpdate(dbEntity::class)
        }
    }

    private fun PostUpdateEvent.inventoryChange(): CartItemIssueInventoryChange? {
        if (oldState == null) return null
        val oldInventory = getOldPropertyValue<InventoryQuantity>(DbProductOptionInventoryUnit::availableUnits) ?: return null
        val newInventory = getNewPropertyValue<InventoryQuantity>(DbProductOptionInventoryUnit::availableUnits) ?: return null
        return CartItemIssueInventoryChange(oldInventory.getQuantityOrNull(), newInventory.getQuantityOrNull())
    }

    private fun PostUpdateEvent.priceChange(entity: DbProductOptionPrice): CartItemIssuePriceChange? {
        val names = persister.propertyNames
        val oldRow = toShadowPriceRow(names, oldState) ?: return null
        val newRow = toShadowPriceRow(names, state) ?: return null
        return CartItemIssuePriceChange(entity.priceRegion, oldRow, newRow)
    }

    private fun toShadowPriceRow(names: Array<out String>, values: Array<out Any?>?): CartItemIssuePriceRow? {
        if (values == null) return null
        val wholesaleIndex = names.indexOf(DbProductOptionPrice::wholesalePriceCents.name)
        val retailIndex = names.indexOf(DbProductOptionPrice::retailPriceCents.name)
        val currencyIndex = names.indexOf(DbProductOptionPrice::currency.name)
        if (minOf(wholesaleIndex, retailIndex, currencyIndex) < 0 ||
            maxOf(wholesaleIndex, retailIndex, currencyIndex) >= values.size
        ) {
            return null
        }

        val wholesale = values[wholesaleIndex]
        val retail = values[retailIndex]
        val currency = values[currencyIndex]
        if (wholesale != null && wholesale !is Long) return null
        if (retail != null && retail !is Long) return null
        if (currency != null && currency !is CurrencyUnit) return null
        return CartItemIssuePriceRow(wholesale as Long?, retail as Long?, (currency as CurrencyUnit?)?.code)
    }

    private fun DbProductOptionPrice.toShadowPriceRow(): CartItemIssuePriceRow {
        return CartItemIssuePriceRow(wholesalePriceCents, retailPriceCents, currency?.code)
    }

    enum class HibernateEvent {
        INSERT,
        UPDATE,
        DELETE,
    }

    private fun incMetricInsert(clazz: KClass<*>) {
        incMetric(clazz, HibernateEvent.INSERT)
    }

    private fun incMetricUpdate(clazz: KClass<*>) {
        incMetric(clazz, HibernateEvent.UPDATE)
    }

    private fun incMetricDelete(clazz: KClass<*>) {
        incMetric(clazz, HibernateEvent.DELETE)
    }

    private fun incMetric(clazz: KClass<*>, event: HibernateEvent) {
        metricsClient.incrementCounter(
            JOB_PUBLISHED,
            listOf(
                SnakeCaseSimpleClassNameMetricLabel("entity", clazz),
                SafeMetricLabel("event", event),
            ),
        )
    }
}
