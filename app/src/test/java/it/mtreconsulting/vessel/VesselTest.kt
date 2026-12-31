package it.mtreconsulting.vessel

import it.mtreconsulting.vessel.ui.parseKeys
import it.mtreconsulting.vessel.vm.CustomPreset
import it.mtreconsulting.vessel.vm.Distro
import it.mtreconsulting.vessel.vm.Drive
import it.mtreconsulting.vessel.vm.Forward
import it.mtreconsulting.vessel.vm.Machine
import it.mtreconsulting.vessel.vm.Preset
import it.mtreconsulting.vessel.vm.RfbClient
import it.mtreconsulting.vessel.vm.Share
import it.mtreconsulting.vessel.vm.Source
import it.mtreconsulting.vessel.vm.SshKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VesselTest {
    @Test fun machineSurvivesSaving() {
        val m = Machine("a1", "Test", Source.UEFI, 4096, false, listOf(Drive("media0", "x.iso", true), Drive("disk.img", "System", sizeGib = 8)), forwards = listOf(Forward(8022, 22)), lan = true, distro = Distro.DEBIAN, share = Share.ALL, preset = Preset.PODMAN, autostart = true)
        assertEquals(m, Machine.fromJson(m.toJson()))
        assertEquals(Preset.PODMAN, Machine.fromJson(m.toJson().put("preset", "DOCKER")).preset)
    }
    /** Expected value computed with OpenSSL. */
    @Test fun vncLogin() = assertEquals("ee22539f33a5983ec12f9c2edbc995dd", RfbClient.respond(ByteArray(16) { it.toByte() }, "secret").joinToString("") { "%02x".format(it) })
    @Test fun versions() {
        assertTrue(Updates.newer("0.10.0", "0.9.9")); assertTrue(Updates.newer("1.0", "0.9.9"))
        assertFalse(Updates.newer("0.1.0", "0.1.0")); assertFalse(Updates.newer("0.1", "0.1.0"))
    }
    @Test fun sshKeyGenerationAndValidation() {
        val (pub, priv) = SshKey.generate("test")
        assertTrue(pub.startsWith("ssh-ed25519 "))
        assertTrue(pub.endsWith(" test"))
        assertTrue(SshKey.isValid(pub))
        assertTrue(priv.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertFalse(SshKey.isValid("not-a-key"))
    }
    @Test fun customPresetRoundTrip() {
        val p = CustomPreset("p1", "Rust dev", "vessel-install rust cargo\necho done", listOf(Forward(8080, 8080)))
        assertEquals(p, CustomPreset.fromJson(p.toJson()))
        assertTrue(p.shellCommand().contains("base64 -d | sh -e"))
        assertTrue(p.shellCommand().contains("@@VESSEL-SETUP-DONE@@"))
    }
    @Test fun extraKeysParser() {
        val keys = parseKeys("ESC ^C / F1-F12")
        assertEquals(15, keys.size)
        assertEquals("^C", keys[1].literal)
        assertEquals("\u0003", keys[1].send)
        assertEquals("/", keys[2].send)
    }
}
