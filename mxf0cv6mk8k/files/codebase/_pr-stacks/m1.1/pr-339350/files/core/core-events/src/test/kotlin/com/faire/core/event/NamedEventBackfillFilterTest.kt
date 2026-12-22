package com.faire.core.event

import com.faire.api.isIllegalArgumentException
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializablePrimaryKeyToken
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import javax.persistence.Column
import kotlin.reflect.KClass
import javax.persistence.Id as JpaId

@TagProductArea(ProductArea.EVENTS)
internal class NamedEventBackfillFilterTest {
    @Test
    fun `derives token primary key for DbExposedEntity`() {
        val primaryKey = NamedEventBackfillPrimaryKeyResolver.resolve(DbTestPublishableEntity::class)

        assertThat(primaryKey).isEqualTo(
            NamedEventBackfillPrimaryKey(
                hibernateName = "token",
                columnName = "token",
            ),
        )
    }

    @Test
    fun `derives remapped SQL column name for DbExposedEntity with @Column override`() {
        val primaryKey = NamedEventBackfillPrimaryKeyResolver.resolve(DbTestPublishableEntityWithRemappedToken::class)

        assertThat(primaryKey).isEqualTo(
            NamedEventBackfillPrimaryKey(
                hibernateName = "token",
                columnName = "brand_token",
            ),
        )
    }

    @Test
    fun `derives @Id property and explicit @Column name for non-exposed entity`() {
        val primaryKey = NamedEventBackfillPrimaryKeyResolver.resolve(DbExplicitColumnIdEntity::class)

        assertThat(primaryKey).isEqualTo(
            NamedEventBackfillPrimaryKey(
                hibernateName = "productOptionToken",
                columnName = "product_option_token",
            ),
        )
    }

    @Test
    fun `derives snake_case SQL column name when @Column name is omitted on non-exposed entity`() {
        val primaryKey = NamedEventBackfillPrimaryKeyResolver.resolve(DbImplicitColumnIdEntity::class)

        assertThat(primaryKey).isEqualTo(
            NamedEventBackfillPrimaryKey(
                hibernateName = "productOptionToken",
                columnName = "product_option_token",
            ),
        )
    }

    @Test
    fun `derives getter-annotated @Id and @Column for non-exposed entity`() {
        val primaryKey = NamedEventBackfillPrimaryKeyResolver.resolve(DbGetterAnnotatedIdEntity::class)

        assertThat(primaryKey).isEqualTo(
            NamedEventBackfillPrimaryKey(
                hibernateName = "productOptionToken",
                columnName = "getter_option_token",
            ),
        )
    }

    @Test
    fun `derives @Id property from superclass for non-exposed entity`() {
        val primaryKey = NamedEventBackfillPrimaryKeyResolver.resolve(DbInheritedIdEntity::class)

        assertThat(primaryKey).isEqualTo(
            NamedEventBackfillPrimaryKey(
                hibernateName = "parentToken",
                columnName = "parent_token",
            ),
        )
    }

    @Test
    fun `throws when non-exposed entity has no @Id annotation`() {
        assertThatThrownBy {
            NamedEventBackfillPrimaryKeyResolver.resolve(DbMissingIdEntity::class)
        }
            .isIllegalArgumentException()
            .hasMessageContaining("No @Id primary key found")
    }

    @Test
    fun `throws when non-exposed entity has multiple @Id annotations`() {
        assertThatThrownBy {
            NamedEventBackfillPrimaryKeyResolver.resolve(DbCompositeIdEntity::class)
        }
            .isIllegalArgumentException()
            .hasMessageContaining("Expected a single @Id primary key")
    }

    @Test
    fun `provides expected default tuning properties and derived primaryKey`() {
        val filter = TestNonExposedFilter()

        assertThat(filter.batchSize).isEqualTo(50L)
        assertThat(filter.numThreads).isEqualTo(5)
        assertThat(filter.extraSleepMs).isNull()
        assertThat(filter.primaryKey).isEqualTo(
            NamedEventBackfillPrimaryKey(
                hibernateName = "productOptionToken",
                columnName = "product_option_token",
            ),
        )
    }

