package it.domss.finanzepersonali

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Cifra i dati salvati sul telefono con una chiave che resta nel portachiavi di Android. */
internal object Vault {
    private const val KEY = "finanze_session"

    /** Nei test non c'è il portachiavi di Android. */
    internal var testKey: SecretKey? = null

    fun key(): SecretKey {
        testKey?.let { return it }
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    fun seal(plain: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, key()); byteArrayOf(iv.size.toByte()) + iv + doFinal(plain) }
    fun open(sealed: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run {
        val size = sealed[0].toInt()
        init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 1, size)); doFinal(sealed, 1 + size, sealed.size - 1 - size)
    }
}

/** Campo aggiunto solo sul telefono: il movimento aspetta ancora di essere inviato. */
internal const val PENDING_FIELD = "_pending"
internal const val PENDING_ERROR_FIELD = "_pending_error"
internal fun isPending(tx: JsonObject) = tx.b(PENDING_FIELD)

/** Logica pura (testata): i movimenti in attesa si aggiungono a quelli del server, senza ripetere quelli già arrivati. */
internal fun withPending(data: FinanceData, pending: List<JsonObject>): FinanceData {
    if (pending.isEmpty()) return data
    val known = data.transactions.map { it.s("id") }.toSet()
    val waiting = pending.filter { it.s("id") !in known }.map { tx -> tx.deepCopy().apply { addProperty(PENDING_FIELD, true) } }
    return data.copy(transactions = (data.transactions + waiting).sortedWith(compareByDescending<JsonObject> { it.s("occurred_on") }.thenByDescending { it.s("created_at") }))
}

/** Righe da inviare al server: senza i campi che servono solo sul telefono. */
internal fun forServer(tx: JsonObject): JsonObject = tx.deepCopy().apply { remove(PENDING_FIELD); remove(PENDING_ERROR_FIELD) }

/**
 * Uso senza rete: ultima copia dei dati e coda dei movimenti registrati offline, cifrate nella memoria privata dell'app.
 * Ogni movimento ha già il suo identificativo, quindi inviarlo due volte non crea doppioni.
 */
internal class OfflineStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "offline")
    private val gson = Gson()

    private fun write(name: String, text: String) {
        dir.mkdirs()
        val temp = File(dir, "$name.tmp")
        temp.writeBytes(Vault.seal(text.toByteArray()))
        if (!temp.renameTo(File(dir, name))) { File(dir, name).delete(); temp.renameTo(File(dir, name)) }
    }
    private fun read(name: String): String? = File(dir, name).takeIf { it.exists() }?.let { runCatching { Vault.open(it.readBytes()).decodeToString() }.getOrNull() }

    fun saveSnapshot(userId: String, data: FinanceData) { synchronized(LOCK) { runCatching { write("snapshot", gson.toJson(Snapshot(userId, System.currentTimeMillis(), data))) } } }
    fun snapshot(userId: String): Snapshot? = synchronized(LOCK) { read("snapshot")?.let { runCatching { gson.fromJson(it, Snapshot::class.java) }.getOrNull() }?.takeIf { it.userId == userId } }

    private fun queue(): List<JsonObject> = read("pending")?.let { runCatching { gson.fromJson(it, JsonArray::class.java).map { row -> row.asJsonObject } }.getOrNull() }.orEmpty()
    private fun saveQueue(rows: List<JsonObject>) = write("pending", gson.toJson(rows))

    fun pending(userId: String): List<JsonObject> = synchronized(LOCK) { queue().filter { it.s("user_id") == userId } }
    fun put(tx: JsonObject) = synchronized(LOCK) { saveQueue(queue().filter { it.s("id") != tx.s("id") } + forServer(tx)) }
    /** Modifica un movimento in attesa; false se non è (più) in coda. */
    fun edit(id: String, change: (JsonObject) -> Unit): Boolean = synchronized(LOCK) {
        val rows = queue()
        val row = rows.firstOrNull { it.s("id") == id } ?: return false
        change(row); saveQueue(rows); true
    }
    fun remove(id: String): Boolean = synchronized(LOCK) { val rows = queue(); rows.any { it.s("id") == id }.also { if (it) saveQueue(rows.filter { row -> row.s("id") != id }) } }
    fun clear() { synchronized(LOCK) { dir.deleteRecursively() } }

    data class Snapshot(val userId: String, val savedAt: Long, val data: FinanceData)
    private companion object { val LOCK = Any() }
}

/** Prepara un movimento nuovo: identificativo e ora di creazione decisi dal telefono. */
internal fun newMovement(values: JsonObject, userId: String): JsonObject = values.deepCopy().apply {
    if (s("id").isEmpty()) addProperty("id", UUID.randomUUID().toString())
    if (s("created_at").isEmpty()) addProperty("created_at", Instant.now().toString())
    addProperty("user_id", userId)
}

/** Invia i movimenti in attesa appena torna la connessione. */
class SyncPendingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = SupabaseRepository(applicationContext)
        val session = repo.restoreSession() ?: return Result.success()
        return try {
            repo.syncPending(session)
            FinanceWidgets.refreshNow(applicationContext)
            Result.success()
        } catch (e: IOException) { Result.retry() }
        catch (e: ServerException) { if (runAttemptCount < 5) Result.retry() else Result.failure() }
    }

    companion object {
        /** [delayMs]: tempo lasciato per annullare. */
        fun schedule(context: Context, delayMs: Long = 0) {
            val request = OneTimeWorkRequestBuilder<SyncPendingWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS).build()
            WorkManager.getInstance(context).enqueueUniqueWork("sync-pending", if (delayMs > 0) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
