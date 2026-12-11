package com.musichub.vk

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class VkSessionVaultTest {
    @Test fun `keychain stores a reference rather than the token`() {
        val entries = mutableMapOf<String, String>()
        val vault = MacVkSessionVault(object : VkKeychain {
            override fun put(account: String, value: String) { entries[account] = value }
            override fun get(account: String) = entries.getValue(account)
            override fun delete(account: String) { entries.remove(account) }
        })
        val saved = vault.encrypt("sample-token")
        assertNotEquals("sample-token", saved)
        assertEquals("sample-token", vault.decrypt(saved))
        vault.delete(saved)
        assertFailsWith<NoSuchElementException> { vault.decrypt(saved) }
        assertFailsWith<IllegalArgumentException> { vault.decrypt("dpapi-v1:invalid") }
    }

    @Test fun `mac keychain can store and recover a session`() {
        if (System.getenv("UNISON_KEYCHAIN_TEST") != "1") return
        check(System.getProperty("os.name").startsWith("Mac"))
        val vault = MacVkSessionVault()
        val reference = vault.encrypt("synthetic-vk-token")
        assertEquals("synthetic-vk-token", vault.decrypt(reference))
        vault.delete(reference)
        assertFailsWith<IllegalStateException> { vault.decrypt(reference) }
    }
}
