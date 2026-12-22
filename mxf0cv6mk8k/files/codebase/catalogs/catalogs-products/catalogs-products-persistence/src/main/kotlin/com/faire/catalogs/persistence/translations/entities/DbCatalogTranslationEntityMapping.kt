package com.faire.catalogs.persistence.translations.entities

import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.toLocalizableEntityColumnName
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import kotlin.reflect.KClass
import kotlin.reflect.KProperty
import kotlin.reflect.full.findAnnotation

@YawnEntity
@Entity
@Immutable
@Table(name = "translation_entity_mappings")
class DbCatalogTranslationEntityMapping internal constructor() : DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogTranslationEntityMapping>
        protected set

    @Column
    lateinit var entityTableName: String
        protected set

    @Column
    lateinit var entityColumnName: String
        protected set

    companion object {
        fun <ENTITY, LOCALIZED_DATA> createOrGetForEntity(
            session: WriteSession,
            entityKlass: KClass<ENTITY>,
            property: KProperty<DbCatalogTranslation?>,
        ): DbCatalogTranslationEntityMapping
            where ENTITY : DbCatalogLocalizableEntity<LOCALIZED_DATA>,
                  LOCALIZED_DATA : DbBaseLocalizedData {
            val entityTableName = entityKlass.findAnnotation<Table>()!!.name
            val entityColumnName = property.toLocalizableEntityColumnName()

            val dbExisting = session.createYawnCriteria(DbCatalogTranslationEntityMappingTable) { mappings ->
                addEq(mappings.entityTableName, entityTableName)
                addEq(mappings.entityColumnName, entityColumnName)
            }.uniqueResult()

            if (dbExisting != null) return dbExisting

            val dbNewEntity = DbCatalogTranslationEntityMapping().apply {
                this.id = Id.generate()
                this.entityTableName = entityTableName
                this.entityColumnName = entityColumnName
            }
            return session.save(dbNewEntity)
        }
    }
}
