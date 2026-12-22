package com.faire.catalogs.persistence.tax.entities

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

/**
 * Records each Avalara classification result file already pulled from the AMTCC
 * (Avalara Managed Tax Code Classification) outbound SFTP folder.
 *
 * AMTCC pipeline:
 *  1. Upload: a cron task uploads product-option CSVs to /Faire/Faire_Inbound/.
 *  2. Avalara processes each batch and drops result CSVs in /Faire/Avalara_Outbound/.
 *  3. Download: a cron task lists that folder, filters out filenames already in
 *     this table, and enqueues a download job per new file. After the result
 *     rows are persisted to product_option_avalara_tax_codes, the handler
 *     records the filename here so we never reprocess it.
 *
 * Avalara never deletes outbound files, so without this dedup table every cron
 * run would redownload and reapply every historical result. Filename is used
 * as the dedup key (see unq_filename); see AmtccProcessedFileTracker.
 */
@TagProductArea(ProductArea.TAXES)
@YawnEntity
@Entity(name = "amtcc_processed_files")
@Table(name = "amtcc_processed_files")
class DbAmtccProcessedFile : DbTimestampedEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbAmtccProcessedFile>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    lateinit var filename: String
        protected set

    private constructor(filename: String) : super() {
        id = Id.generate()
        this.filename = filename
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            filename: String,
        ): DbAmtccProcessedFile {
            return session.save(DbAmtccProcessedFile(filename = filename))
        }
    }
}
