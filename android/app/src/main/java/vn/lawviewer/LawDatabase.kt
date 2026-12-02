package vn.lawviewer

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Room (SQLite) cho Law Viewer — tái dùng mẫu của TuVanBan-Android (RoomDb.kt)
 * nhưng tối giản cho việc XEM luật: chỉ 2 bảng.
 * - `laws`: metadata một bộ luật (1 file PDF/DOCX).
 * - `law_nodes`: cây đề mục đã parse, cache 1 lần lúc import (parse lại chỉ khi
 *   file đổi hash). Viewer đọc bảng này, không parse lại toàn văn mỗi lần mở.
 * - File đính kèm và text đã trích KHÔNG đưa vào DB: file gốc nằm trong
 *   files/ (LawRepository), text trích nằm ở files/<id>.txt để viewer đọc
 *   theo Điều mà không giữ hết trong RAM.
 * - `searchText` đã foldVi để tìm kiếm không dấu bằng SQL LIKE, không lọc RAM.
 */
@Entity(
    tableName = "laws",
    indices = [Index("code"), Index("titleLower"), Index("updatedAt")],
)
data class LawEntity(
    @PrimaryKey val id: String,
    val code: String,
    val title: String,
    val titleLower: String,
    val issuer: String,
    val date: String, // ISO yyyy-MM-dd hoặc rỗng
    val fileName: String?,
    val fileType: String?,
    val hasFile: Boolean,
    val pageCount: Int,
    val needsOcr: Boolean,
    val updatedAt: String,
    val searchText: String,
)

@Entity(
    tableName = "law_nodes",
    primaryKeys = ["docId", "idx"],
    indices = [Index("docId")],
)
data class LawNodeEntity(
    val docId: String,
    val idx: Int, // thứ tự nút trong cây
    val level: Int, // 1 Phần, 2 Chương, 3 Mục, 4 Điều
    val number: String,
    val title: String,
    val titleLower: String, // đã foldVi, để tìm trong đề mục không dấu
    val lineNo: Int,
    val pageIndex: Int,
)

fun LawDoc.toEntity(): LawEntity = LawEntity(
    id = id,
    code = code,
    title = title,
    titleLower = foldVi(title),
    issuer = issuer,
    date = date,
    fileName = fileName,
    fileType = fileType,
    hasFile = hasFile,
    pageCount = pageCount,
    needsOcr = needsOcr,
    updatedAt = updatedAt,
    searchText = haystack(this),
)

fun LawEntity.toDoc(): LawDoc = LawDoc(
    id = id,
    code = code,
    title = title,
    issuer = issuer,
    date = date,
    fileName = fileName,
    fileType = fileType,
    hasFile = hasFile,
    pageCount = pageCount,
    needsOcr = needsOcr,
    updatedAt = updatedAt,
)

fun LawNode.toEntity(docId: String, idx: Int): LawNodeEntity = LawNodeEntity(
    docId = docId,
    idx = idx,
    level = level,
    number = number,
    title = title,
    titleLower = foldVi(displayTitle),
    lineNo = lineNo,
    pageIndex = pageIndex,
)

fun LawNodeEntity.toNode(): LawNode = LawNode(
    level = level,
    number = number,
    title = title,
    lineNo = lineNo,
    pageIndex = pageIndex,
)

@Dao
interface LawDao {
    // ---- danh sách luật (paging 50/trang, như TuVanBan-Android) ----
    @Query(
        """SELECT * FROM laws
        WHERE (:kw = '' OR searchText LIKE '%' || :kw || '%')
        ORDER BY updatedAt DESC, id DESC""",
    )
    fun pagingUpdatedDesc(kw: String): PagingSource<Int, LawEntity>

    @Query(
        """SELECT * FROM laws
        WHERE (:kw = '' OR searchText LIKE '%' || :kw || '%')
        ORDER BY titleLower ASC, updatedAt DESC""",
    )
    fun pagingTitleAsc(kw: String): PagingSource<Int, LawEntity>

    @Query("SELECT * FROM laws WHERE id = :id LIMIT 1")
    suspend fun getLaw(id: String): LawEntity?

    @Query("SELECT * FROM laws WHERE fileName = :name LIMIT 1")
    suspend fun findByFileName(name: String): LawEntity?

    @Query("SELECT * FROM laws WHERE id = :id LIMIT 1")
    fun lawFlow(id: String): Flow<LawEntity?>

    @Query("SELECT COUNT(*) FROM laws")
    fun lawCountFlow(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLaw(law: LawEntity)

    @Query("DELETE FROM laws WHERE id = :id")
    suspend fun deleteLaw(id: String)

    // ---- cây đề mục (cache lúc import) ----
    @Query("SELECT * FROM law_nodes WHERE docId = :docId ORDER BY idx ASC")
    suspend fun getNodes(docId: String): List<LawNodeEntity>

    @Query("SELECT * FROM law_nodes WHERE docId = :docId ORDER BY idx ASC")
    fun nodesFlow(docId: String): Flow<List<LawNodeEntity>>

    @Query(
        """SELECT * FROM law_nodes WHERE docId = :docId
        AND (:kw = '' OR titleLower LIKE '%' || :kw || '%')
        ORDER BY idx ASC""",
    )
    suspend fun searchNodes(docId: String, kw: String): List<LawNodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNodes(nodes: List<LawNodeEntity>)

    @Query("DELETE FROM law_nodes WHERE docId = :docId")
    suspend fun deleteNodes(docId: String)

    @Transaction
    suspend fun replaceNodes(docId: String, nodes: List<LawNodeEntity>) {
        deleteNodes(docId)
        if (nodes.isNotEmpty()) insertNodes(nodes)
    }
}

@Database(entities = [LawEntity::class, LawNodeEntity::class], version = 1, exportSchema = false)
abstract class LawDatabase : RoomDatabase() {
    abstract fun lawDao(): LawDao

    companion object {
        @Volatile
        private var INSTANCE: LawDatabase? = null

        fun get(context: Context): LawDatabase =
            INSTANCE ?: synchronized(LawDatabase::class.java) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LawDatabase::class.java,
                    "lawviewer.db",
                ).build().also { INSTANCE = it }
            }
    }
}
