package it.domss.finanzepersonali

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.time.LocalDate
import java.time.YearMonth
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CloudSession(val accessToken: String, val refreshToken: String, val userId: String, val expiresAt: Long)
data class FinanceData(
    val accounts: List<JsonObject> = emptyList(),
    val transactions: List<JsonObject> = emptyList(),
    val recurring: List<JsonObject> = emptyList(),
    val goals: List<JsonObject> = emptyList(),
    val categories: List<JsonObject> = emptyList(),
)

class SupabaseRepository(context: Context) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val gson = Gson()
    private val prefs = appContext.getSharedPreferences("secure_session", Context.MODE_PRIVATE)
    private val mediaType = "application/json; charset=utf-8".toMediaType()
    private val base = BuildConfig.SUPABASE_URL.trimEnd('/')
    @Volatile private var currentSession: CloudSession? = null

    fun restoreSession(): CloudSession? = runCatching {
        val encoded = prefs.getString("blob", null) ?: return null
        val iv = Base64.getDecoder().decode(prefs.getString("iv", ""))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        gson.fromJson(cipher.doFinal(Base64.getDecoder().decode(encoded)).decodeToString(), CloudSession::class.java)
    }.getOrNull()?.also { currentSession = it }

    private fun saveSession(session: CloudSession) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(gson.toJson(session).toByteArray())
        prefs.edit().putString("blob", Base64.getEncoder().encodeToString(encrypted))
            .putString("iv", Base64.getEncoder().encodeToString(cipher.iv)).apply()
        currentSession = session
    }

    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("finanze_session", null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder("finanze_session", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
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
                error(message ?: "Errore di sincronizzazione (${response.code}).")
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
        val latest = currentSession ?: old
        if (latest.expiresAt > System.currentTimeMillis() / 1000 + 60) return latest
        val body = JsonObject().apply { addProperty("refresh_token", latest.refreshToken) }
        val data = gson.fromJson(call("/auth/v1/token?grant_type=refresh_token", "POST", body = body), JsonObject::class.java)
        return sessionFrom(data).also(::saveSession)
    }

    suspend fun logout(session: CloudSession?) {
        val latest = currentSession ?: session
        if (latest != null) runCatching { call("/auth/v1/logout", "POST", token = latest.accessToken) }
        prefs.edit().clear().apply()
        currentSession = null
    }

    suspend fun load(session: CloudSession): FinanceData {
        val token = validSession(session).accessToken
        suspend fun table(name: String, query: String) = gson.fromJson(call("/rest/v1/$name?$query", token = token), JsonArray::class.java).map { it.asJsonObject }
        val accounts = table("accounts", "select=*&order=created_at.asc")
        val recurring = table("recurring_rules", "select=*&order=next_due.asc")
        val goals = table("savings_goals", "select=*&order=created_at.desc")
        val categories = table("categories", "select=*&order=name.asc")
        val transactions = mutableListOf<JsonObject>()
        var offset = 0
        while (true) {
            val page = table("transactions", "select=*&order=occurred_on.desc,id.desc&limit=1000&offset=$offset")
            transactions += page
            if (page.size < 1000) break
            offset += page.size
        }
        return FinanceData(accounts, transactions, recurring, goals, categories)
    }

    suspend fun generateDueMovements(session: CloudSession, data: FinanceData): Boolean {
        val today = LocalDate.now()
        val token = validSession(session).accessToken
        var changed = false
        for (rule in data.recurring.filter { it.get("active")?.asBoolean == true && it.get("next_due")?.asString.orEmpty() <= today.toString() }) {
            var due = runCatching { LocalDate.parse(rule.get("next_due").asString) }.getOrNull() ?: continue
            var generated = 0
            while (!due.isAfter(today) && generated < 36) {
                val end = rule.get("end_date")?.takeUnless { it.isJsonNull }?.asString
                if (!end.isNullOrBlank() && due.isAfter(LocalDate.parse(end))) break
                val date = due.toString()
                val alreadyExists = data.transactions.any { it.get("recurring_rule_id")?.asString == rule.get("id").asString && it.get("occurred_on")?.asString == date }
                if (!alreadyExists) {
                    val categoryName = rule.get("category")?.takeUnless { it.isJsonNull }?.asString
                    val kind = rule.get("type").asString
                    val categoryId = data.categories.firstOrNull {
                        it.get("name")?.asString.equals(categoryName, ignoreCase = true) && it.get("kind")?.asString in listOf(kind, "both")
                    }?.get("id")?.asString
                    val tx = JsonObject().apply {
                        addProperty("user_id", session.userId)
                        addProperty("description", rule.get("description").asString)
                        addProperty("amount", rule.get("amount").asDouble)
                        addProperty("type", kind)
                        rule.get("currency")?.takeUnless { it.isJsonNull }?.asString?.let { addProperty("currency", it) }
                        if (categoryName == null) add("category", null) else addProperty("category", categoryName)
                        if (categoryId == null) add("category_id", null) else addProperty("category_id", categoryId)
                        rule.get("account_id")?.let { add("account_id", it) }
                        rule.get("to_account_id")?.let { add("to_account_id", it) }
                        addProperty("recurring_rule_id", rule.get("id").asString)
                        addProperty("occurred_on", date)
                    }
                    call("/rest/v1/transactions", "POST", token, tx, mapOf("Prefer" to "return=minimal"))
                    changed = true
                }
                due = nextDue(due, rule.get("frequency").asString, rule.get("day_of_month")?.asInt ?: 1)
                generated++
            }
            val end = rule.get("end_date")?.takeUnless { it.isJsonNull }?.asString
            val active = end.isNullOrBlank() || !due.isAfter(LocalDate.parse(end))
            update(session, "recurring_rules", rule.get("id").asString, JsonObject().apply {
                addProperty("next_due", due.toString())
                addProperty("last_generated_on", today.toString())
                addProperty("active", active)
            })
            changed = true
        }
        return changed
    }

    private fun nextDue(date: LocalDate, frequency: String, requestedDay: Int): LocalDate = when (frequency) {
        "weekly" -> date.plusWeeks(1)
        "yearly" -> date.plusYears(1).withDayOfMonth(minOf(requestedDay.coerceIn(1, 31), date.plusYears(1).lengthOfMonth()))
        else -> {
            val month = YearMonth.from(date).plusMonths(1)
            month.atDay(minOf(requestedDay.coerceIn(1, 31), month.lengthOfMonth()))
        }
    }

    suspend fun insert(session: CloudSession, table: String, values: JsonObject) {
        val token = validSession(session).accessToken
        val payload = values.deepCopy().apply { addProperty("user_id", session.userId) }
        call("/rest/v1/$table", "POST", token, payload, mapOf("Prefer" to "return=minimal"))
    }

    suspend fun update(session: CloudSession, table: String, id: String, values: JsonObject) {
        call("/rest/v1/$table?id=eq.$id", "PATCH", validSession(session).accessToken, values, mapOf("Prefer" to "return=minimal"))
    }

    suspend fun updateCurrentMonthRecurringMovement(session: CloudSession, recurringId: String, values: JsonObject) {
        val monthStart = LocalDate.now().withDayOfMonth(1)
        val monthAfter = monthStart.plusMonths(1)
        call("/rest/v1/transactions?recurring_rule_id=eq.$recurringId&occurred_on=gte.$monthStart&occurred_on=lt.$monthAfter", "PATCH", validSession(session).accessToken, values, mapOf("Prefer" to "return=minimal"))
    }

    suspend fun delete(session: CloudSession, table: String, id: String) {
        call("/rest/v1/$table?id=eq.$id", "DELETE", validSession(session).accessToken)
    }

    suspend fun requestPasswordReset(email: String) {
        call("/auth/v1/recover?redirect_to=https%3A%2F%2Ffinanzepersonali-domss.vercel.app", "POST",
            body = JsonObject().apply { addProperty("email", email.trim()) })
    }
}
