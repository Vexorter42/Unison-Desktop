package com.musichub.vk

import com.sun.jna.platform.win32.Crypt32Util
import java.util.Base64

internal object VkTestConfig {
    val secret: String by lazy {
        System.getenv("UNISON_VK_TEST_CLIENT_SECRET")?.takeIf { it.isNotBlank() }
            ?: VkTestConfig::class.java.getResourceAsStream("/unison-vk-client.txt")?.bufferedReader(Charsets.UTF_8)?.use { it.readText().trim() }.orEmpty()
    }
    private val isMac: Boolean get() = System.getProperty("os.name").startsWith("Mac", ignoreCase = true)
    private val macVault by lazy { MacVkSessionVault() }
    val enabled: Boolean get() = secret.isNotBlank() && (isMac || System.getProperty("os.name").startsWith("Windows", ignoreCase = true))
    fun encrypt(token: String): String = if (isMac) macVault.encrypt(token) else "dpapi-v1:" + Base64.getEncoder().encodeToString(Crypt32Util.cryptProtectData(token.toByteArray(Charsets.UTF_8)))
    fun delete(value: String?) { if (isMac && value?.startsWith("keychain-v1:") == true) macVault.delete(value) }
    fun decrypt(value: String): String {
        if (isMac && value.startsWith("keychain-v1:")) return macVault.decrypt(value)
        require(value.startsWith("dpapi-v1:")) { "Не удалось прочитать сессию ВК" }
        return Crypt32Util.cryptUnprotectData(Base64.getDecoder().decode(value.removePrefix("dpapi-v1:"))).toString(Charsets.UTF_8)
    }
}
