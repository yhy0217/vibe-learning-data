package com.faire.core.event

class EventBusPublishException : Exception {
    private val streamName: StreamName
    private val errorClassCounts: Map<String, Int>

    constructor(streamName: StreamName, cause: Throwable, errorRecordCount: Int = 1) : super(cause) {
        this.streamName = streamName
        this.errorClassCounts = mapOf(cause::class.java.simpleName to errorRecordCount)
    }

    constructor(streamName: StreamName, message: String, errorClassNames: List<String>) : super(message) {
        this.streamName = streamName
        this.errorClassCounts = errorClassNames.groupingBy { it }.eachCount()
    }

    fun getErrorCounts(): Map<String, Int> = errorClassCounts
    fun getStreamName(): StreamName = streamName
}
