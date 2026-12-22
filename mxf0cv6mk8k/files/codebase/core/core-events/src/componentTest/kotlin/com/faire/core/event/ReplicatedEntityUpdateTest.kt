package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.FaireTestRule
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.EVENTS)
internal class ReplicatedEntityUpdateTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule
        .Builder()
        .withNoDisplayableEntityFinderBinding()
        .extraModules(
            ReplicatedEntityMigratingEventTestModule,
            object : KAbstractModule() {
                @Provides
                @Singleton
                fun providesDisplayableEntityFinders():
                    Set<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>> {
                    return setOf(DbTestMigratingPublishableEntity::class.java).mapToSet { clazz ->
                        val finder = DisplayableEntityFinder.create(clazz, DbTestImage::class.java)
                        @Suppress("UNCHECKED_CAST")
                        finder as DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>
                    }
                }
            },
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private val migratingEntityToken = Token.generate<TEST_TYPE>()
    private val migratingEntityImageToken = Token.generate<IMAGE>()
    private val replicatedEntityToken = Token.generate<TEST_TYPE>()
    private val replicatedEntityImageToken = Token.generate<IMAGE>()

    @Before
    fun setUp() {
        transactor.callPrimary { session ->
            val dbMigratingEntityImage = DbTestImage().apply {
                token = migratingEntityImageToken
                width = 1
                height = 1
                sequence = 1
                url = "www.hello.com"
            }
            session.save(dbMigratingEntityImage)

            val dbMigratingEntity = DbTestMigratingPublishableEntity().apply {
                token = migratingEntityToken
                active = true
                namedEntity.name = "foo"
                country = Country.CAN
                images = mutableSetOf(dbMigratingEntityImage)
            }
            session.save(dbMigratingEntity)

            val dbReplicatedEntityImage = DbTestImage().apply {
                token = replicatedEntityImageToken
                width = 1
                height = 1
                sequence = 1
                url = "www.hello2.com"
            }
            session.save(dbReplicatedEntityImage)

            val dbReplicatedEntity = DbTestReplicatedEntity().apply {
                token = replicatedEntityToken
                active = true
                namedEntity.name = "foo"
                country = Country.CAN
                images = mutableSetOf(dbReplicatedEntityImage)
            }
            session.save(dbReplicatedEntity)
        }
    }

    @Test
    fun `update on image should not trigger replicated entity version bump`() {
        val version1 = getReplicatedEntityVersion()

        // advance time to trigger the update on the parent entity updatedAt
        clock.advance(1, TimeUnit.DAYS)

        transactor.callPrimary { session ->
            val dbImage = session.createYawnCriteria(DbTestImageTable) { images ->
                addEq(images.token, migratingEntityImageToken)
            }.uniqueResult()!!
            dbImage.width = 2
            session.update(dbImage)
        }

        val version2 = getReplicatedEntityVersion()
        assertThat(version1).isEqualTo(version2)
    }

    @Test
    fun `update on image should trigger migrating entity version bump`() {
        val version1 = getMigratingEntityVersion()

        // advance time to trigger the update on the parent entity updatedAt
        clock.advance(1, TimeUnit.DAYS)

        transactor.callPrimary { session ->
            val dbImage = session.createYawnCriteria(DbTestImageTable) { images ->
                addEq(images.token, migratingEntityImageToken)
            }.uniqueResult()!!
            dbImage.width = 2
            session.update(dbImage)
        }

        val version2 = getMigratingEntityVersion()
        assertThat(version1).isLessThan(version2)
    }

    private fun getMigratingEntityVersion(): Long {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbTestMigratingPublishableEntityTable) { entities ->
                addEq(entities.token, migratingEntityToken)
            }.uniqueResult()!!
                .version
        }
    }

    private fun getReplicatedEntityVersion(): Long {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbTestReplicatedEntityTable) { entities ->
                addEq(entities.token, replicatedEntityToken)
            }.uniqueResult()!!
                .version
        }
    }
}
