package com.goodybox.mobile.data.crypto

import com.goodybox.mobile.data.remote.SyncItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class E2eeCryptoTest {

    @Test
    fun deriveAndAesGcmRoundTripWithAadAndTamperDetection() {
        val k1 = E2eeCrypto.deriveMasterKey("demo_user", "MySecret#2026")
        val k2 = E2eeCrypto.deriveMasterKey("  DEMO_USER ", "MySecret#2026")
        val kOther = E2eeCrypto.deriveMasterKey("demo_user", "OtherPass#2026")
        assertEquals(E2eeCrypto.KEY_BYTES, k1.size)
        assertArrayEquals(k1, k2)
        assertFalse(k1.contentEquals(kOther))

        val aad = "relay-req:job-1".toByteArray()
        val plain = "帮我查一下今天的工作摘要".toByteArray()
        val env1 = E2eeCrypto.encryptEnvelope(k1, plain, aad)
        val env2 = E2eeCrypto.encryptEnvelope(k1, plain, aad)
        assertTrue(E2eeCrypto.isEncryptedEnvelope(env1))
        assertNotEquals(env1, env2)
        assertArrayEquals(plain, E2eeCrypto.decryptEnvelope(k1, env1, aad))
        assertNull(E2eeCrypto.decryptEnvelope(kOther, env1, aad))
        assertNull(E2eeCrypto.decryptEnvelope(k1, env1, "relay-req:job-2".toByteArray()))
        val tampered = env1.dropLast(2) + (if (env1[env1.length - 2] == 'A') 'B' else 'A') + env1.last()
        assertNull(E2eeCrypto.decryptEnvelope(k1, tampered, aad))
    }

    @Test
    fun syncItemCipherRoundTripHidesPlaintextFields() {
        val key = E2eeCrypto.deriveMasterKey("demo_user", "StrongVault#2026")
        val item = SyncItem(
            uuid = "e2ee-todo-99",
            date = "2026-12-21",
            title = "机密评审会",
            desc = "讨论核心架构",
            text = "机密评审会",
            done = true,
            time = "15:30",
            remindMinutes = 15,
            updatedAt = 1797864000000L,
        )
        val wire = E2eeCrypto.encryptSyncItem(item, key)
        assertEquals("", wire.title)
        assertEquals("", wire.desc)
        assertEquals("", wire.text)
        assertEquals("", wire.time)
        assertTrue(E2eeCrypto.isEncryptedEnvelope(wire.cipher))

        val (restored, ok) = E2eeCrypto.decryptSyncItem(wire, key)
        assertTrue(ok)
        assertEquals(item.title, restored.title)
        assertEquals(item.desc, restored.desc)
        assertEquals(true, restored.done)
        assertEquals("15:30", restored.time)
        assertEquals(15, restored.remindMinutes)

        val (_, badOk) = E2eeCrypto.decryptSyncItem(wire, E2eeCrypto.deriveMasterKey("demo_user", "Wrong"))
        assertFalse(badOk)
    }
}
