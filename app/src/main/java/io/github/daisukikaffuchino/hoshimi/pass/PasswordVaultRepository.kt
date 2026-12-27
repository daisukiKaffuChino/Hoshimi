package io.github.daisukikaffuchino.hoshimi.pass

import io.github.daisukikaffuchino.hoshimi.bridge.BridgeBootstrapScript
import io.github.daisukikaffuchino.hoshimi.data.db.dao.PasswordDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.PasswordEntryEntity
import io.github.daisukikaffuchino.hoshimi.security.FieldCrypto
import io.github.daisukikaffuchino.hoshimi.site.SiteSettingsResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local credential vault storing AES-256-GCM Keystore-encrypted passwords in Room `pass` table.
 * Plaintext is only decrypted on-demand in memory after biometric/device-credential verification.
 */
@Singleton
class PasswordVaultRepository @Inject constructor(
    private val passwordDao: PasswordDao,
    private val fieldCrypto: FieldCrypto
) {
    fun observeAll(): Flow<List<PasswordEntryEntity>> = passwordDao.observeAll()

    suspend fun findForUrl(url: String): List<PasswordEntryEntity> = withContext(Dispatchers.IO) {
        val domain = SiteSettingsResolver.extractDomain(url) ?: return@withContext emptyList()
        passwordDao.getByUrl(domain)
    }

    suspend fun saveCredential(
        urlOrDomain: String,
        username: String,
        plaintextPassword: String,
        name: String? = null,
        note: String? = null
    ) = withContext(Dispatchers.IO) {
        val normalizedHost = SiteSettingsResolver.extractDomain(urlOrDomain)
            ?: urlOrDomain.trim().lowercase()
        if (normalizedHost.isEmpty() || username.isBlank() || plaintextPassword.isEmpty()) return@withContext
        val encrypted = fieldCrypto.encrypt(plaintextPassword)
        val now = System.currentTimeMillis()
        passwordDao.upsert(
            PasswordEntryEntity(
                id = "pass-${UUID.randomUUID()}",
                name = name?.takeIf { it.isNotBlank() } ?: normalizedHost,
                url = normalizedHost,
                username = username.trim(),
                passwordEnc = encrypted,
                note = note?.takeIf { it.isNotBlank() },
                createdAt = now,
                updatedAt = now
            )
        )
    }

    fun decryptPassword(entry: PasswordEntryEntity): String =
        fieldCrypto.decrypt(entry.passwordEnc)

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        passwordDao.deleteById(id)
    }

    companion object {
        fun buildAutofillScript(username: String, password: String): String {
            val qUser = BridgeBootstrapScript.quoteJs(username)
            val qPass = BridgeBootstrapScript.quoteJs(password)
            return """
                (function(u, p) {
                  'use strict';
                  function setVal(el, val) {
                    if (!el) return;
                    var proto = Object.getPrototypeOf(el);
                    var desc = proto && Object.getOwnPropertyDescriptor(proto, 'value');
                    if (desc && desc.set) desc.set.call(el, val); else el.value = val;
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                  }
                  var passInput = document.querySelector('input[type="password"]:not([disabled])');
                  if (passInput) {
                    setVal(passInput, p);
                    var form = passInput.form || document;
                    var userInput = form.querySelector('input[type="email"]:not([disabled]), input[type="text"]:not([disabled]), input[name*="user" i]:not([disabled])');
                    if (userInput) setVal(userInput, u);
                  }
                })($qUser, $qPass);
            """.trimIndent()
        }
    }
}
