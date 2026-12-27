package it.mtreconsulting.vessel.vm

import android.content.Context
import it.mtreconsulting.vessel.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Distributions that install from their own ready-made cloud images. cloud-init in the image reads our [seed] on the first start. */
enum class Distro(val label: Int, private val base: String, private val file: String, private val sums: String, private val hash: String, val downloadMb: Int, private val admins: String) {
    DEBIAN(R.string.debian, "https://cloud.debian.org/images/cloud/trixie/latest", "debian-13-generic-arm64.qcow2", "SHA512SUMS", "SHA-512", 413, "sudo"),
    UBUNTU(R.string.ubuntu, "https://cloud-images.ubuntu.com/releases/26.04/release", "ubuntu-26.04-server-cloudimg-arm64.img", "SHA256SUMS", "SHA-256", 886, "sudo"),
    FEDORA(R.string.fedora, "https://dl.fedoraproject.org/pub/fedora/linux/releases/45/Cloud/aarch64/images", "Fedora-Cloud-Base-Generic-45-1.4.aarch64.qcow2", "Fedora-Cloud-45-1.4-aarch64-CHECKSUM", "SHA-256", 569, "wheel");

    /** Downloads the image, checks it and unpacks it to [disk], which gets [size] bytes. The system grows into them by itself. */
    fun install(context: Context, disk: File, size: Long, cancelled: () -> Boolean, onProgress: (String, Float?) -> Unit) {
        val name = context.getString(label); val image = File(disk.path + ".download"); val raw = File(disk.path + ".part")
        try {
            val expected = checksum(open(context, sums).use { c -> c.stream.bufferedReader().readText() }) ?: throw IOException(context.getString(R.string.error_checksum))
            open(context, file).use { c ->
                val digest = MessageDigest.getInstance(hash); val title = context.getString(R.string.downloading, name)
                // The packed image and what it unpacks to exist side by side for a moment.
                if (c.size * 4 > disk.absoluteFile.parentFile!!.usableSpace) throw IOException(context.getString(R.string.error_space))
                image.outputStream().use { out ->
                    val buffer = ByteArray(1 shl 16); var done = 0L; var shown = -1
                    while (true) {
                        if (cancelled()) return
                        val n = c.stream.read(buffer); if (n < 0) break
                        digest.update(buffer, 0, n); out.write(buffer, 0, n); done += n
                        val step = if (c.size > 0) (done * 200 / c.size).toInt() else -1
                        if (step != shown) { shown = step; onProgress(title, done.toFloat() / c.size) }
                    }
                }
                if (digest.digest().joinToString("") { "%02x".format(it) } != expected) throw IOException(context.getString(R.string.error_checksum))
            }
            val title = context.getString(R.string.unpacking); onProgress(title, 0f)
            Qcow2.toRaw(image, raw, size) { onProgress(title, it) }
            if (!raw.renameTo(disk)) throw IOException(context.getString(R.string.error_create))
        } finally { image.delete(); raw.delete() }
    }
    /** Finds our file in "hash  name", "hash *name" and "SHA256 (name) = hash" lists. */
    internal fun checksum(list: String) = list.lines().firstOrNull { line -> line.split(' ', '*', '(', ')').contains(file) && !line.startsWith("#") }?.split(' ')?.map { it.lowercase() }?.find { it.length >= 64 && it.all { c -> c in "0123456789abcdef" } }

    private class Connection(private val http: HttpURLConnection) : AutoCloseable { val stream = http.inputStream; val size = http.contentLengthLong; override fun close() = http.disconnect() }
    private fun open(context: Context, name: String): Connection {
        val http = URL("$base/$name").openConnection() as HttpURLConnection
        http.connectTimeout = 15_000; http.readTimeout = 30_000
        if (http.responseCode != 200) { val code = http.responseCode; http.disconnect(); throw IOException(context.getString(R.string.error_server, code)) }
        return Connection(http)
    }

    /** A CD labelled "cidata", where cloud-init looks for its settings. */
    fun seed(host: String, now: Long): ByteArray = isoImage("cidata", mapOf("meta-data" to "instance-id: vessel\nlocal-hostname: $host\n", "user-data" to userData(now)))

