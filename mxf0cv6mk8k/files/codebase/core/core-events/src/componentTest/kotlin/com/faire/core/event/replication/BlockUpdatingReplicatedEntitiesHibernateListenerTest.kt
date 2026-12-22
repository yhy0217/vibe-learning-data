package com.faire.core.event.replication

import com.faire.address.Country
import com.faire.api.isIllegalStateException
import com.faire.common.toToken
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.event.DbTestImage
import com.faire.core.event.DbTestMigratingPublishableEntity
import com.faire.core.event.DbTestReplicatedEntity
import com.faire.core.event.PublishableEntityModule
import com.faire.core.event.RealEventPublisherModule
import com.faire.core.event.TestEventsModule
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.DateFormatter
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslatorModule
import com.faire.multi_services.MigratingEntity
import com.faire.multi_services.MigratingEntityOwnershipChecker
import com.faire.multi_services.MigratingEntityOwnershipChecker.Result
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import com.faire.tracer.TestTracerModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class BlockUpdatingReplicatedEntitiesHibernateListenerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            TestJobPublisherModule(),
            RealEventPublisherModule(),
            BlockUpdatingReplicatedEntitiesModule,
            DefaultSettingsModule(),
            NoopStringTranslatorModule,
            BaseGsonTypeAdapterModule(),
            TestTracerModule,
            object : KAbstractModule() {
                override fun configure() {
                    install(
                        EntitiesModule(
                            DbTestReplicatedEntity::class,
                            DbTestMigratingPublishableEntity::class,
                            DbTestImage::class,
                        ),
                    )

                    install(PublishableEntityModule<DbTestMigratingPublishableEntity>())

                    bind<DateFormatter>().to<NoopDateFormatter>()
                    bind<WireAdapter>().to<UncachedWireAdapter>()

                    bindSet<MigratingEntityOwnershipChecker> {
                        to<RejectOwnershipChecker>()
                        to<ClaimOwnershipChecker>()
                    }
                }
            },
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var claimOwnershipChecker: ClaimOwnershipChecker

    @Inject
    private lateinit var rejectOwnershipChecker: RejectOwnershipChecker

    @Test
    fun `if all checkers cannot determine source of truth, write is allowed`() {
        claimOwnershipChecker.enabled = false
        rejectOwnershipChecker.enabled = false
        val token = "t_123"
        assertThatCode {
            transactor.callPrimary { session ->
                val entity = DbTestMigratingPublishableEntity()
                entity.namedEntity.name = "primary"
                entity.token = token.toToken()
                entity.country = Country.CAN
                session.save(entity).id
            }
        }.doesNotThrowAnyException()
    }

    @Test
    fun `if any checker says it is source of truth, write is allowed`() {
        claimOwnershipChecker.enabled = true
        rejectOwnershipChecker.enabled = false
        val token = "t_123"
        assertThatCode {
            transactor.callPrimary { session ->
                val entity = DbTestMigratingPublishableEntity()
                entity.namedEntity.name = "primary"
                entity.token = token.toToken()
                entity.country = Country.CAN
                session.save(entity).id
            }
        }.doesNotThrowAnyException()
    }

    @Test
    fun `if any checker says it is not source of truth, write is rejected`() {
        claimOwnershipChecker.enabled = false
        rejectOwnershipChecker.enabled = true
        val token = "t_123"
        assertThatThrownBy {
            transactor.callPrimary { session ->
                val entity = DbTestMigratingPublishableEntity()
                entity.namedEntity.name = "primary"
                entity.token = token.toToken()
                entity.country = Country.CAN
                session.save(entity).id
            }
        }.isIllegalStateException()

        val messages = TestErrorAppender.takeLastMessagesContaining("Preventing write for replicated entity")
        assertThat(messages).hasSize(1)
    }

    @Test
    fun `positive SoT claim overrides negative claim`() {
        claimOwnershipChecker.enabled = true
        rejectOwnershipChecker.enabled = true
        val token = "t_123"
        assertThatCode {
            transactor.callPrimary { session ->
                val entity = DbTestMigratingPublishableEntity()
                entity.namedEntity.name = "primary"
                entity.token = token.toToken()
                entity.country = Country.CAN
                session.save(entity).id
            }
        }.doesNotThrowAnyException()
    }

    @Singleton
    internal class ClaimOwnershipChecker @Inject constructor() : MigratingEntityOwnershipChecker {
        var enabled = false

        override fun isSourceForEntity(entity: MigratingEntity): Result =
            if (enabled) Result.IS_SOURCE else Result.CANNOT_DETERMINE
    }

    @Singleton
    internal class RejectOwnershipChecker @Inject constructor() : MigratingEntityOwnershipChecker {
        var enabled = false

        override fun isSourceForEntity(entity: MigratingEntity): Result =
            if (enabled) Result.NOT_SOURCE else Result.CANNOT_DETERMINE
    }
}
