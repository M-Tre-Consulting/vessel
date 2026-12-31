package it.mtreconsulting.vessel.vm

import android.content.Context
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.Settings
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Alpine Linux: one verified ISO, installed offline onto each machine's own disk. */
class Alpine(private val context: Context, private val dir: File) {
    val iso get() = File(dir, "alpine-$VERSION.iso")
    val kernel get() = File(dir, "kernel-$VERSION")
    val initrd get() = File(dir, "initrd-$VERSION")
    val installerInitrd get() = File(dir, "installer-$VERSION-$OVERLAY")
    /** [initrd] with our tools. Made again whenever the app was updated or the SSH key changed. */
    val startInitrd get() = File(dir, "start-$VERSION-${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime}-${Settings.prefs.value.sshKey.hashCode()}")
    val ready get() = iso.exists() && kernel.exists() && initrd.exists() && installerInitrd.exists() && startInitrd.exists()

    fun prepare(onProgress: (String, Float?) -> Unit) {
        dir.mkdirs()
        if (!iso.exists()) download(onProgress)
        onProgress(context.getString(R.string.unpacking), null)
        Iso(iso).use { image ->
            if (!kernel.exists()) atomic(kernel) { out -> unwrapKernel(image.read("boot", "vmlinuz")).use { it.copyTo(out) } }
            if (!initrd.exists()) atomic(initrd) { it.write(image.read("boot", "initramf")) }
        }
        append(installerInitrd) { Cpio().file("vessel.apkovl.tar.gz", overlay()).build() }
        append(startInitrd) { Tools.initramfs(Tools.reader(context), Settings.prefs.value.sshKey) }
        val current = listOf(installerInitrd, startInitrd)
        dir.listFiles()?.filter { it !in current && (it.name.startsWith("installer-") || it.name.startsWith("start-")) }?.forEach { it.delete() }
    }
    private fun append(target: File, archive: () -> ByteArray) { if (!target.exists()) atomic(target) { out ->
        initrd.inputStream().use { it.copyTo(out) }
        repeat(((4 - initrd.length() % 4) % 4).toInt()) { out.write(0) }
        out.write(archive())
    } }

