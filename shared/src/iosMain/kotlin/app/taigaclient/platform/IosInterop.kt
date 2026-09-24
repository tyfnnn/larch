package app.taigaclient.platform

import app.taigaclient.feature.ItemDetailStore
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.posix.memcpy

/** Swift entry point for uploads: one bulk copy instead of a per-byte bridge into a Kotlin ByteArray. */
fun ItemDetailStore.uploadAttachment(fileName: String, data: NSData, mimeType: String) =
    uploadAttachment(fileName, data.toByteArray(), mimeType)

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val result = ByteArray(size)
    if (size > 0) result.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return result
}
