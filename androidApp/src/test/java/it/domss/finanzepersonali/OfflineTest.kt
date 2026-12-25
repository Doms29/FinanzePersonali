package it.domss.finanzepersonali

import android.content.Context
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Uso senza rete e spesa rapida dal widget, con un server finto che si può spegnere e riaccendere. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OfflineTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val session = CloudSession("token", "refresh", "me", Long.MAX_VALUE)
    private val saved = mutableListOf<JsonObject>()
    private var posts = 0
    private var reject = false
    private lateinit var server: MockWebServer
    private lateinit var repo: SupabaseRepository

    private fun start(port: Int = 0) {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (request.method == "POST" && path.startsWith("/rest/v1/transactions")) {
                    posts++
                    if (reject) return MockResponse().setResponseCode(400).setBody("""{"message":"Conto eliminato"}""")
                    val row = JsonParser.parseString(request.body.readUtf8()).asJsonObject
                    if (saved.none { it.s("id") == row.s("id") }) saved += row // come on_conflict=id
                    return MockResponse().setResponseCode(201)
                }
                if (request.method == "DELETE") { val id = path.substringAfter("eq."); saved.removeAll { it.s("id") == id }; return MockResponse().setResponseCode(204) }
                if (path.startsWith("/rest/v1/person_debts") || path.startsWith("/rest/v1/deleted_transactions")) return MockResponse().setResponseCode(404).setBody("""{"message":"manca"}""")
                val rows = when { path.startsWith("/rest/v1/accounts") -> listOf(json("id" to "c", "name" to "Contanti", "opening_balance" to 100, "currency" to "EUR")); path.startsWith("/rest/v1/transactions") -> saved; else -> emptyList() }
                return MockResponse().setBody(JsonArray().apply { rows.forEach { add(it) } }.toString())
            }
        }
        server.start(port)
    }

    @Before fun setUp() {
        Vault.testKey = SecretKeySpec(ByteArray(32) { 7 }, "AES")
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        start(); repo = SupabaseRepository(context, server.url("/").toString()); repo.saveSession(session)
    }
    @After fun tearDown() { runCatching { server.shutdown() }; Vault.testKey = null }

    private fun coffee() = json("description" to "Caffè", "amount" to 1.2, "type" to "expense", "account_id" to "c", "occurred_on" to LocalDate.now().toString())
    private fun balance(data: FinanceData) = accountBalance(data, data.accounts[0])

    @Test fun savesOfflineAndSendsOnceWhenTheNetworkIsBack() = runBlocking {
        assertNull("nuove tabelle mancanti: funziona lo stesso", repo.load(session).offlineSince)
        val port = server.port; server.shutdown()
        assertFalse(repo.addMovement(session, coffee()))
        val offline = repo.load(session)
        assertNotNull(offline.offlineSince); assertEquals(98.8, balance(offline), 1e-9); assertTrue(isPending(offline.transactions.single()))
        repo.changeMovement(session, offline.transactions[0].s("id"), json("amount" to 2))
        assertEquals(98.0, balance(repo.load(session)), 1e-9)

        start(port)
        val online = repo.load(session)
        assertNull(online.offlineSince); assertEquals(98.0, balance(online), 1e-9); assertFalse(isPending(online.transactions.single()))
        assertEquals(1, saved.size); assertFalse(saved[0].has(PENDING_FIELD)); assertEquals("me", saved[0].s("user_id"))
        repo.load(session); assertEquals("inviato una volta sola", 1, posts)
    }

    @Test fun rejectedMovementStaysVisibleWithItsReason() = runBlocking {
        repo.load(session); val port = server.port; server.shutdown()
        repo.addMovement(session, coffee()); reject = true; start(port)
        val tx = repo.load(session).transactions.single()
        assertEquals("Conto eliminato", tx.s(PENDING_ERROR_FIELD))
        repo.removeMovement(session, tx.s("id")); assertTrue(repo.load(session).transactions.isEmpty())
    }

    @Test fun logoutClearsEverythingOnThePhone() = runBlocking {
        repo.load(session); server.shutdown(); repo.addMovement(session, coffee()); repo.logout(session)
        assertNull(OfflineStore(context).snapshot("me")); assertTrue(OfflineStore(context).pending("me").isEmpty())
    }

    @Test fun widgetExpenseCanBeUndoneAndIgnoresDoubleTaps() = runBlocking {
        FinanceWidgets.save(context, WidgetState(available = 50.0, cash = WidgetAccount("c", "Contanti", 100.0, "EUR"), frequent = listOf(WidgetExpense("Caffè", 1.2, "EUR", "c", "Contanti", "Bar", null))))
        val id = object : androidx.glance.GlanceId {}
        val tap: ActionParameters = actionParametersOf(ActionParameters.Key<Int>("index") to 0, ActionParameters.Key<String>("name") to "Caffè")
        QuickExpenseAction().onAction(context, id, tap); QuickExpenseAction().onAction(context, id, tap)
        assertEquals(1, OfflineStore(context).pending("me").size); assertEquals(98.8, FinanceWidgets.state(context)!!.cash!!.balance, 1e-9); assertEquals(48.8, FinanceWidgets.state(context)!!.available!!, 1e-9)
        UndoExpenseAction().onAction(context, id, tap)
        assertTrue(OfflineStore(context).pending("me").isEmpty()); assertEquals(100.0, FinanceWidgets.state(context)!!.cash!!.balance, 1e-9); assertNull(FinanceWidgets.undo(context))
        // Voce cambiata nel frattempo: non registra nulla.
        QuickExpenseAction().onAction(context, id, actionParametersOf(ActionParameters.Key<Int>("index") to 0, ActionParameters.Key<String>("name") to "Pizza"))
        assertTrue(OfflineStore(context).pending("me").isEmpty())
    }

    @Test fun percentagesAreNotCutByRounding() { assertEquals(57, percent(.57)); assertEquals(99, percent(.999)); assertEquals(100, percent(1.0)) }
}