    private fun download(onProgress: (String, Float?) -> Unit) {
        val connection = URL("$BASE/alpine-virt-$VERSION-aarch64.iso").openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000; connection.readTimeout = 30_000
        try {
            if (connection.responseCode != 200) throw IOException(context.getString(R.string.error_server, connection.responseCode))
            val total = connection.contentLengthLong; val digest = MessageDigest.getInstance("SHA-256")
            atomic(iso) { out ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(1 shl 16); var done = 0L; var shown = -1
                    while (true) {
                        val n = input.read(buffer); if (n < 0) break
                        digest.update(buffer, 0, n); out.write(buffer, 0, n); done += n
                        val step = (done * 200 / total).toInt()
                        if (step != shown) { shown = step; onProgress(context.getString(R.string.downloading_alpine), done.toFloat() / total) }
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (actual != SHA256) throw IOException(context.getString(R.string.error_checksum))
            }
        } finally { connection.disconnect() }
    }

    private fun atomic(target: File, write: (java.io.OutputStream) -> Unit) {
        val part = File(target.path + ".part")
        try { part.outputStream().buffered(1 shl 16).use(write); check(part.renameTo(target)) }
        finally { part.delete() }
    }

    companion object {
        const val VERSION = "3.25.1"
        private const val OVERLAY = 7
        private const val BASE = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/aarch64"
        private const val SHA256 = "cf1d3e11b10a910f56c09f5c72209f895ad568cc1bf05518958c3d1675bd4ebd"
        const val INSTALLED = "@@VESSEL-INSTALLED@@"
        const val INSTALL_FAILED = "@@VESSEL-INSTALL-FAILED@@"
        const val READY = "@@VESSEL-READY@@"
        const val INSTALL_PARAMS = "console=hvc0 quiet apkovl=/vessel.apkovl.tar.gz modules=loop,squashfs,virtio_blk"
        const val RUN_PARAMS = "console=hvc0 quiet rdinit=/vessel/init root=/dev/vda rootfstype=ext4 rootflags=rw modules=virtio_blk,ext4"

        const val SCREEN_PORT = 5900L

        /** What turns the live system on the ISO into our installer. */
        internal fun overlay(): ByteArray {
            val tar = TarGz()
                .file("etc/apk/world", "alpine-base\ne2fsprogs\n")
                .file("etc/hostname", "installer\n")
                .file("etc/local.d/vessel.start", INSTALL, 0b111_101_101)
            mapOf("sysinit" to listOf("devfs", "dmesg", "mdev", "hwdrivers", "modloop"), "boot" to listOf("bootmisc", "hostname"), "default" to listOf("local"))
                .forEach { (level, services) -> services.forEach { tar.link("etc/runlevels/$level/$it", "/etc/init.d/$it") } }
            return tar.build()
        }

        private val INSTALL = """
            #!/bin/sh
            exec >/dev/hvc0 2>&1
            fail() { echo "Install failed: ${'$'}1"; echo "$INSTALL_FAILED"; poweroff -f; }
            DISK=
            for d in vda vdb vdc; do grep -q "/dev/${'$'}d" /proc/mounts || { [ -b /dev/${'$'}d ] && DISK=/dev/${'$'}d; }; done
            [ -n "${'$'}DISK" ] || fail "no disk"
            echo "Formatting ${'$'}DISK"
            modprobe ext4
            mkfs.ext4 -q -F -L vessel "${'$'}DISK" || fail mkfs
            mkdir -p /mnt/etc 2>/dev/null; mount -t ext4 "${'$'}DISK" /mnt || fail mount
            echo "Installing packages"
            mkdir -p /mnt/etc/apk; cp -r /etc/apk/keys /mnt/etc/apk/
            apk add --root /mnt --initdb --no-progress --repositories-file /etc/apk/repositories alpine-base e2fsprogs openssh || fail packages
            mkdir -p /mnt/lib/modules; cp -a /.modloop/modules/* /mnt/lib/modules/ || fail modules
            cat > /mnt/etc/apk/repositories <<X
            https://dl-cdn.alpinelinux.org/alpine/v3.25/main
            https://dl-cdn.alpinelinux.org/alpine/v3.25/community
            X
            printf '/dev/vda / ext4 rw,relatime 0 1\n${Share.TAG} ${Share.MOUNT} virtiofs ro,noauto 0 0\n' > /mnt/etc/fstab; mkdir -p /mnt${Share.MOUNT}
            printf 'auto lo\niface lo inet loopback\nauto eth0\niface eth0 inet dhcp\n' > /mnt/etc/network/interfaces
            echo vessel > /mnt/etc/hostname
            cat > /mnt/etc/inittab <<X
            ::sysinit:/sbin/vessel-clock
            ::sysinit:/sbin/openrc sysinit
            ::sysinit:/sbin/openrc boot
            ::wait:/sbin/openrc default
            ::once:/sbin/rc-service networking start
            ::once:/bin/sh -c "modprobe -q virtiofs; mount ${Share.MOUNT} 2>/dev/null"
            hvc0::respawn:/bin/login -f root
            ::ctrlaltdel:/sbin/reboot
            ::shutdown:/sbin/openrc shutdown
            X
            cat > /mnt/sbin/vessel-clock <<'X'
            #!/bin/sh
            # The VM has no clock chip, so the app passes the time at boot.
            t=${'$'}(sed -n 's/.*vessel.time=\([0-9]*\).*/\1/p' /proc/cmdline); [ -n "${'$'}t" ] && date -s "@${'$'}t" >/dev/null
            X
            chmod 755 /mnt/sbin/vessel-clock
            cat > /mnt/etc/profile.d/vessel.sh <<X
            export TERM=xterm-256color
            resize >/dev/null 2>&1
            [ -e /run/vessel-ready ] || { touch /run/vessel-ready; echo "$READY"; clear; cat /etc/motd; }
            X
            printf '\nWelcome to Alpine Linux in Vessel.\nInstall software with: apk add <package>\n\n' > /mnt/etc/motd
            : > /mnt/root/.hushlogin
            rl() { mkdir -p /mnt/etc/runlevels/${'$'}1; for s in ${'$'}2; do ln -sf /etc/init.d/${'$'}s /mnt/etc/runlevels/${'$'}1/${'$'}s; done; }
            rl sysinit "devfs dmesg mdev hwdrivers"; rl boot "modules sysctl hostname bootmisc"; rl shutdown "killprocs savecache mount-ro"
            sync; umount /mnt || fail unmount
            echo "$INSTALLED"; sleep 1; poweroff -f
        """.trimIndent() + "\n"
    }
}
