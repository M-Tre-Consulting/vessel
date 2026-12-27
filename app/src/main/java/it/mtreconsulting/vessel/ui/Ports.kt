package it.mtreconsulting.vessel.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import it.mtreconsulting.vessel.R
import it.mtreconsulting.vessel.vm.Forward
import it.mtreconsulting.vessel.vm.PortForwarder

/** Common services, with a phone port above 1024 because Android reserves the ones below. */
enum class Service(val label: Int, val guest: Int, val host: Int, @DrawableRes val icon: Int) {
    SSH(R.string.service_ssh, 22, 8022, R.drawable.ic_key),
    RDP(R.string.service_rdp, 3389, 3389, R.drawable.ic_desktop_windows),
    VNC(R.string.service_vnc, 5900, 5901, R.drawable.ic_visibility),
    WEB(R.string.service_web, 80, 8080, R.drawable.ic_public),
    HTTPS(R.string.service_https, 443, 8443, R.drawable.ic_lock),
    DEV(R.string.service_dev, 3000, 3000, R.drawable.ic_terminal);
    companion object { fun of(f: Forward) = entries.find { it.guest == f.guest } }
}
/** What to type or open on another app or device to reach this port. */
fun Forward.address(host: String, user: String) = when (Service.of(this)) {
    Service.SSH -> "ssh -p ${this.host} $user@$host"
    Service.WEB, Service.DEV -> "http://$host:${this.host}"
    Service.HTTPS -> "https://$host:${this.host}"
    else -> "$host:${this.host}"
}
fun hostAddress(lan: Boolean) = if (lan) PortForwarder.lanAddress() ?: "127.0.0.1" else "127.0.0.1"
fun freePort(wanted: Int, used: List<Forward>) = generateSequence(wanted) { it + 1 }.first { p -> used.none { it.host == p } }

@Composable fun PortsEditor(forwards: List<Forward>, lan: Boolean, onChange: (List<Forward>, Boolean) -> Unit) = Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()), Arrangement.spacedBy(12.dp)) {
    var custom by remember { mutableStateOf(false) }
    if (forwards.isNotEmpty()) Rows {
        forwards.forEach { f ->
            val service = Service.of(f)
            row { shapes -> key(f.host) {
                SegmentedListItem(shapes = shapes, leadingContent = { Glyph(service?.icon ?: R.drawable.ic_lan) }, supportingContent = { Text(str(R.string.port_pair, f.host, f.guest)) },
                    trailingContent = { IconBtn(R.drawable.ic_close, str(R.string.remove, "${f.host}")) { onChange(forwards - f, lan) } }, colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) { Text(service?.let { str(it.label) } ?: str(R.string.service_custom)) }
            } }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Service.entries.filter { s -> forwards.none { it.guest == s.guest } }.forEach { s ->
            AssistChip({ onChange(forwards + Forward(freePort(s.host, forwards), s.guest), lan) }, { Text(str(s.label)) }, leadingIcon = { Glyph(s.icon, Modifier.size(18.dp)) })
        }
        FilterChip(custom, { custom = !custom }, { Text(str(R.string.service_custom)) }, leadingIcon = { Glyph(R.drawable.ic_add, Modifier.size(18.dp)) })
    }
    AnimatedVisibility(custom) {
        var host by remember { mutableStateOf("") }; var guest by remember { mutableStateOf("") }
        val h = host.toIntOrNull(); val g = guest.toIntOrNull()
        val taken = forwards.any { it.host == h }; val low = h != null && host.length >= 4 && h !in 1024..65535 || h != null && h > 65535
        val valid = h != null && h in 1024..65535 && !taken && g != null && g in 1..65535
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Top) {
            val digits = KeyboardOptions(keyboardType = KeyboardType.Number)
            OutlinedTextField(host, { host = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), label = { Text(str(R.string.phone_port)) }, isError = taken || low, supportingText = { Text(str(if (taken) R.string.port_taken else R.string.port_range)) }, keyboardOptions = digits, singleLine = true, shape = MaterialTheme.shapes.large)
            OutlinedTextField(guest, { guest = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), label = { Text(str(R.string.machine_port)) }, isError = g != null && g !in 1..65535, keyboardOptions = digits, singleLine = true, shape = MaterialTheme.shapes.large)
            FilledIconButton(onClick = { onChange(forwards + Forward(h!!, g!!), lan); host = ""; guest = ""; custom = false }, shapes = IconButtonDefaults.shapes(), enabled = valid, modifier = Modifier.padding(top = 8.dp).size(56.dp)) { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_add), str(R.string.add)) }
        }
    }
    val title = str(R.string.lan); val text = str(R.string.lan_text)
    AnimatedVisibility(forwards.isNotEmpty()) { Rows { toggle(R.drawable.ic_wifi, title, text, lan) { onChange(forwards, it) } } }
}