    private fun userData(now: Long) = buildString {
        append("#cloud-config\n")
        // The machine has no clock. Close enough is fine for the first downloads, then the system's time service takes over.
        append("bootcmd:\n  - [sh, -c, '[ \$(date +%s) -ge $now ] || date -s @$now']\n")
        append("users:\n  - name: user\n    groups: [$admins, video, render, audio]\n    sudo: 'ALL=(ALL) NOPASSWD:ALL'\n    shell: /bin/bash\n    lock_passwd: true\n")
        append("package_update: false\npackage_upgrade: false\nwrite_files:\n")
        fun file(path: String, text: String, mode: String = "0644") { append("  - path: $path\n    permissions: '$mode'\n    content: |\n"); text.trimIndent().lines().forEach { append(if (it.isEmpty()) "\n" else "      $it\n") } }
        file("/etc/systemd/system/serial-getty@ttyS0.service.d/vessel.conf", LOGIN)
        file("/etc/profile.d/vessel.sh", PROFILE)
        file("/usr/local/bin/vessel-ssh", SSH, "0755")
        file("/usr/local/bin/vessel-desktop", if (this@Distro == FEDORA) DESKTOP.replace("@INSTALL@", DNF) else DESKTOP.replace("@INSTALL@", APT), "0755")
        file("/usr/local/bin/vessel-session", SESSION, "0755")
        file("/etc/systemd/system/vessel-desktop.service", SERVICE)
        append("runcmd:\n")
        append("  - [sh, -c, 'mkdir -p ${Share.MOUNT}; echo \"${Share.TAG} ${Share.MOUNT} virtiofs ro,nofail 0 0\" >> /etc/fstab; systemctl daemon-reload; mount ${Share.MOUNT} || true']\n")
        append("  - [sh, -c, 'systemctl enable serial-getty@ttyS0; systemctl restart serial-getty@ttyS0']\n")
    }

    private companion object {
        const val LOGIN = """
            [Service]
            ExecStart=
            ExecStart=-/sbin/agetty --autologin user --noclear --keep-baud 115200 %I xterm-256color
        """
        /** A serial line does not carry the window size, so ask the terminal where its bottom right corner is. */
        const val PROFILE = """
            if [ "${'$'}(tty)" = /dev/ttyS0 ]; then
                export TERM=xterm-256color
                vessel_size() {
                    local old rows cols
                    old=${'$'}(stty -g); stty raw -echo min 0 time 5
                    printf '\0337\033[r\033[999;999H\033[6n\0338'
                    IFS='[;' read -r -t 2 -d R _ rows cols
                    stty "${'$'}old"
                    [ -n "${'$'}cols" ] && stty rows "${'$'}rows" cols "${'$'}cols"
                }
                vessel_size
            fi
        """
        const val SSH = """
            #!/bin/sh
            # Turns on SSH for this user, protected by a password you choose.
            set -e
            echo "Choose a password for SSH:"
            sudo passwd "${'$'}(id -un)"
            echo "PasswordAuthentication yes" | sudo tee /etc/ssh/sshd_config.d/00-vessel.conf >/dev/null
            sudo systemctl enable ssh 2>/dev/null || sudo systemctl enable sshd
            sudo systemctl restart ssh 2>/dev/null || sudo systemctl restart sshd
            echo "SSH is on. Log in as ${'$'}(id -un)."
        """
        const val APT = "sudo apt-get update && sudo DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends tigervnc-standalone-server xfce4 xfce4-terminal socat dbus-x11 x11-xserver-utils fonts-dejavu-core adwaita-icon-theme mesa-vulkan-drivers"
        const val DNF = "sudo dnf install -y --setopt=install_weak_deps=False tigervnc-server-minimal xfce4-session xfce4-panel xfce4-settings xfce4-terminal xfdesktop xfwm4 Thunar socat dbus-x11 dejavu-sans-fonts dejavu-sans-mono-fonts adwaita-icon-theme mesa-vulkan-drivers"
        const val DESKTOP = """
            #!/bin/sh
            # Installs the XFCE desktop and shows it in Vessel's Screen tab.
            set -e
            @INSTALL@
            sudo systemctl enable vessel-desktop
            sudo systemctl restart vessel-desktop
            echo "The desktop is ready. Open the Screen tab."
        """
        /** XFCE quits if it starts before the display is ready, so wait for it. After a log out, start again. */
        const val SESSION = """
            #!/bin/sh
            export DISPLAY=:1 XDG_RUNTIME_DIR=/run/vessel XDG_SESSION_TYPE=x11
            cd
            Xvnc :1 -rfbunixpath /run/vessel/vnc -rfbport -1 -SecurityTypes None -geometry 800x1200 -AcceptSetDesktopSize &
            server=${'$'}!
            until [ -S /tmp/.X11-unix/X1 ] && [ -S /run/vessel/vnc ]; do kill -0 ${'$'}server || exit 1; sleep 0.2; done
            socat VSOCK-LISTEN:5900,fork,reuseaddr UNIX-CONNECT:/run/vessel/vnc &
            while kill -0 ${'$'}server; do dbus-run-session -- startxfce4; sleep 1; done
        """
        const val SERVICE = """
            [Unit]
            Description=XFCE desktop for Vessel
            After=network.target
            [Service]
            User=user
            RuntimeDirectory=vessel
            RuntimeDirectoryMode=0700
            ExecStart=/usr/local/bin/vessel-session
            Restart=on-failure
            RestartSec=2
            [Install]
            WantedBy=multi-user.target
        """
    }
}

