/*
 * Vessel's helper inside a machine. It listens on vsock, which only the phone can reach, and answers one request per connection:
 *
 *   shell ROWS COLS [COMMAND]   a login shell in its own terminal. Input comes in frames: 'd' LENGTH(2) DATA or 'r' ROWS(2) COLS(2).
 *   stats                       one line: busy and total processor time, used and total KiB of memory and disk, IPv4 address
 *   audio                       what the desktop plays, as 48 kHz 16-bit stereo
 *   put SIZE NAME               saves SIZE bytes into ~/Inbox/NAME and replies "OK PATH\n" or "ERR MSG\n"
 *   get PATH                    replies "OK SIZE\n" followed by the file bytes, or "ERR MSG\n"
 *
 * Usage: vesseld USER [DISK]. With DISK, first grows the ext4 file system on / to the size of that disk.
 */
#define _GNU_SOURCE
#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/fs.h>
#include <linux/vm_sockets.h>
#include <poll.h>
#include <pty.h>
#include <pwd.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <sys/wait.h>
#include <unistd.h>

#define PORT 7000
#define EXT4_IOC_RESIZE_FS _IOW('f', 16, uint64_t)

static int write_all(int fd, const void *data, size_t size) {
    const char *p = data;
    while (size) {
        ssize_t n = write(fd, p, size);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return -1;
        p += n; size -= n;
    }
    return 0;
}
static int read_all(int fd, void *data, size_t size) {
    char *p = data;
    while (size) {
        ssize_t n = read(fd, p, size);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return -1;
        p += n; size -= n;
    }
    return 0;
}

static void grow(const char *disk) {
    uint64_t bytes = 0; struct statvfs fs;
    int d = open(disk, O_RDONLY | O_CLOEXEC), root = open("/", O_RDONLY | O_CLOEXEC);
    if (d >= 0 && root >= 0 && !ioctl(d, BLKGETSIZE64, &bytes) && !fstatvfs(root, &fs)) {
        uint64_t blocks = bytes / fs.f_bsize;
        /* Does nothing if the size is already right. */
        if (ioctl(root, EXT4_IOC_RESIZE_FS, &blocks)) perror("vesseld: grow");
    }
    if (d >= 0) close(d);
    if (root >= 0) close(root);
}

static void shell(int peer, const char *user, char *args) {
    struct winsize size = {0}; int used = 0;
    if (sscanf(args, "%hu %hu %n", &size.ws_row, &size.ws_col, &used) < 2) return;
    const char *command = args + used;
    int tty; pid_t child = forkpty(&tty, NULL, NULL, &size);
    if (child < 0) return;
    if (!child) {
        close(peer);
        setenv("TERM", "xterm-256color", 1);
        /* Except in BusyBox, -c takes the terminal away from the command, and with it Ctrl+C and job control. */
        if (*command && !access("/run/systemd/system", F_OK)) execlp("su", "su", "-l", user, "--session-command", command, NULL);
        else if (*command) execlp("su", "su", "-l", user, "-c", command, NULL);
        else execlp("su", "su", "-l", user, NULL);
        _exit(127);
    }
    struct pollfd fds[2] = {{.fd = peer, .events = POLLIN}, {.fd = tty, .events = POLLIN}};
    char buffer[65536];
    while (poll(fds, 2, -1) > 0 || errno == EINTR) {
        if (fds[1].revents) {
            ssize_t n = read(tty, buffer, sizeof buffer);
            /* A terminal reports an error once the last program using it has ended. */
            if (n <= 0 || write_all(peer, buffer, n)) break;
        }
        if (fds[0].revents) {
            unsigned char type; uint16_t a, b;
            if (read_all(peer, &type, 1) || read_all(peer, &a, 2)) break;
            a = ntohs(a);
            if (type == 'r') {
                if (read_all(peer, &b, 2)) break;
                size.ws_row = a; size.ws_col = ntohs(b); ioctl(tty, TIOCSWINSZ, &size);
            } else if (type != 'd' || read_all(peer, buffer, a) || write_all(tty, buffer, a)) break;
        }
        errno = 0;
    }
    close(tty); kill(-child, SIGHUP); waitpid(child, NULL, WNOHANG);
}

static void stats(int peer) {
    char line[512]; unsigned long long v[8] = {0}, total = 0, memory = 0, available = 0, value;
    FILE *f = fopen("/proc/stat", "re");
    if (f) {
        if (fscanf(f, "cpu %llu %llu %llu %llu %llu %llu %llu %llu", v, v + 1, v + 2, v + 3, v + 4, v + 5, v + 6, v + 7) < 4) v[3] = 0;
        fclose(f);
    }
    for (int i = 0; i < 8; i++) total += v[i];
    if ((f = fopen("/proc/meminfo", "re"))) {
        while (fgets(line, sizeof line, f)) {
            if (sscanf(line, "MemTotal: %llu", &value) == 1) memory = value;
            if (sscanf(line, "MemAvailable: %llu", &value) == 1) available = value;
        }
        fclose(f);
    }
    struct statvfs fs = {0}; statvfs("/", &fs);
    unsigned long long unit = fs.f_frsize, size = fs.f_blocks * unit / 1024, used = (fs.f_blocks - fs.f_bfree) * unit / 1024;
    /* The address on the way out. Connecting a datagram socket only looks up the route and sends nothing. */
    char address[INET_ADDRSTRLEN] = "-";
    struct sockaddr_in to = {.sin_family = AF_INET, .sin_port = htons(9), .sin_addr.s_addr = htonl(0xc0000201)}, self; socklen_t length = sizeof self;
    int s = socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    if (s >= 0 && !connect(s, (struct sockaddr *)&to, sizeof to) && !getsockname(s, (struct sockaddr *)&self, &length)) inet_ntop(AF_INET, &self.sin_addr, address, sizeof address);
    if (s >= 0) close(s);
    int n = snprintf(line, sizeof line, "%llu %llu %llu %llu %llu %llu %s\n", total - v[3] - v[4], total, memory - available, memory, used, size, address);
    write_all(peer, line, n);
}

