package com.edde746.plezy.settings

/**
 * Small values the system shares between the devices of one person (iCloud's key-value store on Apple TV): read and
 * written on this device at once, carried to the others when the network lets it. The last write of a key wins.
 * Called on the main thread.
 */
interface SharedValues {
    /** The value of [key] as this device knows it now; null while none has been written or has arrived. */
    fun read(key: String): String?

    fun write(key: String, value: String)

    /** Calls [listener], on the main thread, whenever values of another device arrive or the person's account changes. */
    fun onArrival(listener: () -> Unit)
}
