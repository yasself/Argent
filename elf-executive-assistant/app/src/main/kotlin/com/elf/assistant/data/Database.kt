package com.elf.assistant.data

import android.content.Context
import androidx.room.*
import com.elf.assistant.core.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.time.Instant

/** Objets métier sérialisés par catégorie : la base entière est chiffrée, aucune colonne sensible en clair. */
@Entity(tableName = "item", primaryKeys = ["kind", "id"], indices = [Index("kind", "groupId")])
data class ItemRow(val kind: String, val id: String, val groupId: String, val at: Long, val json: String)

@Entity(tableName = "change")
data class ChangeRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val at: Long, val json: String)

@Entity(tableName = "chat")
data class ChatRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val at: Long, val fromMe: Boolean, val text: String, val engine: String, val dossierIds: String = "")

@Entity(tableName = "kv")
data class KvRow(@PrimaryKey val key: String, val value: String)

@Dao
interface ElfDao {
    @Query("SELECT json FROM item WHERE kind = :kind") fun watch(kind: String): Flow<List<String>>
    @Query("SELECT json FROM item WHERE kind = :kind") suspend fun list(kind: String): List<String>
    @Query("SELECT json FROM item WHERE kind = :kind AND id = :id") suspend fun get(kind: String, id: String): String?
    @Upsert suspend fun put(rows: List<ItemRow>)
    @Query("DELETE FROM item WHERE kind = :kind") suspend fun clear(kind: String)
    @Query("DELETE FROM item WHERE kind = :kind AND id = :id") suspend fun delete(kind: String, id: String)
    @Query("SELECT DISTINCT groupId FROM item WHERE kind = :kind GROUP BY groupId HAVING MAX(at) < :before") suspend fun groupsBefore(kind: String, before: Long): List<String>
    @Query("DELETE FROM item WHERE kind = :kind AND groupId = :group") suspend fun deleteGroup(kind: String, group: String)
    @Query("DELETE FROM item WHERE kind = :kind AND at < :before") suspend fun deleteBefore(kind: String, before: Long)

    @Insert suspend fun addChanges(rows: List<ChangeRow>)
    @Query("SELECT * FROM change ORDER BY at DESC, id DESC LIMIT 100") fun watchChanges(): Flow<List<ChangeRow>>
    @Query("DELETE FROM change WHERE at < :before") suspend fun deleteChangesBefore(before: Long)

    @Insert suspend fun addChat(row: ChatRow)
    @Query("SELECT * FROM chat ORDER BY id") fun watchChat(): Flow<List<ChatRow>>
    @Query("DELETE FROM chat") suspend fun clearChat()

    @Upsert suspend fun setKv(row: KvRow)
    @Query("SELECT value FROM kv WHERE key = :key") suspend fun kv(key: String): String?
    @Query("SELECT value FROM kv WHERE key = :key") fun watchKv(key: String): Flow<String?>
    @Query("DELETE FROM kv WHERE key LIKE :prefix || '%'") suspend fun deleteKv(prefix: String)

    @Transaction suspend fun replace(kind: String, rows: List<ItemRow>) { clear(kind); put(rows) }
}

@Database(entities = [ItemRow::class, ChangeRow::class, ChatRow::class, KvRow::class], version = 1)
abstract class ElfDatabase : RoomDatabase() { abstract fun dao(): ElfDao }

object Databases {
    const val REAL = "elf.db"
    const val DEMO = "elf-demo.db"

    fun encrypted(context: Context, name: String, key: DatabaseKey): ElfDatabase {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, ElfDatabase::class.java, name).openHelperFactory(SupportOpenHelperFactory(key.get())).build()
    }
}

/** Accès typé. Les données réelles et fictives vivent dans deux bases distinctes. */
class Workspace(private val db: ElfDatabase) {
    val dao = db.dao()

    private inline fun <T> decode(s: KSerializer<T>, rows: List<String>) = rows.mapNotNull { runCatching { AppJson.decodeFromString(s, it) }.getOrNull() }