static void put_file(int peer, const char *user, char *args) {
    unsigned long long size = 0; int used = 0;
    if (sscanf(args, "%llu %n", &size, &used) < 1) { write_all(peer, "ERR bad request\n", 16); return; }
    const char *name = args + used;
    if (!*name || strchr(name, '/') || !strcmp(name, ".") || !strcmp(name, "..")) { write_all(peer, "ERR bad name\n", 13); return; }
    struct passwd *pw = getpwnam(user);
    const char *home = (pw && pw->pw_dir && *pw->pw_dir) ? pw->pw_dir : "/root";
    char dir[512], path[1024], msg[1100];
    snprintf(dir, sizeof dir, "%s/Inbox", home);
    mkdir(dir, 0755);
    if (pw) chown(dir, pw->pw_uid, pw->pw_gid);
    snprintf(path, sizeof path, "%s/%s", dir, name);
    int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (fd < 0) { int n = snprintf(msg, sizeof msg, "ERR %s\n", strerror(errno)); write_all(peer, msg, n); return; }
    if (pw) fchown(fd, pw->pw_uid, pw->pw_gid);
    char buf[65536]; unsigned long long left = size;
    while (left > 0) {
        size_t chunk = left > sizeof buf ? sizeof buf : (size_t)left;
        if (read_all(peer, buf, chunk) || write_all(fd, buf, chunk)) { close(fd); unlink(path); write_all(peer, "ERR transfer failed\n", 20); return; }
        left -= chunk;
    }
    close(fd);
    int n = snprintf(msg, sizeof msg, "OK %s\n", path);
    write_all(peer, msg, n);
}

static void get_file(int peer, const char *user, const char *raw) {
    if (!*raw) { write_all(peer, "ERR bad path\n", 13); return; }
    struct passwd *pw = getpwnam(user);
    const char *home = (pw && pw->pw_dir && *pw->pw_dir) ? pw->pw_dir : "/root";
    char path[1024], msg[512];
    if (raw[0] == '~' && (raw[1] == '/' || raw[1] == 0)) snprintf(path, sizeof path, "%s%s", home, raw + 1);
    else if (raw[0] == '/') snprintf(path, sizeof path, "%s", raw);
    else snprintf(path, sizeof path, "%s/%s", home, raw);
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    struct stat st;
    if (fd < 0 || fstat(fd, &st) || !S_ISREG(st.st_mode)) {
        int err = fd < 0 ? errno : EISDIR;
        if (fd >= 0) close(fd);
        int n = snprintf(msg, sizeof msg, "ERR %s\n", strerror(err));
        write_all(peer, msg, n);
        return;
    }
    int n = snprintf(msg, sizeof msg, "OK %llu\n", (unsigned long long)st.st_size);
    if (write_all(peer, msg, n)) { close(fd); return; }
    char buf[65536];
    for (;;) {
        ssize_t r = read(fd, buf, sizeof buf);
        if (r < 0 && errno == EINTR) continue;
        if (r <= 0 || write_all(peer, buf, r)) break;
    }
    close(fd);
}

static void serve(int peer, const char *user) {
    char line[1024]; size_t n = 0;
    while (n < sizeof line - 1) {
        if (read_all(peer, line + n, 1)) return;
        if (line[n] == '\n') break;
        n++;
    }
    line[n] = 0;
    if (!strncmp(line, "shell ", 6)) shell(peer, user, line + 6);
    else if (!strcmp(line, "stats")) stats(peer);
    else if (!strcmp(line, "audio")) {
        dup2(peer, 1);
        execlp("vessel-audio", "vessel-audio", NULL);
    } else if (!strncmp(line, "put ", 4)) put_file(peer, user, line + 4);
    else if (!strncmp(line, "get ", 4)) get_file(peer, user, line + 4);
}

int main(int argc, char **argv) {
    if (argc < 2) return 2;
    if (argc > 2) grow(argv[2]);
    setenv("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin", 1);
    signal(SIGPIPE, SIG_IGN);
    struct sockaddr_vm self = {.svm_family = AF_VSOCK, .svm_port = PORT, .svm_cid = VMADDR_CID_ANY};
    int server = socket(AF_VSOCK, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (server < 0 || bind(server, (struct sockaddr *)&self, sizeof self) || listen(server, 16)) { perror("vesseld"); return 1; }
    for (;;) {
        struct sockaddr_vm from; socklen_t length = sizeof from;
        int peer = accept4(server, (struct sockaddr *)&from, &length, SOCK_CLOEXEC);
        while (waitpid(-1, NULL, WNOHANG) > 0) { }
        if (peer < 0) { if (errno != EINTR && errno != ECONNABORTED) sleep(1); continue; }
        /* Programs in the machine could connect too, and would become its administrator. */
        if (from.svm_cid == VMADDR_CID_HOST && !fork()) { signal(SIGPIPE, SIG_DFL); close(server); serve(peer, argv[1]); _exit(0); }
        close(peer);
    }
}
