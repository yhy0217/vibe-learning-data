package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.fromJson
import com.faire.core.event.EntityChangedEventJobHandlerTest.DbTestPublishableEntityCompositeId
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.PrimaryKeySerializer
import com.faire.persistence.SerializablePrimaryKeyToken
import com.faire.persistence.SerializedPrimaryKey
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.EVENTS)
internal class EntityChangedEventJobSerializationTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(BaseGsonTypeAdapterModule())
        .build()

    @Inject
    private lateinit var primaryKeySerializer: PrimaryKeySerializer

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `deserialize with no id`() {
        val json = """
      {"entity_changed_at":"2016-01-01T00:00:00.000Z","entity_descriptors":[{"serialized_primary_key":
      {"json_data":"\"129\""},"version":5}],"entity_table_name":"test_publishable_entity"}
        """.trimIndent()

        val job = gson.fromJson<EntityChangedEventJob>(json)
        assertThat(job.entityTableName).isEqualTo("test_publishable_entity")
        assertThat(job.entityChangedAt).isEqualTo(Clock.FAIRE_EPOCH)
        with(job.entityDescriptors.single()) {
            assertThat(id).isNull()
            assertThat(version).isEqualTo(5)
            assertThat(primaryKeySerializer.deserialize(Id::class.java, serializedPrimaryKey))
                .isEqualTo(Id.of<DbTestPublishableEntity>(129))
        }
    }

    @Test
    fun `serializable primary key is an id`() {
        val json = """
      {"entity_changed_at":"2016-01-01T00:00:00.000Z",
      "entity_descriptors":[{"id":"129","serialized_primary_key":{"json_data":"\"129\""},"version":12}],
      "entity_table_name":"test_publishable_entity"}
        """.trimIndent()

        val job = gson.fromJson<EntityChangedEventJob>(json)
        assertThat(job.entityTableName).isEqualTo("test_publishable_entity")
        assertThat(job.entityChangedAt).isEqualTo(Clock.FAIRE_EPOCH)
        with(job.entityDescriptors.single()) {
            assertThat(id).isEqualTo(Id.of<DbTestPublishableEntity>(129))
            assertThat(version).isEqualTo(12)
            assertThat(primaryKeySerializer.deserialize(Id::class.java, serializedPrimaryKey))
                .isEqualTo(Id.of<DbTestPublishableEntity>(129))
        }
    }

    @Test
    fun `serializable primary key is a token`() {
        val json = """
      {"entity_changed_at":"2016-01-01T00:00:00.000Z",
      "entity_descriptors":[{"id":"32","serialized_primary_key":{"json_data":"{\"token\":\"t_qwerty\"}"},"version":0}],
      "entity_table_name":"test_publishable_and_replicated_entity"}
        """.trimIndent()

        val job = gson.fromJson<EntityChangedEventJob>(json)
        assertThat(job.entityTableName).isEqualTo("test_publishable_and_replicated_entity")
        assertThat(job.entityChangedAt).isEqualTo(Clock.FAIRE_EPOCH)
        with(job.entityDescriptors.single()) {
            assertThat(id).isEqualTo(Id.of<DbTestPublishableEntity>(32))
            assertThat(version).isEqualTo(0)
            assertThat(primaryKeySerializer.deserialize(SerializablePrimaryKeyToken::class.java, serializedPrimaryKey))
                .isEqualTo(SerializablePrimaryKeyToken<DbTestReplicatedEntity, Any>(Token.valueOf("t_qwerty")))
        }
    }

    @Test
    fun `serializable primary key is a composite id`() {
        val json = """
      {"entity_changed_at":"2016-01-01T00:00:00.000Z",
      "entity_descriptors":[{"id":"98","serialized_primary_key":{"json_data":"{\"id\":\"98\",\"name\":\"qwerty\"}"},
      "version":1}],"entity_table_name":"test_replicated_entity"}
        """.trimIndent()

        val job = gson.fromJson<EntityChangedEventJob>(json)
        assertThat(job.entityTableName).isEqualTo("test_replicated_entity")
        assertThat(job.entityChangedAt).isEqualTo(Clock.FAIRE_EPOCH)
        with(job.entityDescriptors.single()) {
            assertThat(id).isEqualTo(Id.of<DbTestPublishableEntity>(98))
            assertThat(version).isEqualTo(1)
            val compositeId = primaryKeySerializer.deserialize(
                clazz = DbTestPublishableEntityCompositeId.DbEntityId::class.java,
                serializedKey = serializedPrimaryKey,
            )
            assertThat(compositeId.id).isEqualTo(Id.of<DbTestPublishableEntityCompositeId>(98))
            assertThat(compositeId.name).isEqualTo("qwerty")
        }
    }

    @Test
    fun `deserialize without performCerReplication leaves field null for old payloads`() {
        val json = """
      {"entity_changed_at":"2016-01-01T00:00:00.000Z","entity_descriptors":[{"serialized_primary_key":
      {"json_data":"\"129\""},"version":5}],"entity_table_name":"test_publishable_entity"}
        """.trimIndent()

        val job = gson.fromJson<EntityChangedEventJob>(json)
        assertThat(job.entityDescriptors.single().performCerReplication).isNull()
    }

    @Test
    fun `serialize and deserialize performCerReplication`() {
        val job = EntityChangedEventJob(
            entityDescriptors = setOf(
                EntityDescriptor(
                    id = Id.of(129),
                    version = 5,
                    serializedPrimaryKey = primaryKeySerializer.serialize(Id.of<DbTestPublishableEntity>(129)),
                    performCerReplication = false,
                ),
            ),
            entityTableName = "test_publishable_entity",
            entityChangedAt = Clock.FAIRE_EPOCH,
        )

        val roundTripped = gson.fromJson<EntityChangedEventJob>(gson.toJson(job))
        assertThat(roundTripped.entityDescriptors.single().performCerReplication).isFalse()
    }

    @Test
    fun `unknown performCerReplication field is ignored by consumers without the field`() {
        val job = EntityChangedEventJob(
            entityDescriptors = setOf(
                EntityDescriptor(
                    id = Id.of(129),
                    version = 5,
                    serializedPrimaryKey = primaryKeySerializer.serialize(Id.of<DbTestPublishableEntity>(129)),
                    performCerReplication = false,
                ),
            ),
            entityTableName = "test_publishable_entity",
            entityChangedAt = Clock.FAIRE_EPOCH,
        )

        val json = gson.toJson(job)
        assertThat(json).contains("perform_cer_replication")

        val legacyJob = gson.fromJson<LegacyEntityChangedEventJob>(json)
        assertThat(legacyJob.entityTableName).isEqualTo("test_publishable_entity")
        assertThat(legacyJob.entityChangedAt).isEqualTo(Clock.FAIRE_EPOCH)
        with(legacyJob.entityDescriptors.single()) {
            assertThat(id).isEqualTo(Id.of<DbTestPublishableEntity>(129))
            assertThat(version).isEqualTo(5)
            assertThat(primaryKeySerializer.deserialize(Id::class.java, serializedPrimaryKey))
                .isEqualTo(Id.of<DbTestPublishableEntity>(129))
        }
    }

    @Test
    fun `deserialize without sourceDatabaseType leaves field null for old payloads`() {
        val json = """
      {"entity_changed_at":"2016-01-01T00:00:00.000Z","entity_descriptors":[{"serialized_primary_key":
      {"json_data":"\"129\""},"version":5}],"entity_table_name":"test_publishable_entity"}
        """.trimIndent()

        val job = gson.fromJson<EntityChangedEventJob>(json)
        assertThat(job.sourceDatabaseType).isNull()
    }

    @Test
    fun `serialize and deserialize sourceDatabaseType`() {
        val job = EntityChangedEventJob(
            entityDescriptors = setOf(
                EntityDescriptor(
                    id = Id.of(129),
                    version = 5,
                    serializedPrimaryKey = primaryKeySerializer.serialize(Id.of<DbTestPublishableEntity>(129)),
                ),
            ),
            entityTableName = "test_publishable_entity",
            entityChangedAt = Clock.FAIRE_EPOCH,
            sourceDatabaseType = DatabaseType.CRDB,
        )

        val roundTripped = gson.fromJson<EntityChangedEventJob>(gson.toJson(job))
        assertThat(roundTripped.sourceDatabaseType).isEqualTo(DatabaseType.CRDB)
        assertThat(gson.toJson(job)).contains("\"source_database_type\":\"CRDB\"")
    }

    @Test
    fun `null perform cer replication is omitted and reads back as null despite a non-null default`() {
        val event = TestMigratingPublishableEntityEvent(
            name = "foo",
            active = true,
            country = Country.USA,
            token = Token.generate(),
            version = 1,
            performCerReplication = null,
        )

        val json = gson.toJson(event)

        assertThat(json).doesNotContain("perform_cer_replication")
        assertThat(gson.fromJson<TestMigratingPublishableEntityEvent>(json).performCerReplication).isNull()
    }

    @Test
    fun `explicit perform cer replication round trips`() {
        val event = TestMigratingPublishableEntityEvent(
            name = "foo",
            active = true,
            country = Country.USA,
            token = Token.generate(),
            version = 1,
            performCerReplication = false,
        )

        val json = gson.toJson(event)

        assertThat(gson.fromJson<TestMigratingPublishableEntityEvent>(json).performCerReplication).isFalse()
    }
}

private data class LegacyEntityChangedEventJob(
    val entityDescriptors: Set<LegacyEntityDescriptor>,
    val entityTableName: String,
    val entityChangedAt: DateTime,
)

private data class LegacyEntityDescriptor(
    val id: Id<out DbEntity>?,
    val version: Long,
    val serializedPrimaryKey: SerializedPrimaryKey,
    val migratingKey: SerializedPrimaryKey? = null,
)
