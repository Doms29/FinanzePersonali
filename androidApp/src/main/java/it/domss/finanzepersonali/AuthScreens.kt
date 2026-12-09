package it.domss.finanzepersonali

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun LoginScreen(email: String, onEmail: (String) -> Unit, password: String, onPassword: (String) -> Unit, signup: Boolean, onSignup: (Boolean) -> Unit, error: String, banner: String, busy: Boolean, onForgot: () -> Unit, submit: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink).imePadding().padding(horizontal = 26.dp), verticalArrangement = Arrangement.Center) {
        Text("FINANZE PERSONALI", color = Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(12.dp)); Text(if (signup) "Crea il tuo account" else "Bentornato.", fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp)); Text("Accedi per sincronizzare i tuoi conti in modo sicuro.", color = Muted)
        Spacer(Modifier.height(28.dp)); OutlinedTextField(email, onEmail, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        Spacer(Modifier.height(12.dp)); OutlinedTextField(password, onPassword, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        if (error.isNotBlank()) { Spacer(Modifier.height(12.dp)); Text(error, color = Color(0xFFFF7B82)) }
        if (banner.isNotBlank()) { Spacer(Modifier.height(12.dp)); Text(banner, color = Mint) }
        Spacer(Modifier.height(20.dp)); Button(onClick = submit, enabled = !busy && email.isNotBlank() && password.length >= 8, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = AccentForeground)) { if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = AccentForeground) else Text(if (signup) "Crea account" else "Accedi", fontWeight = FontWeight.Bold) }
        if (!signup) TextButton(onClick = onForgot, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Password dimenticata?", color = Muted) }
        TextButton(onClick = { onSignup(!signup) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(if (signup) "Ho già un account" else "Crea un account", color = Muted) }
    }
}

@Composable
internal fun LockScreen(message: String, onUnlock: () -> Unit, onUsePassword: () -> Unit) {
    // Mostra subito la richiesta biometrica all'apertura della schermata.
    LaunchedEffect(Unit) { onUnlock() }
    Column(Modifier.fillMaxSize().background(Ink).padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(84.dp).background(Mint.copy(alpha = .14f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Fingerprint, null, tint = Mint, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.height(22.dp)); Text("FINANZE PERSONALI", color = Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(10.dp)); Text("App bloccata", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp)); Text("Sblocca con l’impronta o il volto per vedere i tuoi dati.", color = Muted)
        if (message.isNotBlank()) { Spacer(Modifier.height(14.dp)); Text(message, color = Color(0xFFFF7B82)) }
        Spacer(Modifier.height(26.dp))
        Button(onClick = onUnlock, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = AccentForeground)) {
            Icon(Icons.Default.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text("Sblocca", fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = onUsePassword) { Text("Accedi con email e password", color = Muted) }
    }
}

/** Esporta backup JSON e movimenti CSV in una cartella scelta dall'utente (Download, Drive…). */
