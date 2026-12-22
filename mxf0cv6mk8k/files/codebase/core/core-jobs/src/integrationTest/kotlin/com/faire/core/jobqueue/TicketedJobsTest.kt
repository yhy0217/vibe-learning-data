package com.faire.core.jobqueue

import com.faire.api.isInstanceOf
import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.common.DateTimes
import com.faire.common.toDateTime
import com.faire.core.encode.Encoder
import com.faire.core.encode.Gzip
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_ATTRIBUTE_NAME
import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME
import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_RUNAT_ATTRIBUTE_NAME
import com.faire.core.jobqueue.RealJobPublisher.Companion.JOB_TICKET_SHARD_ATTRIBUTE_NAME
import com.faire.core.jobqueue.amazons3.S3JobUploader
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueInstallerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.jobqueue.amazonsqs.FakeDelayerClient
import com.faire.core.jobqueue.amazonsqs.InMemoryJobs
import com.faire.core.jobqueue.amazonsqs.MessageQueuePublisher
import com.faire.core.jobqueue.amazonsqs.TestJob
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.amazonsqs.TestJobHandler
import com.faire.core.jobqueue.metrics.TicketedJobMetric
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.invariant.InvariantObservationMetric
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.UnsafeMetricLabel
import com.faire.metrics.model.TypedMetric
import com.faire.metrics.model.TypedMetric.MetricType
import com.faire.persistence.CockroachConfigKey
import com.faire.persistence.DatabaseTester
import com.faire.persistence.DbTestEntity
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.ForAllSql
import com.faire.persistence.MySqlReadOnly
import com.faire.persistence.MySqlReadWrite
import com.faire.persistence.SessionFactoryType
import com.faire.persistence.SessionFactoryWrapper
import com.faire.persistence.Transactor
import com.faire.persistence.queryinterceptor.QueryInterceptor
import com.faire.persistence.queryinterceptor.QueryInterceptor.AfterQueryRunParam
import com.faire.persistence.queryinterceptor.QueryInterceptor.BeforeQueryRunParam
import com.faire.settings.JobSettings
import com.faire.settings.SettingsMutator
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.SessionFactory
import org.hibernate.engine.spi.SessionFactoryImplementor
import org.hibernate.event.service.spi.EventListenerRegistry
import org.hibernate.event.spi.EventType
import org.hibernate.event.spi.PostInsertEvent
import org.hibernate.event.spi.PostInsertEventListener
import org.hibernate.persister.entity.EntityPersister
import org.joda.time.Duration
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import software.amazon.awssdk.services.sqs.model.Message
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT

private data class TestDataJob(
    val anotherInt: Long = 0L,
) : TestJob()

private val TEST_DATA_JOB_CONFIG = AmazonSqsQueueConfig(
    queueName = "data-test",
    jobClass = TestDataJob::class.java,
    handlerClass = TestJobHandler::class.java,
    messageDelayMillis = 1L,
)