    @Test
    fun `default loadBatch returns empty list without querying session when keys are empty`() {
        val session = mockk<ReadSession>()
        val filter = TestNonExposedFilter()

        val result = filter.loadBatch(session, listOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `default loadBatch uses session get with SerializablePrimaryKeyToken for @Id token entity`() {
        val token = Token.generate<TEST_TYPE>()
        val entity = DbExplicitColumnIdEntity(token)
        val session = mockk<ReadSession>()
        val expectedKeys = listOf(SerializablePrimaryKeyToken<DbExplicitColumnIdEntity, TEST_TYPE>(token))
        every { session.get(DbExplicitColumnIdEntity::class.java, expectedKeys) } returns listOf(entity)

        val result = TestNonExposedFilter().loadBatch(session, listOf(token))

        assertThat(result).containsExactly(entity)
    }

    @Test
    fun `default loadBatch uses session getByTokens for DbExposedEntity whose @Id is not token`() {
        val token = Token.generate<TEST_TYPE>()
        val entity = DbExposedWithSeparateId(token)
        val session = mockk<ReadSession>()
        every { session.getByTokens(DbExposedWithSeparateId::class.java, listOf(token)) } returns listOf(entity)

        val result = TestExposedFilter().loadBatch(session, listOf(token))

        assertThat(result).containsExactly(entity)
    }

    private open class DbBaseTokenIdEntity(
        @JpaId
        @Column(name = "parent_token")
        val parentToken: Token<TEST_TYPE>,
    ) : DbEntity {
        override lateinit var id: Id<DbBaseTokenIdEntity>
    }

    private class DbInheritedIdEntity(
        parentToken: Token<TEST_TYPE>,
    ) : DbBaseTokenIdEntity(parentToken)

    private class DbExplicitColumnIdEntity(
        @JpaId
        @Column(name = "product_option_token")
        val productOptionToken: Token<TEST_TYPE>,
    ) : DbEntity {
        override lateinit var id: Id<DbExplicitColumnIdEntity>
    }

    private class DbImplicitColumnIdEntity(
        @JpaId
        @Column
        val productOptionToken: Token<TEST_TYPE>,
    ) : DbEntity {
        override lateinit var id: Id<DbImplicitColumnIdEntity>
    }

    private class DbGetterAnnotatedIdEntity(
        @get:JpaId
        @get:Column(name = "getter_option_token")
        val productOptionToken: Token<TEST_TYPE>,
    ) : DbEntity {
        override lateinit var id: Id<DbGetterAnnotatedIdEntity>
    }

    private class DbMissingIdEntity : DbEntity {
        override lateinit var id: Id<DbMissingIdEntity>
    }

    private class DbCompositeIdEntity(
        @JpaId
        val firstKey: String,
        @JpaId
        val secondKey: String,
    ) : DbEntity {
        override lateinit var id: Id<DbCompositeIdEntity>
    }

    private class DbExposedWithSeparateId(
        override val token: Token<TEST_TYPE>,
    ) : DbExposedEntity<TEST_TYPE> {
        @JpaId
        override lateinit var id: Id<DbExposedWithSeparateId>
    }

    private class TestNonExposedFilter :
        NamedEventBackfillFilter<DbExplicitColumnIdEntity, Token<TEST_TYPE>, PostEventsRequest> {
        override val name: String = "TEST_NON_EXPOSED"
        override val entityClass: KClass<DbExplicitColumnIdEntity> = DbExplicitColumnIdEntity::class
        override val parametersClass: KClass<PostEventsRequest> = PostEventsRequest::class

        override fun buildCriteria(
            session: ReadSession,
            params: PostEventsRequest,
        ): EntityYawnQueryBuilder<DbExplicitColumnIdEntity, *> {
            throw NotImplementedError()
        }
    }

    private class TestExposedFilter :
        NamedEventBackfillFilter<DbExposedWithSeparateId, Token<TEST_TYPE>, PostEventsRequest> {
        override val name: String = "TEST_EXPOSED"
        override val entityClass: KClass<DbExposedWithSeparateId> = DbExposedWithSeparateId::class
        override val parametersClass: KClass<PostEventsRequest> = PostEventsRequest::class

        override fun buildCriteria(
            session: ReadSession,
            params: PostEventsRequest,
        ): EntityYawnQueryBuilder<DbExposedWithSeparateId, *> {
            throw NotImplementedError()
        }
    }
}
