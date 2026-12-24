package com.centralis.launcher.core.system

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.centralis.launcher.core.prefs.CentralisSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class TermuxBridgeStatus(
    val termuxInstalled: Boolean = false,
    val tailscaleInstalled: Boolean = false,
    val lanIp: String = "",
    val tailscaleIp: String = "",
    val sshPortOpen: Boolean = false,
    val sshConnectCommand: String = "",
    val setupOneLiner: String = "",
    val lastMessage: String = ""
)

/**
 * Manages remote engineering & head-unit maintenance access via Termux OpenSSH (:8022) + Tailscale VPN.
 * Centralis never runs an unauthenticated shell itself; Termux handles SSH public-key authentication
 * and Tailscale provides encrypted WireGuard connectivity from anywhere.
 */
@Singleton
class TermuxBridgeManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val PKG_TERMUX = "com.termux"
        const val PKG_TAILSCALE = "com.tailscale.ipn"
        const val SSH_PORT = 8022
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val keySyncedThisSession = AtomicBoolean(false)

    private val _status = MutableStateFlow(TermuxBridgeStatus())
    val status: StateFlow<TermuxBridgeStatus> = _status.asStateFlow()

    fun refreshStatus(sshPubKey: String) {
        scope.launch {
            val termuxOk = isPackageInstalled(PKG_TERMUX)
            val tailscaleOk = isPackageInstalled(PKG_TAILSCALE)
            val (tsIp, wifiIp) = detectNetworkIps()
            val sshListening = isLocalPortOpen(SSH_PORT)
            val bestIp = tsIp.ifBlank { wifiIp }.ifBlank { "<IP-DA-CENTRAL>" }
            val script = buildSetupOneLiner(sshPubKey)

            _status.value = TermuxBridgeStatus(
                termuxInstalled = termuxOk,
                tailscaleInstalled = tailscaleOk,
                lanIp = wifiIp,
                tailscaleIp = tsIp,
                sshPortOpen = sshListening,
                sshConnectCommand = "ssh -p $SSH_PORT $bestIp",
                setupOneLiner = script,
                lastMessage = when {
                    !termuxOk -> "Instale o Termux (F-Droid) e o Tailscale na central"
                    !sshListening -> "Termux pronto — copie/execute o script para iniciar sshd (:8022)"
                    tsIp.isBlank() -> "SSH ativo na porta $SSH_PORT (Wi-Fi $wifiIp). Conecte o Tailscale para acesso remoto."
                    else -> "Ponte pronta! SSH ativo em $tsIp:$SSH_PORT"
                }
            )
        }
    }

    fun buildSetupOneLiner(sshPubKey: String): String {
        val cleanKey = sshPubKey.trim().replace("'", "")
        return buildString {
            append("(command -v sshd >/dev/null || (pkg update -y && pkg install -y openssh android-tools tsu)) && ")
            append("mkdir -p ~/.ssh ~/.termux ~/.termux/boot && ")
            append("grep -qxF 'allow-external-apps = true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps = true' >> ~/.termux/termux.properties && ")
            if (cleanKey.isNotEmpty()) {
                append("grep -qxF '$cleanKey' ~/.ssh/authorized_keys 2>/dev/null || echo '$cleanKey' >> ~/.ssh/authorized_keys && ")
                append("chmod 700 ~/.ssh && chmod 600 ~/.ssh/authorized_keys && ")
            }
            append("printf '#!/data/data/com.termux/files/usr/bin/sh\\ntermux-wake-lock\\nsshd\\n' > ~/.termux/boot/start-centralis-ssh.sh && ")
            append("chmod +x ~/.termux/boot/start-centralis-ssh.sh && ")
            append("termux-wake-lock 2>/dev/null; pgrep -x sshd >/dev/null || sshd && ")
            append("echo \"USER=\$(whoami) PORT=8022 READY\"")
        }
    }

    /**
     * Silently ensures `termux-wake-lock`, the configured authorized SSH key, and `sshd` (:8022)
     * stay active when the head unit boots or Centralis resumes, via Termux `RUN_COMMAND`.
     */
    fun ensureSshDaemonAliveBackground(
        sshPubKey: String = CentralisSettings.DEFAULT_TERMUX_SSH_PUBKEY
    ) {
        if (!isPackageInstalled(PKG_TERMUX)) return
        scope.launch {
            val portOpen = isLocalPortOpen(SSH_PORT)
            val shouldSyncKey = keySyncedThisSession.compareAndSet(false, true)
            if (portOpen && !shouldSyncKey) return@launch

            val cleanKey = sshPubKey.trim().replace("'", "")
            val cmd = buildString {
                append("mkdir -p ~/.ssh && ")
                if (cleanKey.isNotEmpty()) {
                    append("(grep -qxF '$cleanKey' ~/.ssh/authorized_keys 2>/dev/null || echo '$cleanKey' >> ~/.ssh/authorized_keys) && ")
                    append("chmod 700 ~/.ssh && chmod 600 ~/.ssh/authorized_keys && ")
                }
                append("termux-wake-lock 2>/dev/null; pgrep -x sshd >/dev/null || sshd")
            }

            runCatching {
                val intent = Intent("com.termux.RUN_COMMAND").apply {
                    setClassName(PKG_TERMUX, "com.termux.app.RunCommandService")
                    putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/sh")
                    putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", cmd))
                    putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
                    putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                }
                context.startService(intent)
            }
        }
    }

    fun openVpnSettings() {
        runCatching {
            context.startActivity(
                Intent(android.provider.Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun copySetupScriptToClipboard(sshPubKey: String) {
        val script = buildSetupOneLiner(sshPubKey)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Centralis Termux SSH Setup", script))
        Toast.makeText(context, "Script Termux copiado! Cole no Termux.", Toast.LENGTH_SHORT).show()
    }

    fun copySshCommandToClipboard() {
        val cmd = _status.value.sshConnectCommand.ifBlank { "ssh -p $SSH_PORT <IP-TAILSCALE>" }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Comando SSH Centralis", cmd))
        Toast.makeText(context, "Comando SSH copiado: $cmd", Toast.LENGTH_SHORT).show()
    }

    /**
     * Triggers Termux's official RUN_COMMAND background/foreground intent (requires
     * `allow-external-apps = true` in `~/.termux/termux.properties`). Falls back to opening Termux UI.
     */
    fun launchTermuxRunCommand(sshPubKey: String) {
        copySetupScriptToClipboard(sshPubKey)
        val script = buildSetupOneLiner(sshPubKey)
        val ok = runCatching {
            val intent = Intent("com.termux.RUN_COMMAND").apply {
                setClassName(PKG_TERMUX, "com.termux.app.RunCommandService")
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/sh")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", script))
                putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
            }
            context.startService(intent)
            true
        }.getOrDefault(false)

        if (!ok) {
            openTermux()
            Toast.makeText(
                context,
                "Termux aberto — cole o script já copiado na área de transferência.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun openTermux() {
        val launch = context.packageManager.getLaunchIntentForPackage(PKG_TERMUX)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(launch) }
        } else {
            openTermuxDownloadPage()
        }
    }

    fun openTailscale() {
        val launch = context.packageManager.getLaunchIntentForPackage(PKG_TAILSCALE)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(launch) }
        } else {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$PKG_TAILSCALE"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun openTermuxDownloadPage() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        }.getOrDefault(false)
    }

    private fun isLocalPortOpen(port: Int): Boolean {
        return runCatching {
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", port), 350)
                true
            }
        }.getOrDefault(false)
    }

    private fun detectNetworkIps(): Pair<String, String> {
        var tailscaleIp = ""
        var lanIp = ""
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        // Tailscale CGNAT range is 100.64.0.0/10 (second octet 64..127)
                        val octets = ip.split('.')
                        val isTailscaleRange = octets.size == 4 &&
                            octets[0] == "100" &&
                            (octets[1].toIntOrNull() ?: 0) in 64..127
                        if (nif.name.startsWith("tun", true) || isTailscaleRange) {
                            if (tailscaleIp.isBlank()) tailscaleIp = ip
                        } else if (addr.isSiteLocalAddress) {
                            if (lanIp.isBlank()) lanIp = ip
                        }
                    }
                }
            }
        }
        return tailscaleIp to lanIp
    }
}