    suspend fun mails() = decode(Mail.serializer(), dao.list(MAIL))
    suspend fun mail(id: String) = dao.get(MAIL, id)?.let { decode(Mail.serializer(), listOf(it)).firstOrNull() }
    suspend fun putMails(m: List<Mail>) = dao.put(m.map { ItemRow(MAIL, it.id, it.conversationId, it.at.toEpochMilli(), AppJson.encodeToString(Mail.serializer(), it)) })
    suspend fun replaceMails(m: List<Mail>) { dao.clear(MAIL); putMails(m) }

    suspend fun meetings() = decode(Meeting.serializer(), dao.list(MEETING))
    fun watchMeetings() = dao.watch(MEETING).map { decode(Meeting.serializer(), it).sortedBy { m -> m.start } }
    suspend fun replaceMeetings(m: List<Meeting>) = dao.replace(MEETING, m.map { ItemRow(MEETING, it.id, "", it.start.toEpochMilli(), AppJson.encodeToString(Meeting.serializer(), it)) })

    suspend fun todos() = decode(TodoItem.serializer(), dao.list(TODO))
    suspend fun replaceTodos(t: List<TodoItem>) = dao.replace(TODO, t.map { ItemRow(TODO, it.id, it.listId, it.createdAt.toEpochMilli(), AppJson.encodeToString(TodoItem.serializer(), it)) })

    suspend fun dossiers() = decode(Dossier.serializer(), dao.list(DOSSIER))
    fun watchDossiers() = dao.watch(DOSSIER).map { decode(Dossier.serializer(), it) }
    suspend fun replaceDossiers(d: List<Dossier>) = dao.replace(DOSSIER, d.map { ItemRow(DOSSIER, it.id, "", it.lastActivity.toEpochMilli(), AppJson.encodeToString(Dossier.serializer(), it)) })

    suspend fun actions() = decode(UserAction.serializer(), dao.list(ACTION))
    suspend fun putAction(a: UserAction) = dao.put(listOf(ItemRow(ACTION, a.dossierId, "", a.at.toEpochMilli(), AppJson.encodeToString(UserAction.serializer(), a))))

    suspend fun assessments() = decode(AiAssessment.serializer(), dao.list(AI))
    suspend fun putAssessments(a: List<AiAssessment>) = dao.put(a.map { ItemRow(AI, it.dossierId, "", it.at.toEpochMilli(), AppJson.encodeToString(AiAssessment.serializer(), it)) })

    fun watchChanges() = dao.watchChanges().map { rows -> decode(Change.serializer(), rows.map { it.json }) }
    suspend fun addChanges(c: List<Change>) = dao.addChanges(c.map { ChangeRow(at = it.at.toEpochMilli(), json = AppJson.encodeToString(Change.serializer(), it)) })

    private fun meta(s: String?) = s?.let { runCatching { AppJson.decodeFromString(SyncMeta.serializer(), it) }.getOrNull() } ?: SyncMeta()
    suspend fun meta() = meta(dao.kv(META))
    fun watchMeta() = dao.watchKv(META).map(::meta)
    suspend fun setMeta(m: SyncMeta) = dao.setKv(KvRow(META, AppJson.encodeToString(SyncMeta.serializer(), m)))

    suspend fun purge(windowStart: Instant, openConversations: Set<String>) {
        dao.groupsBefore(MAIL, windowStart.toEpochMilli()).filter { it !in openConversations }.forEach { dao.deleteGroup(MAIL, it); dao.deleteKv("thread:$it") }
        val old = windowStart.minusSeconds(90L * 86400).toEpochMilli()
        dao.deleteBefore(ACTION, old); dao.deleteBefore(AI, old)
        dao.deleteChangesBefore(windowStart.toEpochMilli())
    }

    suspend fun wipe() = withContext(Dispatchers.IO) { db.clearAllTables() }

    companion object {
        const val MAIL = "mail"; const val MEETING = "meeting"; const val TODO = "todo"; const val DOSSIER = "dossier"
        const val ACTION = "action"; const val AI = "ai"; const val META = "meta"
    }
}
