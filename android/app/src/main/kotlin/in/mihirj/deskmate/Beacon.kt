package `in`.mihirj.deskmate

import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanRecord
import android.os.ParcelUuid
import java.util.UUID

/**
 * The signal Deskmate sends from a computer. macOS lets apps advertise only a name and service UUIDs,
 * so the UUID carries the computer's Bluetooth address: 10 fixed bytes, then the 6 bytes of its
 * address. `Beacon.swift` writes the same layout.
 */
object Beacon {
    private val prefix = UUID.fromString("DE5C3A7E-6B1D-4F0A-9C27-000000000000")
    private val prefixMask = UUID.fromString("FFFFFFFF-FFFF-FFFF-FFFF-000000000000")

    /** Matches a Mac with any address. */
    val filter: ScanFilter =
        ScanFilter.Builder().setServiceUuid(ParcelUuid(prefix), ParcelUuid(prefixMask)).build()

    /** The Bluetooth address of the Mac that sent this, in the form Android writes addresses. */
    fun addressIn(record: ScanRecord?): String? {
        val uuid = record?.serviceUuids?.map { it.uuid }?.firstOrNull {
            it.mostSignificantBits == prefix.mostSignificantBits &&
                it.leastSignificantBits ushr 48 == prefix.leastSignificantBits ushr 48
        } ?: return null
        return "%012X".format(uuid.leastSignificantBits and 0xFFFFFFFFFFFF).chunked(2).joinToString(":")
    }
}
