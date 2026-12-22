package com.faire.core.jobqueue.amazonsqs

import com.faire.common.TokenType
import com.faire.common.registerTypeAdapter
import com.faire.core.gson.adapters.DateTimeTypeAdapter
import com.faire.core.gson.adapters.InstantISO8601TypeAdapter
import com.faire.core.gson.adapters.TokenTypeAdapter
import com.faire.core.jobqueue.DlxJobManager
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.SQS_DEADLETTER_SUFFIX
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.IdAdapter
import com.google.common.base.Splitter
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import jakarta.inject.Inject
import jakarta.inject.Singleton
import software.amazon.awssdk.services.sqs.SqsClient
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest
import software.amazon.awssdk.services.sqs.model.MessageAttributeValue
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName
import software.amazon.awssdk.services.sqs.model.QueueAttributeName
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest
import software.amazon.awssdk.services.sqs.model.SendMessageRequest
import kotlin.reflect.KClass
import kotlin.reflect.full.memberProperties
import kotlin.reflect.jvm.javaGetter

private val logger = Logger.getLogger(ProductArea.JOBS)
private val apiGson = GsonBuilder().serializeNulls()
    .registerTypeAdapter(IdAdapter<DbEntity>())
    .registerTypeAdapter(DateTimeTypeAdapter())
    .registerTypeAdapter(InstantISO8601TypeAdapter())
    .registerTypeAdapter(TokenType::class.java, TokenTypeAdapter())
    .registerTypeHierarchyAdapter(TokenType::class.java, TokenTypeAdapter())
    .create()

@Suppress("THIS_IS_ACTUALLY_A_LEGIT_USE_CASE_OF_TYPEALIAS")
private typealias PropertyGetter<T> = (instance: T) -> Any?

