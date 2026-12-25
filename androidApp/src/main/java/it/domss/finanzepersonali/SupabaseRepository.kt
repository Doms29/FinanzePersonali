package it.domss.finanzepersonali

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class CloudSession(val accessToken: String, val refreshToken: String, val userId: String, val expiresAt: Long)
data class FinanceData(
    val accounts: List<JsonObject> = emptyList(),
    val transactions: List<JsonObject> = emptyList(),
    val recurring: List<JsonObject> = emptyList(),
    val goals: List<JsonObject> = emptyList(),
    val categories: List<JsonObject> = emptyList(),
    val budgets: List<JsonObject> = emptyList(),
    /** Debiti e crediti con le persone. */
    val debts: List<JsonObject> = emptyList(),
    /** Movimenti eliminati negli ultimi 30 giorni. */
    val trash: List<JsonObject> = emptyList(),
    /** Quando manca la rete: ora (millisecondi) dell'ultima copia salvata. */
    val offlineSince: Long? = null,
)

/** Il server ha risposto con un errore (a differenza di IOException: la rete c'era). */
internal class ServerException(message: String, val code: Int) : IllegalStateException(message)

private val REFRESH_LOCK = Mutex()

class SupabaseRepository(context: Context, baseUrl: String = BuildConfig.SUPABASE_URL) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val gson = Gson()
    private val prefs = appContext.getSharedPreferences("secure_session", Context.MODE_PRIVATE)
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private val base = baseUrl.trimEnd('/')
    @Volatile private var currentSession: CloudSession? = null
    private val offline = OfflineStore(appContext)

    fun restoreSession(): CloudSession? = runCatching {
        val encoded = prefs.getString("blob", null) ?: return null
        val iv = Base64.getDecoder().decode(prefs.getString("iv", ""))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, Vault.key(), GCMParameterSpec(128, iv))
        gson.fromJson(cipher.doFinal(Base64.getDecoder().decode(encoded)).decodeToString(), CloudSession::class.java)
    }.getOrNull()?.also { currentSession = it }

    internal fun saveSession(session: CloudSession) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, Vault.key())
        val encrypted = cipher.doFinal(gson.toJson(session).toByteArray())
        prefs.edit().putString("blob", Base64.getEncoder().encodeToString(encrypted))
            .putString("iv", Base64.getEncoder().encodeToString(cipher.iv)).apply()
        currentSession = session
    }

    private suspend fun call(path: String, method: String = "GET", token: String? = null, body: JsonObject? = null, extraHeaders: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url("$base$path").header("apikey", BuildConfig.SUPABASE_ANON_KEY).header("Accept", "application/json")
        if (token != null) builder.header("Authorization", "Bearer $token")
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        val requestBody = body?.let { gson.toJson(it).toRequestBody(mediaType) }
        builder.method(method, if (method == "GET" || method == "DELETE") null else requestBody ?: "{}".toRequestBody(mediaType))
        http.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { gson.fromJson(text, JsonObject::class.java).get("message")?.asString }.getOrNull()
                throw ServerException(message ?: "Errore di sincronizzazione (${response.code}).", response.code)
            }
            text
        }
    }

    suspend fun login(email: String, password: String): CloudSession {
        val body = JsonObject().apply { addProperty("email", email.trim()); addProperty("password", password) }
        val data = gson.fromJson(call("/auth/v1/token?grant_type=password", "POST", body = body), JsonObject::class.java)
        return sessionFrom(data).also(::saveSession)
    }

    suspend fun signUp(email: String, password: String): String {
        val body = JsonObject().apply { addProperty("email", email.trim()); addProperty("password", password) }
        val data = gson.fromJson(call("/auth/v1/signup", "POST", body = body), JsonObject::class.java)
        val access = data.get("access_token")?.asString
        if (access != null) saveSession(sessionFrom(data))
        return if (access != null) "Account creato e accesso effettuato." else "Account creato. Controlla l’email per confermare l’indirizzo."
    }

    private fun sessionFrom(data: JsonObject): CloudSession {
        val user = data.getAsJsonObject("user") ?: error("Risposta di accesso non valida.")
        return CloudSession(data.get("access_token").asString, data.get("refresh_token").asString, user.get("id").asString,
            System.currentTimeMillis() / 1000 + (data.get("expires_in")?.asLong ?: 3600))
    }

    private suspend fun validSession(old: CloudSession): CloudSession {
        fun CloudSession.fresh() = expiresAt > System.currentTimeMillis() / 1000 + 60
        (currentSession ?: old).takeIf { it.fresh() }?.let { return it }
        return REFRESH_LOCK.withLock { refreshSession(old) }
    }

    /** Un rinnovo alla volta: app, widget e notifiche condividono la sessione salvata e il token vale una volta sola. */
    private suspend fun refreshSession(old: CloudSession): CloudSession {
        val latest = restoreSession() ?: currentSession ?: old
        if (latest.expiresAt > System.currentTimeMillis() / 1000 + 60) return latest
        val body = JsonObject().apply { addProperty("refresh_token", latest.refreshToken) }
        val data = gson.fromJson(call("/auth/v1/token?grant_type=refresh_token", "POST", body = body), JsonObject::class.java)
        return sessionFrom(data).also(::saveSession)
    }

    suspend fun logout(session: CloudSession?) {
        val latest = currentSession ?: session
        if (latest != null) runCatching { call("/auth/v1/logout", "POST", token = latest.accessToken) }
        prefs.edit().clear().apply()
        PaymentInbox(appContext).clear()
        offline.clear()
        currentSession = null
    }

    /** Dati aggiornati dal server. Senza rete usa l'ultima copia salvata sul telefono, se c'è. */
    suspend fun load(session: CloudSession): FinanceData {
        try {
            syncPending(session)
            val fresh = download(session)
            withContext(Dispatchers.IO) { offline.saveSnapshot(session.userId, fresh) }
            return withPending(fresh, offline.pending(session.userId))
        } catch (e: IOException) {
            val saved = withContext(Dispatchers.IO) { offline.snapshot(session.userId) } ?: throw IOException("Connessione assente. Riprova quando torna internet.", e)
            return withPending(saved.data.copy(offlineSince = saved.savedAt), offline.pending(session.userId))
        }
    }

    /** Copia sul telefono, per mostrare subito qualcosa mentre arrivano i dati. */
    internal suspend fun cached(session: CloudSession): FinanceData? = withContext(Dispatchers.IO) { offline.snapshot(session.userId)?.data?.let { withPending(it, offline.pending(session.userId)) } }

    /** Invia i movimenti registrati senza rete. Uno rifiutato dal server resta in coda con il motivo. */
    internal suspend fun syncPending(session: CloudSession) {
        for (tx in offline.pending(session.userId)) {
            try { sendMovement(session, tx); offline.remove(tx.s("id")) }
            catch (e: ServerException) {
                if (e.code !in 400..499 || e.code in listOf(401, 408, 429)) throw e
                offline.edit(tx.s("id")) { it.addProperty(PENDING_ERROR_FIELD, e.message) }
            }
        }
    }

    private suspend fun sendMovement(session: CloudSession, tx: JsonObject) {
        call("/rest/v1/transactions?on_conflict=id", "POST", validSession(session).accessToken, forServer(tx), mapOf("Prefer" to "resolution=ignore-duplicates,return=minimal"))
    }

    /** Salva un movimento nuovo. Restituisce false se manca la rete: resta sul telefono e parte appena torna. */
    internal suspend fun addMovement(session: CloudSession, values: JsonObject): Boolean {
        val tx = newMovement(values, session.userId)
        return try { sendMovement(session, tx); true }
        catch (e: IOException) { withContext(Dispatchers.IO) { offline.put(tx) }; SyncPendingWorker.schedule(appContext); false }
    }

    internal suspend fun changeMovement(session: CloudSession, id: String, values: JsonObject) {
        val waiting = withContext(Dispatchers.IO) { offline.edit(id) { row -> values.entrySet().forEach { (key, value) -> row.add(key, value) }; row.remove(PENDING_ERROR_FIELD) } }
        if (waiting) SyncPendingWorker.schedule(appContext) else update(session, "transactions", id, values)
    }

    internal suspend fun removeMovement(session: CloudSession, id: String) {
        if (!withContext(Dispatchers.IO) { offline.remove(id) }) delete(session, "transactions", id)
    }

    internal suspend fun restoreFromTrash(session: CloudSession, id: String) {
        call("/rest/v1/rpc/restore_transaction", "POST", validSession(session).accessToken, json("p_id" to id))
    }

    /** Movimenti nel cestino da più di 30 giorni: via anche la foto dello scontrino. */
    private suspend fun purgeTrash(session: CloudSession, rows: List<JsonObject>) = rows.forEach { row ->
        runCatching {
            row.getAsJsonObject("payload")?.s("receipt_path")?.takeIf { it.isNotEmpty() }?.let { path -> runCatching { deleteReceipt(session, path) } }
            delete(session, "deleted_transactions", row.s("id"))
        }
    }

    private suspend fun download(session: CloudSession): FinanceData {
        val token = validSession(session).accessToken
        suspend fun table(name: String, query: String) = gson.fromJson(call("/rest/v1/$name?$query", token = token), JsonArray::class.java).map { it.asJsonObject }
        val accounts = table("accounts", "select=*&order=created_at.asc")
        val recurring = table("recurring_rules", "select=*&order=next_due.asc")
        val goals = table("savings_goals", "select=*&order=created_at.desc")
        val categories = table("categories", "select=*&order=name.asc")
        val budgets = table("budgets", "select=id,category_id,amount,currency&order=created_at.asc")
        val transactions = mutableListOf<JsonObject>()
        var offset = 0
        while (true) {
            val page = table("transactions", "select=*&order=occurred_on.desc,id.desc&limit=1000&offset=$offset")
            transactions += page
            if (page.size < 1000) break
            offset += page.size
        }
        // Tabelle della 3.0: se il database non è ancora aggiornato l'app funziona lo stesso.
        suspend fun optional(name: String, query: String) = try { table(name, query) } catch (e: ServerException) { if (e.code == 404) emptyList() else throw e }
        val debts = optional("person_debts", "select=*&order=created_at.desc")
        val limit = Instant.now().minus(TRASH_DAYS, ChronoUnit.DAYS)
        val (trash, expired) = optional("deleted_transactions", "select=*&order=deleted_at.desc&limit=500").partition { row -> runCatching { java.time.OffsetDateTime.parse(row.s("deleted_at")).toInstant() > limit }.getOrDefault(true) }
        purgeTrash(session, expired)
        return FinanceData(accounts, transactions, recurring, goals, categories, budgets, debts, trash)
    }

    /**
     * Chiede al server di creare i movimenti ricorrenti in scadenza (funzione SQL
     * generate_due_recurring, la stessa usata dal sito e dal job orario).
     * Restituisce true se sono stati creati movimenti, così il chiamante ricarica i dati.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun generateDueMovements(session: CloudSession, data: FinanceData): Boolean {
        val token = validSession(session).accessToken
        val created = call("/rest/v1/rpc/generate_due_recurring", "POST", token, JsonObject()).trim().toIntOrNull() ?: 0
        return created > 0
    }

    suspend fun insert(session: CloudSession, table: String, values: JsonObject) {
        val token = validSession(session).accessToken
        val payload = values.deepCopy().apply { addProperty("user_id", session.userId) }
        call("/rest/v1/$table", "POST", token, payload, mapOf("Prefer" to "return=minimal"))
    }

    /** Inserisce e restituisce la riga creata (serve il suo id). */
    internal suspend fun insertReturning(session: CloudSession, table: String, values: JsonObject): JsonObject {
        val payload = values.deepCopy().apply { addProperty("user_id", session.userId) }
        return gson.fromJson(call("/rest/v1/$table", "POST", validSession(session).accessToken, payload, mapOf("Prefer" to "return=representation")), JsonArray::class.java).first().asJsonObject
    }

    /** Pagamento confermato da una notifica: se è già stato salvato (stesso external_id) non crea un doppione. */
    internal suspend fun insertPayment(session: CloudSession, values: JsonObject) {
        val payload = values.deepCopy().apply { addProperty("user_id", session.userId) }
        call("/rest/v1/transactions?on_conflict=user_id,external_id", "POST", validSession(session).accessToken, payload, mapOf("Prefer" to "resolution=ignore-duplicates,return=minimal"))
    }

    suspend fun update(session: CloudSession, table: String, id: String, values: JsonObject) {
        call("/rest/v1/$table?id=eq.$id", "PATCH", validSession(session).accessToken, values, mapOf("Prefer" to "return=minimal"))
    }

    /**
     * "Già ricevuto / Già pagato": il server aggiunge il movimento (o lo salta) e passa alla data successiva.
     * Restituisce la nuova data prevista, null se la ricorrenza è finita.
     */
    internal suspend fun settleRecurring(session: CloudSession, rule: JsonObject, choice: SettleChoice): String? =
        call("/rest/v1/rpc/settle_recurring_occurrence", "POST", validSession(session).accessToken, settlePayload(rule, choice))
            .trim().trim('"').takeUnless { it.isEmpty() || it == "null" }

    suspend fun delete(session: CloudSession, table: String, id: String) {
        call("/rest/v1/$table?id=eq.$id", "DELETE", validSession(session).accessToken)
    }

    /** Guida al primo accesso: vista o no, salvato nei dati dell'account (user_metadata). */
    suspend fun onboardingDone(session: CloudSession): Boolean =
        onboardingDoneFrom(gson.fromJson(call("/auth/v1/user", token = validSession(session).accessToken), JsonObject::class.java))

    suspend fun markOnboardingDone(session: CloudSession) {
        val body = JsonObject().apply { add("data", JsonObject().apply { addProperty(ONBOARDING_KEY, true) }) }
        call("/auth/v1/user", "PUT", validSession(session).accessToken, body)
    }

    /** Foto degli scontrini nel bucket privato "receipts" (percorso "<user_id>/<nome>.jpg"). */
    private suspend fun storage(path: String, method: String, session: CloudSession, body: ByteArray? = null): ByteArray = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url("$base/storage/v1/object/$path")
            .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            .header("Authorization", "Bearer ${validSession(session).accessToken}")
        builder.method(method, body?.toRequestBody("image/jpeg".toMediaType()))
        if (body != null) builder.header("x-upsert", "false")
        http.newCall(builder.build()).execute().use { response ->
            val bytes = response.body?.bytes() ?: ByteArray(0)
            if (!response.isSuccessful) {
                val message = runCatching { gson.fromJson(bytes.decodeToString(), JsonObject::class.java).get("message")?.asString }.getOrNull()
                error(message ?: "Errore con la foto dello scontrino (${response.code}).")
            }
            bytes
        }
    }

    suspend fun uploadReceipt(session: CloudSession, path: String, jpeg: ByteArray) { storage("$RECEIPTS_BUCKET/$path", "POST", session, jpeg) }
    suspend fun downloadReceipt(session: CloudSession, path: String): ByteArray = storage("authenticated/$RECEIPTS_BUCKET/$path", "GET", session)
    suspend fun deleteReceipt(session: CloudSession, path: String) { storage("$RECEIPTS_BUCKET/$path", "DELETE", session) }

    suspend fun requestPasswordReset(email: String) {
        call("/auth/v1/recover?redirect_to=https%3A%2F%2Ffinanzepersonali-domss.vercel.app", "POST",
            body = JsonObject().apply { addProperty("email", email.trim()) })
    }
}
