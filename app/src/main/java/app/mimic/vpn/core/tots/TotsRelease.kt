package app.mimic.vpn.core.tots

/** Пин ядра ToTS, которое Mimic упаковывает в APK (см. native/lock.json). */
object TotsRelease {
    const val REPOSITORY = "Endlad2/ToTS"
    const val TAG = "26.25.12.14.54"
    const val COMMIT = "a65f0bc3b436f64513b8768d4cf67f1a3d4604b1"
    const val ARCHIVE_NAME = "tots-android-multiabi.zip"
    const val ARCHIVE_SHA256 = "c1f7c94bd49f5729fa8ec82421ccbd13ae77e373c5e713411eefaf85cbd8b196"
    const val LICENSE_NAME = "ENDLAD LICENSE 1.0"
    const val LICENSE_ASSET_DIR = "licenses/tots"
    const val BINARY_NAME = "libtots.so"

    /** ABI, для которых в релизе есть `libtots.so`. */
    val SUPPORTED_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")

    fun isAbiSupported(abis: Array<String>): Boolean = abis.any { it in SUPPORTED_ABIS }
}