@Singleton
internal class AmazonSqsDlxJobManager @Inject constructor(
    private val configs: MutableMap<Class<out MqJob>, AmazonSqsQueueConfig<*>>,
    private val queueGson: Gson,
    private val sqsClient: SqsClient,
) : DlxJobManager {
    override val queueNames: List<String> = configs.map {
        it.value.queueName + SQS_DEADLETTER_SUFFIX
    }

    override fun scan(
        queue: String,
        jobPropertiesToMatch: Map<String, String?>,
    ): String {
        val propertyRegexes = jobPropertiesToMatch.mapValues { (_, value) -> value?.let { Regex(value) } }
        val config = deadLetterQueue(queue)
        val results = JsonArray()
        val properties = mutableMapOf<String, PropertyGetter<MqJob>>()

        while (true) {
            val response = sqsClient.receiveMessage(
                ReceiveMessageRequest.builder()
                    .messageSystemAttributeNames(MessageSystemAttributeName.ALL)
                    .messageAttributeNames("All")
                    .queueUrl(config.deadLetterQueueUrl)
                    .waitTimeSeconds(2)
                    // 10 is the max SQS supports
                    .maxNumberOfMessages(10)
                    .build(),
            )
            if (response.messages().isEmpty()) {
                break
            }
            for (message in response.messages()) {
                val result = fromJson(message.body(), config.jobClass)
                if (isMatch(properties, result, propertyRegexes)) {
                    val jsonElement = apiGson.toJsonTree(result, config.jobClass)
                    jsonElement.asJsonObject.addProperty("sqsReceiptHandle", message.receiptHandle())
                    results.add(jsonElement)
                }
            }
        }

        return apiGson.toJson(results)
    }

    override fun reenqueue(
        queue: String,
        rawJobs: String,
        userName: String?,
    ): Int {
        val config = deadLetterQueue(queue)

        val jsonArray = JsonParser.parseString(rawJobs).asJsonArray

        for (jsonElement in jsonArray) {
            val receiptHandle = jsonElement.asJsonObject.remove("sqsReceiptHandle")?.asString
                ?: throw IllegalArgumentException("no sqs receipt handle for job")
            // Convert from api json to queue gson formatting.
            val jsonJob = queueGson.toJson(apiGson.fromJson(jsonElement, config.jobClass))

            val attributes = mutableMapOf<String, MessageAttributeValue>()
            if (LoggingMdc.rootOperationId() != null) {
                attributes[JobPublisher.ROOT_OPERATION_ID_HEADER_NAME] =
                    MessageAttributeValue.builder()
                        .dataType("String")
                        .stringValue(LoggingMdc.rootOperationId()!!)
                        .build()
            }
            if (LoggingMdc.rootOperationType() != null) {
                attributes[JobPublisher.ROOT_OPERATION_TYPE_HEADER_NAME] =
                    MessageAttributeValue.builder()
                        .dataType("String")
                        .stringValue(LoggingMdc.rootOperationType()!!)
                        .build()
            }

            val sendMessageResult = sqsClient.sendMessage(
                SendMessageRequest.builder()
                    .queueUrl(config.queueUrl)
                    .messageBody(jsonJob)
                    .messageAttributes(attributes)
                    .build(),
            )
            logger.infoWithUserName(
                userName = userName,
                message = "Reenqueued SQS job [queue=${config.queueName}][messageId=${sendMessageResult.messageId()}]",
            )

            // Note that this fails silently if the message has been received by another client.
            sqsClient.deleteMessage(
                DeleteMessageRequest.builder()
                    .queueUrl(config.deadLetterQueueUrl)
                    .receiptHandle(receiptHandle)
                    .build(),
            )
        }

        return jsonArray.size()
    }

    override fun delete(
        queue: String,
        rawJobs: String,
        userName: String?,
    ): Int {
        val config = deadLetterQueue(queue)

        val jsonArray = JsonParser.parseString(rawJobs).asJsonArray

        for (jsonElement in jsonArray) {
            val receiptHandle = jsonElement.asJsonObject.get("sqsReceiptHandle")?.asString
                ?: throw IllegalArgumentException("no sqs receipt handle for job")

            // This fails silently if the message has been received by another client.
            sqsClient.deleteMessage(
                DeleteMessageRequest.builder()
                    .queueUrl(config.deadLetterQueueUrl)
                    .receiptHandle(receiptHandle)
                    .build(),
            )
        }

        logger.infoWithUserName(userName, "Deleted ${jsonArray.size()} jobs from $queue")
        return jsonArray.size()
    }

    override fun approximateDeadLetterCount(liveQueueName: String): Int {
        val config = liveQueue(liveQueueName)
        return sumOfQueueAttributes(
            queueUrl = checkNotNull(config.deadLetterQueueUrl) {
                "Dead-letter queue of $liveQueueName is not initialized"
            },
            attributeNames = listOf(
                QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES,
                QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE,
                QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_DELAYED,
            ),
        )
    }

    override fun approximateBacklog(liveQueueName: String): Int {
        val config = liveQueue(liveQueueName)
        return sumOfQueueAttributes(
            queueUrl = checkNotNull(config.queueUrl) { "Queue $liveQueueName is not initialized" },
            attributeNames = listOf(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES),
        )
    }

    private fun sumOfQueueAttributes(queueUrl: String, attributeNames: List<QueueAttributeName>): Int {
        val attributes = sqsClient.getQueueAttributes(
            GetQueueAttributesRequest.builder()
                .queueUrl(queueUrl)
                .attributeNames(attributeNames)
                .build(),
        ).attributes()
        return attributeNames.sumOf { attributes.getValue(it).toInt() }
    }

    private fun liveQueue(liveQueueName: String): AmazonSqsQueueConfig<*> {
        return configs.values.firstOrNull { it.queueName == liveQueueName }
            ?: throw IllegalArgumentException("$liveQueueName not found")
    }

    private fun deadLetterQueue(queue: String): AmazonSqsQueueConfig<*> {
        return configs.values.firstOrNull { it.queueName + SQS_DEADLETTER_SUFFIX == queue }
            ?: throw IllegalArgumentException("$queue not found")
    }

    private fun <T : MqJob> fromJson(jsonBody: String, jobClass: Class<out T>): T {
        return queueGson.fromJson(jsonBody, jobClass)
    }
}

private fun isMatch(
    properties: MutableMap<String, PropertyGetter<MqJob>>,
    job: MqJob,
    jobPropertiesToMatch: Map<String, Regex?>,
): Boolean {
    for ((name, valueRegex) in jobPropertiesToMatch) {
        val propertyValue = properties.computeIfAbsent(job::class.qualifiedName + name) {
            createGetter(job::class, name)
        }.invoke(job)

        if (valueRegex == null) {
            if (propertyValue != null) {
                return false
            }
            continue
        }

        if (!valueRegex.matches(propertyValue.toString())) {
            return false
        }
    }
    return true
}

private fun <T : Any> createGetter(jobClass: KClass<out T>, propertyName: String): PropertyGetter<T> {
    val values = Splitter.on('.').limit(2).split(propertyName).toList()
    val first = values[0]
    val second = values.getOrNull(1)
    val getterProperty = jobClass.memberProperties.firstOrNull { memberProperty ->
        memberProperty.name.compareTo(
            first,
            ignoreCase = true,
        ) == 0
    }
        ?: throw IllegalArgumentException("${jobClass.simpleName} has no property $first")
    if (second == null) {
        return { getterProperty.javaGetter!!.invoke(it) }
    } else {
        val next = createGetter(getterProperty.returnType.classifier as KClass<out Any>, second)
        return { type ->
            val instance = getterProperty.javaGetter!!.invoke(type)
            if (instance != null) next.invoke(instance) else null
        }
    }
}

private fun Logger.infoWithUserName(userName: String?, message: String) {
    info("${userName ?: "unknown"} $message")
}
