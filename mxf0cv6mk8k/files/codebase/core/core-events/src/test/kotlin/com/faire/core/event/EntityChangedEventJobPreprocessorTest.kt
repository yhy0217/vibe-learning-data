package com.faire.core.event

import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CustomTransactorId
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.PrimaryKeySerializer
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.toId
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.EVENTS)
internal class EntityChangedEventJobPreprocessorTest {

    private val processor = EntityChangedEventJobPreprocessor()
    private val primaryKeySerializer = PrimaryKeySerializer.getTestInstance()

    @Test
    fun `different entities are combined into separate jobs`() {
        assertThat(
            processor.prepublish(
                listOf(
                    createJobWithZeroDelay(setOf(entityDescriptor(1L.toId(), 0)), "a"),
                    createJobWithZeroDelay(setOf(entityDescriptor(2L.toId(), 0)), "a"),
                    createJobWithZeroDelay(setOf(entityDescriptor(2L.toId(), 0)), "a"),
                    createJobWithZeroDelay(setOf(entityDescriptor(3L.toId(), 0)), "b"),
                ),
            ),
        ).isEqualTo(
            listOf(
                createJobWithZeroDelay(setOf(entityDescriptor(1L.toId(), 0), entityDescriptor(2L.toId(), 0)), "a"),
                createJobWithZeroDelay(setOf(entityDescriptor(3L.toId(), 0)), "b"),
            ),
        )
    }

    @Test
    fun `limit records per job`() {
        assertThat(
            processor.prepublish(
                (1..200L).map {
                    createJobWithZeroDelay(setOf(entityDescriptor(it.toId(), 0)), "a")
                },
            ),
        ).isEqualTo(
            listOf(
                createJobWithZeroDelay((1..100L).map { entityDescriptor(it.toId(), 0) }, "a"),
                createJobWithZeroDelay((101..200L).map { entityDescriptor(it.toId(), 0) }, "a"),
            ),
        )
    }

    @Test
    fun `only max version of entity is published`() {
        assertThat(
            processor.prepublish(
                listOf(
                    createJobWithZeroDelay(setOf(entityDescriptor(1L.toId(), 0)), "a"),
                    createJobWithZeroDelay(setOf(entityDescriptor(1L.toId(), 1)), "a"),
                    createJobWithZeroDelay(setOf(entityDescriptor(2L.toId(), 0)), "b"),
                    createJobWithZeroDelay(setOf(entityDescriptor(2L.toId(), 2)), "b"),
                ),
            ),
        ).isEqualTo(
            listOf(
                createJobWithZeroDelay(setOf(entityDescriptor(1L.toId(), 1)), "a"),
                createJobWithZeroDelay(setOf(entityDescriptor(2L.toId(), 2)), "b"),
            ),
        )
    }

    @Test
    fun `performCerReplication from max version descriptor is preserved`() {
        assertThat(
            processor.prepublish(
                listOf(
                    createJobWithZeroDelay(
                        setOf(entityDescriptor(1L.toId(), version = 0, performCerReplication = true)),
                        "a",
                    ),
                    createJobWithZeroDelay(
                        setOf(entityDescriptor(1L.toId(), version = 2, performCerReplication = false)),
                        "a",
                    ),
                ),
            ),
        ).isEqualTo(
            listOf(
                createJobWithZeroDelay(
                    setOf(entityDescriptor(1L.toId(), version = 2, performCerReplication = false)),
                    "a",
                ),
            ),
        )
    }

    @Test
    fun `same table with different sourceDatabaseType is not combined`() {
        assertThat(
            processor.prepublish(
                listOf(
                    createJobWithZeroDelay(
                        setOf(entityDescriptor(1L.toId(), 0)),
                        "a",
                        sourceDatabaseType = DatabaseType.MYSQL,
                    ),
                    createJobWithZeroDelay(
                        setOf(entityDescriptor(2L.toId(), 0)),
                        "a",
                        sourceDatabaseType = DatabaseType.CRDB,
                    ),
                    createJobWithZeroDelay(
                        setOf(entityDescriptor(3L.toId(), 0)),
                        "a",
                        sourceDatabaseType = DatabaseType.MYSQL,
                    ),
                ),
            ),
        ).isEqualTo(
            listOf(
                createJobWithZeroDelay(
                    setOf(entityDescriptor(1L.toId(), 0), entityDescriptor(3L.toId(), 0)),
                    "a",
                    sourceDatabaseType = DatabaseType.MYSQL,
                ),
                createJobWithZeroDelay(
                    setOf(entityDescriptor(2L.toId(), 0)),
                    "a",
                    sourceDatabaseType = DatabaseType.CRDB,
                ),
            ),
        )
    }

    @Test
    fun `same table and database with different custom transactor is not combined and keeps the custom transactor`() {
        assertThat(
            processor.prepublish(
                listOf(
                    createJobWithZeroDelay(
                        setOf(entityDescriptor(1L.toId(), 0)),
                        "a",
                        sourceDatabaseType = DatabaseType.CRDB,
                        sourceCustomTransactorId = CustomTransactorId.CRDB_DEFAULT_CUSTOM,
                    ),
                    createJobWithZeroDelay(
                        setOf(entityDescriptor(2L.toId(), 0)),
                        "a",
                        sourceDatabaseType = DatabaseType.CRDB,
                    ),
                    createJobWithZeroDelay(
                        setOf(entityDescriptor(3L.toId(), 0)),
                        "a",
                        sourceDatabaseType = DatabaseType.CRDB,
                        sourceCustomTransactorId = CustomTransactorId.CRDB_DEFAULT_CUSTOM,
                    ),
                ),
            ),
        ).isEqualTo(
            listOf(
                createJobWithZeroDelay(
                    setOf(entityDescriptor(1L.toId(), 0), entityDescriptor(3L.toId(), 0)),
                    "a",
                    sourceDatabaseType = DatabaseType.CRDB,
                    sourceCustomTransactorId = CustomTransactorId.CRDB_DEFAULT_CUSTOM,
                ),
                createJobWithZeroDelay(
                    setOf(entityDescriptor(2L.toId(), 0)),
                    "a",
                    sourceDatabaseType = DatabaseType.CRDB,
                ),
            ),
        )
    }

    private fun createJobWithZeroDelay(
        entityDescriptors: Collection<EntityDescriptor>,
        entityTable: String,
        sourceDatabaseType: DatabaseType? = null,
        sourceCustomTransactorId: CustomTransactorId? = null,
    ): JobWithDelay<EntityChangedEventJob> {
        val changedEventJob = EntityChangedEventJob(
            entityDescriptors = entityDescriptors.toSet(),
            entityTableName = entityTable,
            entityChangedAt = DateTime(1995, 2, 8, 7, 7),
            sourceDatabaseType = sourceDatabaseType,
            sourceCustomTransactorId = sourceCustomTransactorId,
        )
        return JobWithDelay(
            changedEventJob,
            delay = Duration.ZERO,
        )
    }

    private fun entityDescriptor(
        id: SerializablePrimaryKey<out DbEntity>,
        version: Long = 0,
        performCerReplication: Boolean? = null,
    ): EntityDescriptor {
        return EntityDescriptor(
            id = id as? Id<out DbEntity>?,
            version = version,
            serializedPrimaryKey = primaryKeySerializer.serialize(id),
            performCerReplication = performCerReplication,
        )
    }
}
