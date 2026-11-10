package com.milad.vpn.data

import android.content.SharedPreferences
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionSnapshotStoreTest {
    private fun snapshot() = SubscriptionSnapshot(
        account = Account(
            username = "owner", status = "ACTIVE", statusMessage = "Active", quotaBytes = 100,
            unlimited = false, usedBytes = 20, uploadBytes = 10, downloadBytes = 10,
            remainingBytes = 80, expiresAt = null, daysLeft = null, usageSyncedAt = null, id = 42,
        ),
        subscriptions = emptyList(),
        fetchedAtMillis = 1234L,
    )

    @Test fun encryptedPreferenceDecryptFailureReturnsUnavailableInsteadOfThrowing() {
        val prefs = FakePreferences().apply {
            values["subscription_snapshot_owner"] = 42L
            values["subscription_snapshot_42"] = "payload"
            failReads = true
        }
        var loggedMessage: String? = null
        var loggedError: Exception? = null
        val store = SessionStore.withPreferences(prefs) { message, error ->
            loggedMessage = message
            loggedError = error
        }

        val result = store.loadSubscriptionSnapshot("owner", 42L)

        assertNull(result)
        assertEquals("Could not read encrypted subscription snapshot; treating it as unavailable", loggedMessage)
        assertTrue(loggedError is SecurityException)
    }

    @Test fun corruptSnapshotIsIgnoredWithoutClearingOtherSessionData() {
        val prefs = FakePreferences().apply {
            values["subscription_snapshot_owner"] = 42L
            values["subscription_snapshot_42"] = "not-json"
            values["username"] = "owner"
            values["token"] = "preserve-this-entry"
        }
        val result = store(prefs).loadSubscriptionSnapshot("owner", 42L)
        assertNull(result)
        assertEquals("owner", prefs.values["username"])
        assertEquals("preserve-this-entry", prefs.values["token"])
    }

    @Test fun snapshotForAnotherUserIsNotReturned() {
        val prefs = FakePreferences().apply {
            values["subscription_snapshot_owner"] = 42L
            values["subscription_snapshot_42"] = snapshot().toJson().toString()
        }
        assertNull(store(prefs).loadSubscriptionSnapshot("other", 42L))
        assertNull(store(prefs).loadSubscriptionSnapshot("owner", 99L))
    }

    @Test fun saveReportsStorageFailureWhenCommitReturnsFalse() {
        val prefs = FakePreferences()
        val store = store(prefs)
        store.username = "owner"
        store.userId = 42L
        prefs.commitResult = false

        val result = persistSubscriptionSnapshot({ store.saveSubscriptionSnapshot(snapshot()) }) { }

        assertEquals(SnapshotPublishResult.STORAGE_FAILED, result)
        assertFalse(prefs.values.containsKey("subscription_snapshot_42"))
    }

    @Test fun saveReportsSuccessOnlyAfterCommitAndCanReadBackTheSnapshot() {
        val prefs = FakePreferences()
        val store = store(prefs)
        store.username = "owner"
        store.userId = 42L

        val result = persistSubscriptionSnapshot({ store.saveSubscriptionSnapshot(snapshot()) }) { }

        assertEquals(SnapshotPublishResult.SAVED, result)
        assertEquals(snapshot(), store.loadSubscriptionSnapshot("owner", 42L))
    }

    private class FakePreferences : SharedPreferences {
        val values = ConcurrentHashMap<String, Any>()
        var failReads = false
        var commitResult = true

        private fun value(key: String): Any? {
            if (failReads) throw SecurityException("simulated encrypted preference read failure")
            return values[key]
        }

        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String, defValue: String?): String? = value(key) as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            (value(key) as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String, defValue: Int): Int = value(key) as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = value(key) as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = value(key) as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = value(key) as? Boolean ?: defValue
        override fun contains(key: String): Boolean {
            if (failReads) throw SecurityException("simulated encrypted preference read failure")
            return values.containsKey(key)
        }
        override fun edit(): SharedPreferences.Editor = FakeEditor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, Any?>()
            private var clearAll = false
            override fun putString(key: String, value: String?): SharedPreferences.Editor = set(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = set(key, values?.toSet())
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = set(key, value)
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = set(key, value)
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = set(key, value)
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = set(key, value)
            override fun remove(key: String): SharedPreferences.Editor = set(key, null)
            override fun clear(): SharedPreferences.Editor { clearAll = true; return this }
            private fun set(key: String, value: Any?): SharedPreferences.Editor { changes[key] = value; return this }
            override fun commit(): Boolean {
                if (!commitResult) return false
                synchronized(values) {
                    if (clearAll) values.clear()
                    changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                }
                return true
            }
            override fun apply() { commit() }
        }
    }

    private fun store(prefs: SharedPreferences) = SessionStore.withPreferences(prefs) { _, _ -> }
}
