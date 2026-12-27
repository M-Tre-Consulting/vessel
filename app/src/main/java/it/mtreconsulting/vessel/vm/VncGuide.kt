package it.mtreconsulting.vessel.vm

import it.mtreconsulting.vessel.R

/**
 * How to get a desktop that Vessel can show in a system the user installed. Run as a normal user with sudo.
 * The server needs a password, because it listens on the machine's network.
 */
enum class VncGuide(val label: Int, val install: String) {
    // The recommended packages would bring a second display server and stop to ask for the keyboard's layout.
    DEBIAN(R.string.vnc_debian, "sudo apt-get update && sudo DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends " +
        "tigervnc-standalone-server tigervnc-tools xfce4 xfce4-terminal dbus-x11 x11-xserver-utils fonts-dejavu-core adwaita-icon-theme"),
    // Fedora Server's firewall closes the port.
    FEDORA(R.string.fedora, "sudo dnf install -y tigervnc-server xfce4-session xfwm4 xfce4-panel xfdesktop xfce4-settings xfce4-terminal Thunar dbus-x11 dejavu-sans-fonts dejavu-sans-mono-fonts; " +
        "if command -v firewall-cmd >/dev/null; then sudo firewall-cmd --permanent --add-port=5900/tcp && sudo firewall-cmd --reload; fi"),
    ARCH(R.string.arch, "sudo pacman -Syu --needed --noconfirm tigervnc xfce4 ttf-dejavu");

    companion object {
        const val PORT = 5900
        const val PASSWORD = "mkdir -p ~/.vnc && vncpasswd ~/.vnc/passwd"
        /** A service of the user, so that the desktop comes back after a restart. After a log out it starts again. */
        const val START = "mkdir -p ~/.config/systemd/user && printf '%s\\n' '[Service]' " +
            "'ExecStart=/bin/sh -c \"Xvnc :1 -rfbport $PORT -geometry 800x1200 -AcceptSetDesktopSize -SecurityTypes VncAuth -PasswordFile %h/.vnc/passwd & until [ -S /tmp/.X11-unix/X1 ]; do sleep 0.2; done; DISPLAY=:1 XDG_SESSION_TYPE=x11 exec dbus-run-session startxfce4\"' " +
            "'Restart=always' 'RestartSec=2' '[Install]' 'WantedBy=default.target' > ~/.config/systemd/user/vnc.service && systemctl --user daemon-reload && systemctl --user enable vnc && systemctl --user restart vnc && sudo loginctl enable-linger \$USER"
    }
}
