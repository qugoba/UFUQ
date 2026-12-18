package io.github.nawat_org.ufuq.data.vault

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import kotlin.math.min

/**
 * Plays a vault file without writing plaintext anywhere (SPEC §6H.7): Media3 reads straight from
 * Tink's seekable decrypting channel. Positions and lengths are checked against the plaintext size
 * from the index, never the encrypted file's length.
 */
@OptIn(markerClass = [UnstableApi::class])
class VaultDataSource(
    private val openChannel: () -> SeekableByteChannel,
    private val plaintextSize: Long,
) : BaseDataSource(/* isNetwork = */ false) {

    private var channel: SeekableByteChannel? = null
    private var uri: Uri? = null
    private var bytesRemaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val position = dataSpec.position
        if (position > plaintextSize) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        val opening = try {
            openChannel().also { it.position(position) }
        } catch (e: Exception) {
            // Locked meanwhile, or the file doesn't decrypt.
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        channel = opening
        val available = plaintextSize - position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) min(dataSpec.length, available) else available
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val current = channel ?: return C.RESULT_END_OF_INPUT
        val read = try {
            current.read(ByteBuffer.wrap(buffer, offset, min(length.toLong(), bytesRemaining).toInt()))
        } catch (e: Exception) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        }
        if (read < 0) return C.RESULT_END_OF_INPUT
        bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        try {
            channel?.close()
        } catch (e: Exception) {
            throw DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        } finally {
            channel = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    class Factory(private val vault: VaultManager, private val item: VaultItem) : DataSource.Factory {
        override fun createDataSource(): DataSource = VaultDataSource({ vault.openChannel(item.id) }, item.sizeBytes)
    }
}
