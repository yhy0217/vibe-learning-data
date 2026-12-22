package com.faire.vendor.ups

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
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.SHIPPING)
@YawnEntity
@Entity(name = "ups_sftp_processed_files")
@Table(name = "ups_sftp_processed_files")
class DbUpsSftpProcessedFile : DbTimestampedEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbUpsSftpProcessedFile>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    lateinit var name: String
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var type: Type
        protected set

    private constructor(name: String, type: Type) : super() {
        id = Id.generate()
        this.name = name
        this.type = type
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            name: String,
            type: Type,
        ): DbUpsSftpProcessedFile {
            return session.save(
                DbUpsSftpProcessedFile(
                    name = name,
                    type = type,
                ),
            )
        }
    }

    enum class Type {
        CUSTOM_SOLUTION_INTERVAL,
        CUSTOM_SOLUTION_OUTPUT,
        LEAD_TN_OUTPUT,
    }
}
