package com.faire.core.event.e2e

import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName
import com.faire.core.event.Event
import com.faire.core.event.StreamName
import com.faire.core.event.eventStreamName
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import com.google.gson.JsonIOException
import java.io.File

private val logger = Logger.getLogger(ProductArea.E2E)

/**
 * This class is only used for E2E testing. It is used to record the events triggered by backend when seeding
 * its data in preparation for E2E. The recorded events are written to a json file.
 *
 * The events are generated when [com.faire.E2ETest] is run.
 */
class E2EEventRecorder(
    private val gson: Gson,
    private val jsonFile: File,
    private val serviceName: ServiceName,
    private val awsRegion: AwsRegion,
) {
    fun record(event: Event) {
        val eventJson = gson.toJson(event)
        jsonFile.appendText("${event.javaClass.name}|")
        jsonFile.appendText(eventJson)
        jsonFile.appendText("\n")
    }

    fun read(forEachLine: (StreamName, Event) -> Unit) {
        val lines = jsonFile.readLines()
        logger.info("E2EEventRecorder: ${lines.size} events read")

        for (line in lines) {
            val lineData = line.split("|", limit = 2) // only split the first instance of "|"
            try {
                val eventClass = Class.forName(lineData[0]) as Class<out Event>
                val event = gson.fromJson(lineData[1], eventClass)
                val eventStreamName = eventStreamName(eventClass, serviceName, awsRegion)

                forEachLine(eventStreamName, event)
            } catch (cnfe: ClassNotFoundException) {
                // since all event streams are mixed together, some services may not be able to handle all events
                // so, just ignore the ones we don't know about
                logger.warn("E2EEventRecorder: event class not found: ${lineData[0]}")
            } catch (e: JsonIOException) {
                // ignore failed deserialization
                logger.warn("E2EEventRecorder: event class fail to deserialize: ${lineData[0]}")
            }
        }
    }
}
