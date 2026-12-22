package com.faire.vendor.ups

import org.joda.time.DateTime

object UpsSftpFileTypeExtensions {
    // Exposed as constants so tests can construct SFTP paths directly.
    const val CUSTOM_SOLUTION_INTERVAL_PATH = "/"
    const val CUSTOM_SOLUTION_OUTPUT_PATH = "/Token/Out/"
    const val LEAD_TN_OUTPUT_PATH = "/LeadTN/"

    fun DbUpsSftpProcessedFile.Type.toFilePath(): String {
        return when (this) {
            DbUpsSftpProcessedFile.Type.CUSTOM_SOLUTION_INTERVAL -> CUSTOM_SOLUTION_INTERVAL_PATH
            DbUpsSftpProcessedFile.Type.CUSTOM_SOLUTION_OUTPUT -> CUSTOM_SOLUTION_OUTPUT_PATH
            DbUpsSftpProcessedFile.Type.LEAD_TN_OUTPUT -> LEAD_TN_OUTPUT_PATH
        }
    }

    fun DbUpsSftpProcessedFile.Type.toFileName(time: DateTime): String {
        val formatted = UpsDateFormatters.SFTP_FILE_NAME_FORMATTER.print(time)
        return when (this) {
            DbUpsSftpProcessedFile.Type.CUSTOM_SOLUTION_INTERVAL -> "FaireDimData$formatted.csv"
            DbUpsSftpProcessedFile.Type.CUSTOM_SOLUTION_OUTPUT -> "OUT-$formatted.csv"
            DbUpsSftpProcessedFile.Type.LEAD_TN_OUTPUT -> "OUT-$formatted.csv"
        }
    }

    fun DbUpsSftpProcessedFile.Type.toFileNameRegex(): Regex {
        return when (this) {
            DbUpsSftpProcessedFile.Type.CUSTOM_SOLUTION_INTERVAL -> "FaireDimData.*csv".toRegex()
            DbUpsSftpProcessedFile.Type.CUSTOM_SOLUTION_OUTPUT -> "OUT-.*csv".toRegex()
            DbUpsSftpProcessedFile.Type.LEAD_TN_OUTPUT -> "OUT-.*\\.csv".toRegex()
        }
    }
}