/** A minimal ISO 9660 image with [files] in its root. Linux shows the names in lower case. */
internal fun isoImage(label: String, files: Map<String, String>): ByteArray {
    val sector = 2048; val data = files.map { (name, text) -> "${name.uppercase()}.;1" to text.toByteArray() }.sortedBy { it.first }
    val rootAt = 20; var next = rootAt + 1
    val placed = data.map { (name, bytes) -> Triple(name, bytes, next).also { next += maxOf(1, (bytes.size + sector - 1) / sector) } }
    val image = ByteBuffer.allocate(next * sector)
    fun both32(v: Int) = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(v).order(ByteOrder.BIG_ENDIAN).putInt(v).array()
    fun both16(v: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).order(ByteOrder.BIG_ENDIAN).putShort(v.toShort()).array()
    fun put(at: Int, bytes: ByteArray) { image.position(at); image.put(bytes) }
    fun record(name: ByteArray, at: Int, size: Int, directory: Boolean): ByteArray {
        val length = (33 + name.size + 1) / 2 * 2
        return ByteArrayOutputStream(length).apply {
            write(length); write(0); write(both32(at)); write(both32(size)); write(byteArrayOf(126, 1, 1, 0, 0, 0, 0)); write(if (directory) 2 else 0); write(0); write(0); write(both16(1)); write(name.size); write(name)
        }.toByteArray().copyOf(length)
    }
    val root = record(byteArrayOf(0), rootAt, sector, true)
    val p = 16 * sector
    put(p, byteArrayOf(1) + "CD001".toByteArray() + byteArrayOf(1, 0)); put(p + 8, " ".repeat(32).toByteArray()); put(p + 40, label.padEnd(32).toByteArray())
    put(p + 80, both32(next)); put(p + 120, both16(1)); put(p + 124, both16(1)); put(p + 128, both16(sector)); put(p + 132, both32(10))
    image.order(ByteOrder.LITTLE_ENDIAN).putInt(p + 140, 18); image.order(ByteOrder.BIG_ENDIAN).putInt(p + 148, 19)
    put(p + 156, root); put(p + 190, " ".repeat(623).toByteArray()); repeat(4) { put(p + 813 + it * 17, "0".repeat(16).toByteArray()) }; image.put(p + 881, 1)
    put(17 * sector, byteArrayOf(-1) + "CD001".toByteArray() + byteArrayOf(1))
    // Path tables with only the root, in both byte orders.
    put(18 * sector, byteArrayOf(1, 0, rootAt.toByte(), 0, 0, 0, 1, 0, 0, 0)); put(19 * sector, byteArrayOf(1, 0, 0, 0, 0, rootAt.toByte(), 0, 1, 0, 0))
    put(rootAt * sector, root + record(byteArrayOf(1), rootAt, sector, true) + placed.fold(ByteArray(0)) { all, (name, bytes, at) -> all + record(name.toByteArray(), at, bytes.size, false) })
    placed.forEach { (_, bytes, at) -> put(at * sector, bytes) }
    return image.array()
}