@TagProductArea(ProductArea.JOBS)
@DisableInjectorCache
internal class TicketedJobsTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            AmazonSqsTestModule(),
            AmazonSqsQueueInstallerModule(TEST_DATA_JOB_CONFIG),
            NoopLeaseModule,
            TestSessionDataProviderForJobsModule,
            TestTicketedJobModule,
            object : KAbstractModule() {
                override fun configure() {
                    bindSet<QueryInterceptor>(ForAllSql::class.java) {
                        to<JobTicketQueryInterceptor>()
                    }
                }
            },
        )
        .addOverrideModules(
            // Override the read-only SessionFactoryWrapper so that replicaUsesFollowerReads is
            // dynamically controlled via ConfigVars (allowing per-test overrides).
            object : KAbstractModule() {
                override fun configure() {}

                @Provides
                @Singleton
                @MySqlReadOnly
                fun providesReadOnlySessionFactoryWrapper(
                    @MySqlReadOnly sessionFactory: SessionFactory,
                    configVars: ConfigVars,
                ): SessionFactoryWrapper {
                    return SessionFactoryWrapper(
                        sessionFactory = sessionFactory,
                        type = SessionFactoryType.MYSQL,
                        _replicaUsesFollowerReads = {
                            configVars.getBoolean(CockroachConfigKey.CRDB_ENABLE_FOLLOWER_READS_ON_REPLICA_CONNECTION)
                        },
                    )
                }
            },
        )
        .build()

    @Inject
    private lateinit var consumerFactory: AmazonSqsConsumer.Factory

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var delayerClient: FakeDelayerClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    @field:MySqlReadWrite
    private lateinit var sessionFactory: SessionFactory

    @Inject
    private lateinit var databaseTester: DatabaseTester

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobTicketMaster: JobTicketMaster

    @Inject
    private lateinit var jobTicketDeleterTask: JobTicketDeleterTask

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var messageQueuePublisher: MessageQueuePublisher

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var jobHandler: TestJobHandler

    @Inject
    private lateinit var jobTicketQueryInterceptor: JobTicketQueryInterceptor

    @Inject
    private lateinit var inMemoryJobs: InMemoryJobs

    private lateinit var consumer: AmazonSqsConsumer
    private lateinit var dataJobConsumer: AmazonSqsConsumer

    @Before
    fun setup() {
        amazonS3.shouldCheckNotInTransactionForPutObject = false
        amazonSqsInitializer.createQueues("test", "test")

        consumer = consumerFactory.get(TEST_JOB_CONFIG, jobHandler.asProvider())
        consumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE

        dataJobConsumer = consumerFactory.get(TEST_DATA_JOB_CONFIG, jobHandler.asProvider())
        dataJobConsumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE

        RealJobTicketMaster.DELETE_FLUSH_SIZE = 1000
    }

    @After
    fun tearDown() {
        TEST_JOB_CONFIG.queueUrl = null
        TEST_JOB_CONFIG.deadLetterQueueUrl = null

        TEST_DATA_JOB_CONFIG.queueUrl = null
        TEST_DATA_JOB_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `job runs after transaction commits`() {
        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        assertThatMetric(TicketedJobMetric)
            .withLabels(TicketedJobMetric.Labels.QUEUE_NAME withValue "test")
            .hasCountOf(1)

        assertThat(getTransactionWithTickedJobMetric()?.metric?.value).isEqualTo(1.0)

        advanceClockToAccountForRaceReducingDelay()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        consumer.handleMessage(messages.single(), clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `multiple jobs batched`() {
        transactor.callPrimary {
            jobPublisher.publish(TestJob())
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(2)
        consumer.handleMessage(messages[0], clock.createStopwatch())
        consumer.handleMessage(messages[1], clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(2)

        // verify that only a single insert sql statement was executed
        assertThat(jobTicketQueryInterceptor.getInsertQueriesExecuted()).hasSize(1)

        assertThat(consumer.receiveMessages()).isEmpty()
        // when publish multiple jobs in one transaction, only emit once metric
        assertThat(getTransactionWithTickedJobMetric()?.metric?.value).isEqualTo(1.0)
    }

    @Test
    fun `multiple DATA jobs batched`() {
        transactor.callPrimary {
            jobPublisher.publish(TestDataJob())
            jobPublisher.publish(TestDataJob())
        }

        advanceClockToAccountForRaceReducingDelay()

        val messages = dataJobConsumer.receiveMessages()
        assertThat(messages).hasSize(2)
        dataJobConsumer.handleMessage(messages[0], clock.createStopwatch())
        dataJobConsumer.handleMessage(messages[1], clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(2)

        // verify that only a single insert sql statement was executed
        assertThat(jobTicketQueryInterceptor.getInsertQueriesExecuted()).hasSize(1)

        assertThat(dataJobConsumer.receiveMessages()).isEmpty()
        // when publish multiple jobs in one transaction, only emit once metric
        assertThat(getTransactionWithTickedJobMetric()?.metric?.value).isEqualTo(1.0)
    }

    @Test
    fun `adds extra delay with multiple batches`() {
        // Publish enough batches to add a 2 second delay
        transactor.callPrimary {
            repeat(RealJobPublisher.ESTIMATED_BATCHES_PER_SECOND * AmazonSqsConsumer.MAX_BATCH_SIZE) {
                jobPublisher.publish(TestJob())
            }
        }

        assertThat(consumer.receiveMessages()).isEmpty()

        // we expect the jobs to be delayed by 2 seconds
        // after 1 second it should not yet be available for consumption
        advanceClockToAccountForRaceReducingDelay(seconds = 1)
        assertThat(consumer.receiveMessages()).isEmpty()

        advanceClockToAccountForRaceReducingDelay(seconds = 1)
        repeat(RealJobPublisher.ESTIMATED_BATCHES_PER_SECOND) {
            assertThat(consumer.receiveMessages()).hasSize(AmazonSqsConsumer.MAX_BATCH_SIZE)
        }
    }

    @Test
    fun `extra delay increases provided delay but does not exceed api limit`() {
        // Doesn't add more delay when already specified and near the max
        transactor.callPrimary {
            // delay=1 gets bumped to 2
            jobPublisher.publish(TestJob(), java.time.Duration.ofSeconds(1))
            // Enough batches to get 2 second delay
            repeat(RealJobPublisher.ESTIMATED_BATCHES_PER_SECOND * AmazonSqsConsumer.MAX_BATCH_SIZE - 1) {
                jobPublisher.publish(TestJob(), java.time.Duration.ofSeconds(900))
            }
        }

        // we expect the initial job to be delayed by 2 seconds as it is batched together with the others
        // after 1 second it should not yet be available for consumption
        advanceClockToAccountForRaceReducingDelay(seconds = 1)
        assertThat(consumer.receiveMessages()).isEmpty()
        advanceClockToAccountForRaceReducingDelay(seconds = 1)
        assertThat(consumer.receiveMessages()).hasSize(1)
        // 2 seconds have passed and the rest of the jobs are delayed by 900 seconds
        // on the 899th second the second set of jobs will not be available yet
        clock.advance(Duration.standardSeconds(897))
        assertThat(consumer.receiveMessages()).isEmpty()
        advanceClockToAccountForRaceReducingDelay(seconds = 1)
        assertThat(consumer.receiveMessages()).isNotEmpty()
    }

    @Test
    fun `delays over 15 minutes goes to delayer service`() {
        settingsMutator.writeSingleValue(JobSettings.MAX_DELAY_TO_SEND_TO_DELAYER_SECONDS, 950)

        transactor.callPrimary {
            jobPublisher.publish(TestJob(), java.time.Duration.ofSeconds(900))
            jobPublisher.publish(TestJob(), java.time.Duration.ofSeconds(901))
        }

        with(delayerClient.publishedJobs.single()) {
            assertThat(delaySeconds).isEqualTo(901)
            assertThat(queueUrl).isEqualTo(TEST_JOB_CONFIG.queueUrl)
            assertThat(jobJson).isEqualTo(
                """{"status":{"state":"DONE"},"x":0,"s":"","camel_case":"","sleep":0}""",
            )
            val ticket = JobTicket(
                ticket = metadata.getValue(JOB_TICKET_ATTRIBUTE_NAME),
                shardId = metadata.getValue(JOB_TICKET_SHARD_ATTRIBUTE_NAME).toLong(),
                runAt = DateTimes.parseIso8601DateTime(metadata.getValue(JOB_TICKET_RUNAT_ATTRIBUTE_NAME)),
                databaseType = null,
            )
            assertThat(jobTicketMaster.jobReadyToRun(ticket)).isTrue()
            assertThatMetric(InvariantObservationMetric)
                .withLabels(
                    InvariantObservationMetric.Labels.REPORTING_AREA withValue ProductArea.JOBS.name,
                    InvariantObservationMetric.Labels.KEY withValue RealJobTicketMaster.MISSING_DATABASE_TYPE_INVARIANT_KEY,
                )
                .hasCountOf(1)
        }

        clock.advance(Duration.standardSeconds(900))
        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    @Test
    fun `delays over 15 minutes are not allowed when delayer disabled`() {
        settingsMutator.writeSingleValue(JobSettings.MAX_DELAY_TO_SEND_TO_DELAYER_SECONDS, 0)

        assertThatThrownBy {
            transactor.callPrimary {
                jobPublisher.publish(TestJob(), java.time.Duration.ofSeconds(901))
            }
        }.isInstanceOf<IllegalArgumentException>()

        assertThat(delayerClient.publishedJobs).isEmpty()
    }

    @Test
    fun `job is not run when transaction rollsback`() {
        assertThatThrownBy {
            transactor.callPrimary {
                jobPublisher.publish(TestJob())
                throw RuntimeException("making the transaction rollback")
            }
        }.isInstanceOf(RuntimeException::class.java)

        // Message should not have been published since the before transaction complete process never ran.
        assertThat(consumer.receiveMessages()).isEmpty()
    }

    @Test
    fun `job is not published when transaction rollsback in before-transaction-complete task hook`() {
        val messages = mutableListOf<Message>()
        assertThatThrownBy {
            transactor.callPrimary { session ->
                jobPublisher.publish(TestJob())
                assertThat(consumer.receiveMessages()).isEmpty()
                session.addBeforeTransactionCompleteTask {
                    advanceClockToAccountForRaceReducingDelay()
                    messages += consumer.receiveMessages()
                }
                session.addBeforeTransactionCompleteTask {
                    throw RuntimeException("making the transaction rollback")
                }
            }
        }.hasCauseInstanceOf(RuntimeException::class.java)

        // Message should be published to queue.
        assertThat(messages).isEmpty()
    }

    @Test
    fun `job is published after all other before-transaction-complete task before transaction completes`() {
        val messagesWhenInBeforeTransactionTask = mutableListOf<Message>()
        transactor.callPrimary { session ->
            jobPublisher.publish(TestJob())
            assertThat(consumer.receiveMessages()).isEmpty()
            session.addBeforeTransactionCompleteTask {
                advanceClockToAccountForRaceReducingDelay()
                messagesWhenInBeforeTransactionTask += consumer.receiveMessages()
            }
        }

        advanceClockToAccountForRaceReducingDelay()

        // Message should be published to queue as the last task.
        assertThat(messagesWhenInBeforeTransactionTask).isEmpty()
        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    @Test
    fun `cannot publish new ticketed job in the last task before transaction completes`() {
        assertThatThrownBy {
            transactor.callPrimary { session ->
                session.addLastTaskBeforeTransactionCompletes {
                    jobPublisher.publish(TestJob())
                }
            }
        }.hasCauseInstanceOf(IllegalStateException::class.java)
            .hasRootCauseMessage("Cannot add more than one final task to run before the transaction completes task")

        advanceClockToAccountForRaceReducingDelay()

        assertThat(consumer.receiveMessages()).isEmpty()
    }

    @Test
    fun `non ticketed job runs without ticket`() {
        jobPublisher.publish(TestJob())

        assertThatMetric(TicketedJobMetric)
            .withAnyLabels()
            .recordedNoMetrics()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)
        consumer.handleMessage(messages.single(), clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `can publish in hibernate listener`() {
        (sessionFactory as SessionFactoryImplementor).serviceRegistry.getService(EventListenerRegistry::class.java)
            .getEventListenerGroup(EventType.POST_INSERT)
            .appendListener(object : PostInsertEventListener {
                @Deprecated("Deprecated in Java")
                override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = false

                override fun onPostInsert(event: PostInsertEvent) {
                    jobPublisher.publish(TestJob())
                }
            })

        databaseTester.migrate()

        transactor.callPrimary { session ->
            val entity = DbTestEntity().apply { name = "foo" }
            session.save(entity)
        }

        advanceClockToAccountForRaceReducingDelay()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)
        consumer.handleMessage(messages.single(), clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `ticket deleted after job is processed`() {
        RealJobTicketMaster.DELETE_FLUSH_SIZE = 1

        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        val message = messages.single()
        val ticket = JobTicket.fromMetadata(message.messageAttributes())!!
        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isTrue()

        consumer.handleMessage(messages.single(), clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(1)

        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()
    }

    @Test
    fun `jobs retry if there's no ticket committed`() {
        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()
        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        // Rollback the readiness of the ticket so that it's never ready.
        val ticket = JobTicket.fromMetadata(messages.single().messageAttributes())!!
        clock.advance(JobTicketDeleterTask.JOB_TICKET_EXPIRY.toMillis() + 1000)
        jobTicketDeleterTask.doWork()
        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()

        val jobRun = consumer.handleMessage(messages.single(), clock.createStopwatch())
        assertThat(jobRun.retry).isTrue()
        assertThat(jobRun.failed).isFalse()
    }

    @Test
    fun `jobs stop retrying and deleted if there's too many attempts and still no ticket in the database`() {
        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()
        var messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        // Rollback the readiness of the ticket so that it's never ready.
        val ticket = JobTicket.fromMetadata(messages.single().messageAttributes())!!
        clock.advance(JobTicketDeleterTask.JOB_TICKET_EXPIRY.toMillis() + 1000)
        jobTicketDeleterTask.doWork()
        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()

        repeat(10) { attempt ->
            val oneIndexedAttempt = attempt + 1
            val message = messages.single().copy { builder ->
                builder.attributesWithStrings(
                    messages.single().attributesAsStrings()
                        + mapOf(APPROXIMATE_RECEIVE_COUNT.toString() to oneIndexedAttempt.toString()),
                )
            }
            val jobRun = consumer.handleMessage(message, clock.createStopwatch())

            if (oneIndexedAttempt == 10) {
                assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
                assertThat(inMemoryJobs.pendingMessagesForQueue("test_test_test")).isEmpty()
                assertThat(inMemoryJobs.receivedMessagesForQueue("test_test_test")).isEmpty()
            } else {
                assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
                assertThat(inMemoryJobs.pendingMessagesForQueue("test_test_test")).hasSize(1)
                assertThat(inMemoryJobs.receivedMessagesForQueue("test_test_test")).isEmpty()

                // set clock to run time of the next job in queue so that it can be received
                val nextTimeToRun = inMemoryJobs.getTimeOfRunOfNextJobInQueue("test_test_test")
                assertThat(nextTimeToRun).isNotNull()
                clock.setNow(nextTimeToRun!!.toDateTime())
                messages = consumer.receiveMessages()
                assertThat(messages).hasSize(1)
            }
        }
    }

    @Test
    fun `ticketed jobs that still do not have tickets are skipped during all final deletion attempts`() {
        val deletionAttempts = 3
        settingsMutator.writeSingleValue(JobSettings.TICKETED_JOBS_DELETION_ATTEMPTS, deletionAttempts)

        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()
        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        // Rollback the readiness of the ticket so that it's never ready.
        val ticket = JobTicket.fromMetadata(messages.single().messageAttributes())!!
        clock.advance(JobTicketDeleterTask.JOB_TICKET_EXPIRY.toMillis() + 1000)
        jobTicketDeleterTask.doWork()
        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()

        for (oneIndexedAttempt in 8..10) {
            val message = messages.single().copy { builder ->
                builder.attributesWithStrings(
                    messages.single().attributesAsStrings()
                        + mapOf(APPROXIMATE_RECEIVE_COUNT.toString() to oneIndexedAttempt.toString()),
                )
            }
            val jobRun = consumer.handleMessage(message, clock.createStopwatch())

            assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
            assertThat(inMemoryJobs.pendingMessagesForQueue("test_test_test")).isEmpty()
            assertThat(inMemoryJobs.receivedMessagesForQueue("test_test_test")).isEmpty()
        }
    }

    @Test
    fun `ticketed jobs are retried at least once`() {
        // This is an unreasonably high deletion attempt, but we still want to retry at least once.
        settingsMutator.writeSingleValue(JobSettings.TICKETED_JOBS_DELETION_ATTEMPTS, 100)

        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()
        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        // Rollback the readiness of the ticket so that it's never ready.
        val ticket = JobTicket.fromMetadata(messages.single().messageAttributes())!!
        clock.advance(JobTicketDeleterTask.JOB_TICKET_EXPIRY.toMillis() + 1000)
        jobTicketDeleterTask.doWork()
        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()

        val jobRun = consumer.handleMessage(messages.single(), clock.createStopwatch())

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertThat(inMemoryJobs.pendingMessagesForQueue("test_test_test")).hasSize(1)
        assertThat(inMemoryJobs.receivedMessagesForQueue("test_test_test")).isEmpty()
    }

    @Test
    fun `first attempt has minimum delay when follower reads are enabled`() {
        configVars.overrideConfigValue(CockroachConfigKey.CRDB_ENABLE_FOLLOWER_READS_ON_REPLICA_CONNECTION, "true")

        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()
        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        // Rollback the readiness of the ticket so that it's never ready.
        val ticket = JobTicket.fromMetadata(messages.single().messageAttributes())!!
        clock.advance(JobTicketDeleterTask.JOB_TICKET_EXPIRY.toMillis() + 1000)
        jobTicketDeleterTask.doWork()
        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()

        val jobRun = consumer.handleMessage(messages.single(), clock.createStopwatch())

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertThat(jobRun.minRetryDelaySeconds).isEqualTo(5)
    }

    @Test
    fun `first attempt has no minimum delay when follower reads are disabled`() {
        configVars.overrideConfigValue(CockroachConfigKey.CRDB_ENABLE_FOLLOWER_READS_ON_REPLICA_CONNECTION, "false")

        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()
        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        // Rollback the readiness of the ticket so that it's never ready.
        val ticket = JobTicket.fromMetadata(messages.single().messageAttributes())!!
        clock.advance(JobTicketDeleterTask.JOB_TICKET_EXPIRY.toMillis() + 1000)
        jobTicketDeleterTask.doWork()
        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()

        val jobRun = consumer.handleMessage(messages.single(), clock.createStopwatch())

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertThat(jobRun.minRetryDelaySeconds).isEqualTo(0)
    }

    @Test
    fun `ticket missed by async task deleted after expiry`() {
        val ticket = transactor.callPrimary { session ->
            jobTicketMaster.createBatch(session, listOf(clock.currentDateTime())).single()
        }

        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isTrue()

        clock.advance(JobTicketDeleterTask.JOB_TICKET_EXPIRY.toMillis() + 1000)

        jobTicketDeleterTask.doWork()

        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()
    }

    @Test
    fun `deleter only deletes expired tickets not recent ones`() {
        val expiredTicket = transactor.callPrimary { session ->
            jobTicketMaster.createBatch(session, listOf(clock.currentDateTime())).single()
        }

        clock.advance(JobTicketDeleterTask.JOB_TICKET_EXPIRY.toMillis() + 1000)

        val recentTicket = transactor.callPrimary { session ->
            jobTicketMaster.createBatch(session, listOf(clock.currentDateTime())).single()
        }

        assertThat(jobTicketMaster.jobReadyToRun(expiredTicket)).isTrue()
        assertThat(jobTicketMaster.jobReadyToRun(recentTicket)).isTrue()

        jobTicketDeleterTask.doWork()

        assertThat(jobTicketMaster.jobReadyToRun(expiredTicket)).isFalse()
        assertThat(jobTicketMaster.jobReadyToRun(recentTicket)).isTrue()
    }

    @Test
    fun `deleter handles batch deletion correctly`() {
        val tickets = transactor.callPrimary { session ->
            jobTicketMaster.createBatch(
                session,
                List(1000) { clock.currentDateTime() },
            )
        }

        clock.advance(JobTicketDeleterTask.JOB_TICKET_EXPIRY.toMillis() + 1000)

        jobTicketDeleterTask.doWork()

        for (ticket in tickets) {
            assertThat(jobTicketMaster.jobReadyToRun(ticket)).isFalse()
        }
    }

    @Test
    fun `deleter handles mixed batches correctly`() {
        val pastTicket = transactor.callPrimary { session ->
            jobTicketMaster.createBatch(session, listOf(clock.currentDateTime())).single()
        }

        clock.advance(Duration.standardDays(7).millis)

        val weekOldTicket = transactor.callPrimary { session ->
            jobTicketMaster.createBatch(session, listOf(clock.currentDateTime())).single()
        }

        clock.advance(Duration.standardDays(8).millis)

        val currentTicket = transactor.callPrimary { session ->
            jobTicketMaster.createBatch(session, listOf(clock.currentDateTime())).single()
        }

        assertThat(jobTicketMaster.jobReadyToRun(pastTicket)).isTrue()
        assertThat(jobTicketMaster.jobReadyToRun(weekOldTicket)).isTrue()
        assertThat(jobTicketMaster.jobReadyToRun(currentTicket)).isTrue()

        jobTicketDeleterTask.doWork()

        assertThat(jobTicketMaster.jobReadyToRun(pastTicket)).isFalse()
        assertThat(jobTicketMaster.jobReadyToRun(weekOldTicket)).isTrue()
        assertThat(jobTicketMaster.jobReadyToRun(currentTicket)).isTrue()
    }

    @Test
    fun `large job is compressed`() {
        // Create a job that is larger than SQS can handle but will compress under that limit.
        val oversizeJob = TestJob(
            s = "x".repeat(messageQueuePublisher.maxSupportedMessageSize.toInt() + 1),
        )

        // Without compression or S3 uploading should fail.
        configVars.overrideConfigValue(CoreConfigKey.JOBS_COMPRESS_LARGE_MESSAGE, "false")
        configVars.overrideConfigValue(CoreConfigKey.JOBS_UPLOAD_LARGE_MESSAGE, "false")
        assertThatThrownBy {
            transactor.callPrimary {
                jobPublisher.publish(oversizeJob)
            }
        }.hasCauseInstanceOf(IllegalArgumentException::class.java)

        // With compression should publish.
        configVars.overrideConfigValue(CoreConfigKey.JOBS_COMPRESS_LARGE_MESSAGE, "true")
        transactor.callPrimary {
            jobPublisher.publish(oversizeJob)
        }

        advanceClockToAccountForRaceReducingDelay()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        val message = messages.single()
        assertThat(message.messageAttributes()[Encoder.CONTENT_ENCODING]).isNotNull()

        val measure = metricsClient.getMetricsByTypeAndIdentifier(
            MetricType.DISTRIBUTION,
            JobSerializer.METRIC_MESSAGE_BODY_COMPRESSION,
            listOf(
                UnsafeMetricLabel("queue", "test"),
                UnsafeMetricLabel("encoding", Gzip.contentEncoding),
            ),
        )
        assertThat(measure?.metric?.value).isNotNull()

        consumer.handleMessage(message, clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `large job is uploaded to S3`() {
        // Create a job that is larger than SQS can handle.
        val oversizeJob = TestJob(
            s = "x".repeat(messageQueuePublisher.maxSupportedMessageSize.toInt() + 1),
        )

        // Without compression or S3 uploading should fail.
        configVars.overrideConfigValue(CoreConfigKey.JOBS_COMPRESS_LARGE_MESSAGE, "false")
        configVars.overrideConfigValue(CoreConfigKey.JOBS_UPLOAD_LARGE_MESSAGE, "false")
        assertThatThrownBy {
            transactor.callPrimary {
                jobPublisher.publish(oversizeJob)
            }
        }.hasCauseInstanceOf(IllegalArgumentException::class.java)

        // With S3 uploading should publish.
        configVars.overrideConfigValue(CoreConfigKey.JOBS_UPLOAD_LARGE_MESSAGE, "true")
        transactor.callPrimary {
            jobPublisher.publish(oversizeJob)
        }

        advanceClockToAccountForRaceReducingDelay()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        val message = messages.single()
        assertThat(message.messageAttributes()[S3JobUploader.STORED_IN_S3]?.stringValue()).isEqualTo("true")

        consumer.handleMessage(message, clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `large message in a batch is uploaded`() {
        val largeJob = TestJob(s = "x".repeat((messageQueuePublisher.maxSupportedMessageSize + 1).toInt()))
        val smallJob = TestJob()

        // Disable message compression to ensure message needs to be uploaded.
        configVars.overrideConfigValue(CoreConfigKey.JOBS_COMPRESS_LARGE_MESSAGE, "false")
        configVars.overrideConfigValue(CoreConfigKey.JOBS_UPLOAD_LARGE_MESSAGE, "true")

        transactor.callPrimary {
            jobPublisher.publish(largeJob)
            jobPublisher.publish(smallJob)
        }

        advanceClockToAccountForRaceReducingDelay()
        assertThat(consumer.receiveMessages()).hasSize(2)
    }

    @Test
    fun `replica transaction aborts when ticket is missing`() {
        settingsMutator.writeSingleValue(JobSettings.CHECK_JOB_REPLICA_TICKETS, true)
        RealJobTicketMaster.DELETE_FLUSH_SIZE = 1

        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        val ticket = JobTicket.fromMetadata(messages.single().messageAttributes())!!
        jobHandler.handleBodies += {
            jobTicketMaster.deleteTicket(ticket)
            transactor.callReplicaReadOnly { }
        }

        val jobRun = consumer.handleMessage(messages.single(), clock.createStopwatch())
        assertThat(jobRun.succeeded).isFalse()
        assertThat(jobRun.cause).isInstanceOf<JobNotReadyException>()
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `replica transaction works when ticket is present`() {
        settingsMutator.writeSingleValue(JobSettings.CHECK_JOB_REPLICA_TICKETS, true)

        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        jobHandler.handleBodies += {
            transactor.callReplicaReadOnly { }
        }

        val jobRun = consumer.handleMessage(messages.single(), clock.createStopwatch())
        assertThat(jobRun.succeeded).isTrue()
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `ticketless job receives empty ticket in replica ticket check`() {
        settingsMutator.writeSingleValue(JobSettings.CHECK_JOB_REPLICA_TICKETS, true)

        jobPublisher.publish(TestJob())

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        jobHandler.handleBodies += {
            transactor.callReplicaReadOnly { }
        }

        val jobRun = consumer.handleMessage(messages.single(), clock.createStopwatch())
        assertThat(jobRun.succeeded).isTrue()
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `job with jobHandlerProvidesOwnTransactionalGuarantee equals false should generate ticket`() {
        transactor.callPrimary {
            jobPublisher.publish(TestJob())
        }

        advanceClockToAccountForRaceReducingDelay()

        val message = consumer.receiveMessages().single()
        val ticket = JobTicket.fromMetadata(message.messageAttributes())!!
        assertThat(jobTicketMaster.jobReadyToRun(ticket)).isTrue()
    }

    @Test
    fun `malformed message in batch does not affect siblings`() {
        transactor.callPrimary {
            jobPublisher.publishInBatch(listOf(TestJob(), TestJob()))
        }

        advanceClockToAccountForRaceReducingDelay()

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(2)

        val corrupted = messages[0].copy { builder ->
            val attrs = LinkedHashMap(messages[0].messageAttributes())
            attrs[JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME] =
                MessageAttributeValue.builder()
                    .dataType("String")
                    .stringValue("INVALID_DB")
                    .build()
            builder.messageAttributes(attrs)
        }

        val r0 = consumer.handleMessage(corrupted, clock.createStopwatch())
        TestErrorAppender.removeEntriesContaining { "INVALID_DB" in it.message }

        val r1 = consumer.handleMessage(messages[1], clock.createStopwatch())

        assertThat(r0.state).isEqualTo(RunState.ABORTED)
        assertThat(r0.cause).isInstanceOf(IllegalArgumentException::class.java)

        assertThat(r1.state).isEqualTo(RunState.DONE)

        assertThat(inMemoryJobs.pendingMessagesForQueue(TEST_JOB_CONFIG.queueUrl!!))
            .withFailMessage("Corrupted message should have been deleted from the queue")
            .isEmpty()
    }

    private fun advanceClockToAccountForRaceReducingDelay(seconds: Long = 2) {
        // Account for the race-reducing delay.
        clock.advance(Duration.standardSeconds(seconds))
    }

    private fun getTransactionWithTickedJobMetric(): TypedMetric? {
        return metricsClient.getMetricsByTypeAndIdentifier(
            type = MetricType.COUNTER,
            name = RealJobPublisher.METRIC_TRANSACTION_WITH_TICKETED_JOB,
        )
    }
}

/**
 * Interceptor for checking the SQL queries to insert ticketed jobs
 */
@Singleton
@DisableInjectorCache
private class JobTicketQueryInterceptor @Inject constructor() : QueryInterceptor {
    private val executedQueries = mutableListOf<AfterQueryRunParam>()

    override fun beforeQueryRun(beforeQueryRunParam: BeforeQueryRunParam) {
        // Do nothing
    }

    override fun afterQueryRun(afterQueryRunParam: AfterQueryRunParam) {
        if (isJobTicketInsertQuery(afterQueryRunParam.originalSql)) {
            executedQueries.add(afterQueryRunParam)
        }
    }

    fun getInsertQueriesExecuted(): List<AfterQueryRunParam> {
        return executedQueries
    }

    private fun isJobTicketInsertQuery(sql: String): Boolean {
        return sql.startsWith("INSERT INTO job_tickets")
    }
}
