package io.github.nawat_org.ufuq.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.nawat_org.ufuq.domain.model.AudioFormat
import io.github.nawat_org.ufuq.domain.model.DownloadStatus
import io.github.nawat_org.ufuq.domain.model.DownloadTask

/** Enums are stored by name, so reordering them never changes stored data. */
@Entity(tableName = "download_tasks", indices = [Index("status")])
data class DownloadTaskEntity(
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val thumbnailUrl: String?,
    val formatSelector: String,
    val audioFormat: String?,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
    val outputUri: String? = null,
    val fileName: String? = null,
    val sizeBytes: Long? = null,
    val errorMessage: String? = null,
    /** A vault download (§6H.5): the title is empty and there is no thumbnail URL. */
    @ColumnInfo(defaultValue = "0") val toVault: Boolean = false,
    /** Cut sponsor segments with SponsorBlock (YouTube only, Phase 5). */
    @ColumnInfo(defaultValue = "0") val sponsorBlock: Boolean = false,
) {
    fun toDomain() = DownloadTask(
        id = id,
        url = url,
        title = title,
        thumbnailUrl = thumbnailUrl,
        formatSelector = formatSelector,
        audioFormat = audioFormat?.let { name -> AudioFormat.entries.firstOrNull { it.name == name } },
        status = DownloadStatus.entries.firstOrNull { it.name == status } ?: DownloadStatus.FAILED,
        createdAt = createdAt,
        updatedAt = updatedAt,
        outputUri = outputUri,
        fileName = fileName,
        sizeBytes = sizeBytes,
        errorMessage = errorMessage,
        toVault = toVault,
        sponsorBlock = sponsorBlock,
    )
}
