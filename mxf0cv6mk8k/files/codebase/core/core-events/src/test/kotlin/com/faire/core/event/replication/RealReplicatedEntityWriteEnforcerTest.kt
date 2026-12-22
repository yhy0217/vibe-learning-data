package com.faire.core.event.replication

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.common.Tokenized
import com.faire.core.env.FakeEnv
import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.EventSettings
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.event.VersionedEntityEvent
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.multi_services.MigratingEntity
import com.faire.multi_services.MigratingEntityOwnershipChecker
import com.faire.multi_services.MigratingEntityOwnershipChecker.Result
import com.faire.persistence.Id
import com.faire.persistence.StubWriteSession
import com.faire.persistence.WriteSession
import com.faire.settings.FakeSettings
import com.faire.test.WithLogLevel
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@Suppress("DEPRECATION")
@TagProductArea(ProductArea.EVENTS)
internal class RealReplicatedEntityWriteEnforcerTest {
    private val warningAppender = object : TestAppender(LogLevel.WARN) {}
    private val errorAppender = object : TestAppender(LogLevel.ERROR) {}

    private val session = StubWriteSession()

    private val testReplicatedEntity = DbTestReplicatedEntity()
    private val testExceptionReplicatedEntity = DbTestExceptionReplicatedEntity()
    private val testMigratingReplicatedEntity = DbTestMigratingReplicatedEntity()

    @BeforeEach
    fun setupLogging() {
        Logger.setInstances(
            env = FakeEnv(),
            clock = TestClock(),
            gson = null,
            externalLoggerFactories = setOf(
                warningAppender.getFactory(),
                errorAppender.getFactory(),
            ),
            logMetadataEnhancer = null,
        )
    }

    @Test
    fun `enforceWritesFromEventConsumers does not throw for replicated entities with allowReplicatedEntityWrites`() {
        val enforcer = buildEnforcer()

        assertThatCode {
            enforcer.allowReplicatedEntityWrites {
                enforcer.enforceWritesFromEventConsumers(session, testReplicatedEntity)
            }
        }.doesNotThrowAnyException()
    }

    @Test
    fun `enforceWritesFromEventConsumers does not throw for replicated entities with ReplicatedEntityWriteEnforcerException`() {
        val enforcer = buildEnforcer()

        assertThatCode {
            enforcer.enforceWritesFromEventConsumers(session, testExceptionReplicatedEntity)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `enforceWritesFromEventConsumers does not throw for DbMigratingReplicatedEntity if no checkers exist`() {
        val enforcer = buildEnforcer()

        assertThatCode {
            enforcer.enforceWritesFromEventConsumers(session, testMigratingReplicatedEntity)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `enforceWritesFromEventConsumers does not throw if exceptionally overridden but does log`() {
        val enforcer = buildEnforcer()

        assertThatCode {
            enforcer.exceptionallyAllowReplicatedEntityWrites("FD-1234") {
                enforcer.enforceWritesFromEventConsumers(session, testReplicatedEntity)
            }
        }.doesNotThrowAnyException()

        assertThat(warningAppender.takeLastMessagesContaining("Preventing write")).singleElement()
    }

    @Test
    fun `enforceWritesFromEventConsumers does not throw for DbMigratingReplicatedEntity if all checkers return CANNOT_DETERMINE`() {
        val enforcer = buildEnforcer(
            ownershipCheckers = setOf(
                FakeOwnershipChecker(Result.CANNOT_DETERMINE),
                FakeOwnershipChecker(Result.CANNOT_DETERMINE),
            ),
        )

        assertThatCode {
            enforcer.enforceWritesFromEventConsumers(session, testMigratingReplicatedEntity)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `enforceWritesFromEventConsumers does not throw if any checkers return IS_SOURCE`() {
        val enforcer = buildEnforcer(
            ownershipCheckers = setOf(
                FakeOwnershipChecker(Result.IS_SOURCE),
                FakeOwnershipChecker(Result.CANNOT_DETERMINE),
            ),
        )

        assertThatCode {
            enforcer.enforceWritesFromEventConsumers(session, testMigratingReplicatedEntity)
        }.doesNotThrowAnyException()
    }

    @WithLogLevel(LogLevel.ERROR)
    @Test
    fun `enforceWritesFromEventConsumers throws if any checkers return NOT_SOURCE`() {
        val enforcer = buildEnforcer(
            ownershipCheckers = setOf(
                FakeOwnershipChecker(Result.NOT_SOURCE),
                FakeOwnershipChecker(Result.CANNOT_DETERMINE),
            ),
        )

        assertThatThrownBy {
            enforcer.enforceWritesFromEventConsumers(session, testMigratingReplicatedEntity)
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("Preventing write for replicated entity")
            .hasMessageContaining(testMigratingReplicatedEntity.token.id)

        assertThat(errorAppender.takeLastMessagesContaining("Preventing write for replicated entity"))
            .singleElement()
            .asString()
            .contains(testMigratingReplicatedEntity.token.id)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "FDDDDDDDD-1234",
            "4567",
            "FD-abcdef",
        ],
    )
    fun `specifying an invalid ticket in exceptionallyAllowReplicatedEntityWrites throws`(
        invalidTicketName: String,
    ) {
        val enforcer = buildEnforcer()

        assertThatThrownBy {
            enforcer.exceptionallyAllowReplicatedEntityWrites(invalidTicketName) {}
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Invalid JIRA")
    }

    private fun buildEnforcer(
        ownershipCheckers: Set<MigratingEntityOwnershipChecker> = setOf(),
    ): RealReplicatedEntityWriteEnforcer {
        return RealReplicatedEntityWriteEnforcer(
            replicatedEntityWriteStateContainer = ReplicatedEntityWriteStateContainer(),
            settingsProvider = {
                FakeSettings.create(
                    definitions = setOf(EventSettings),
                )
            },
            migratingEntityOwnershipCheckers = { ownershipCheckers },
            migratingEntityProductAreaOverrides = { setOf() },
        )
    }

    private class TestEvent : VersionedEntityEvent {
        override val version: Long = 0L
        override fun shardingKey(): String = "test"
    }

    private class DbTestReplicatedEntity : DbReplicatedEntity<TestEvent> {
        override lateinit var id: Id<DbTestReplicatedEntity>
        override var sourceVersion: Long = 0L

        override fun initialize(session: WriteSession, event: TestEvent) {}
        override fun sync(event: TestEvent) {}
    }

    private class DbTestMigratingReplicatedEntity : DbMigratingReplicatedEntity<TestEvent>, Tokenized<TEST_TYPE> {
        override lateinit var id: Id<DbTestMigratingReplicatedEntity>
        @Suppress("DoNotGenerateEntityFieldsInDefaultConstructor")
        override val token: Token<TEST_TYPE> = Token.generate()
        override var wasReplicated: Boolean = false
        override var sourceVersion: Long = 0L

        override fun initialize(session: WriteSession, event: TestEvent) {}
        override fun sync(event: TestEvent) {}
    }

    @ReplicatedEntityWriteEnforcerException(jiraTicket = "FD-1234", exceptionReason = "I said so")
    private class DbTestExceptionReplicatedEntity : DbReplicatedEntity<TestEvent> {
        override lateinit var id: Id<DbTestExceptionReplicatedEntity>
        override var sourceVersion: Long = 0L

        override fun initialize(session: WriteSession, event: TestEvent) {}
        override fun sync(event: TestEvent) {}
    }

    private class FakeOwnershipChecker(
        val result: Result,
    ) : MigratingEntityOwnershipChecker {
        override fun isSourceForEntity(entity: MigratingEntity): Result = result
    }
}
