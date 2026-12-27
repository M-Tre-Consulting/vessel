package it.mtreconsulting.vessel.vm

import android.os.Environment
import android.os.Process
import android.system.virtualmachine.VirtualMachineCustomImageConfig
import android.system.virtualmachine.VirtualMachineCustomImageConfig.SharedPath
import java.io.File

/** Phone folders inside a machine, through the same virtiofs share that Android's own Terminal uses. */
enum class Share(private val folder: String?) {
    NONE(null), DOWNLOADS(Environment.DIRECTORY_DOWNLOADS), ALL("");

    /** Needs access to all files, because the share is read with our own permissions. */
    fun attach(image: VirtualMachineCustomImageConfig.Builder) {
        val path = File(Environment.getExternalStorageDirectory(), folder ?: return).path; val uid = Process.myUid()
        val shared = try { SharedPath(path, uid, uid, GUEST_USER, GUEST_GROUP, MASK, TAG, TAG, "") }
        // Before Android 17 there was one more parameter.
        catch (_: NoSuchMethodError) { SharedPath(path, uid, uid, GUEST_USER, GUEST_GROUP, MASK, TAG, TAG, false, "") }
        image.addSharedPath(shared)
    }

    companion object {
        const val TAG = "android"
        const val MOUNT = "/mnt/android"
        const val COMMAND = "sudo mkdir -p $MOUNT && sudo mount -t virtiofs -o ro $TAG $MOUNT"
        private const val GUEST_USER = 1000; private const val GUEST_GROUP = 100; private const val MASK = 7
        val allowed get() = Environment.isExternalStorageManager()
    }
}
