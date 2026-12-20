package dev.homedroid

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.text.DateFormat

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Gemini AI assistant (Firebase AI Logic + App Check) paired with Google-authenticated
 * cloud sync for server notes and saved AI conversations (Firestore named database).
 */
class CloudAiActivity : MobileActivity() {

    companion object {
        private const val TAG = "CloudAiActivity"
        private const val AUTH_TAG = "Auth"

        fun open(context: Context) {
            context.startActivity(Intent(context, CloudAiActivity::class.java))
        }
    }

    private val p get() = design.p
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gemini by lazy { GeminiAiClient() }
    private val repo by lazy { FirebaseCloudRepository(this) }
    private val credentialManager by lazy { CredentialManager.create(this) }

    private var authListener: FirebaseAuth.AuthStateListener? = null
    private var observedUid: String? = null
    private var notesJob: Job? = null
    private var historyJob: Job? = null
    private var aiJob: Job? = null

    private var lastPrompt: String = ""
    private var lastResponse: String = ""
    private var lastModel: String = ""
    private var isSigningIn = false

    // Gemini views
    private lateinit var promptField: MobileUi.Field
    private lateinit var askButton: UiButton
    private lateinit var saveAiButton: UiButton
    private lateinit var modelPill: MobileUi.Pill
    private lateinit var responseCard: LinearLayout
    private lateinit var responseText: TextView
    private lateinit var aiErrorBanner: MobileUi.Banner

    // Auth & Cloud views
    private lateinit var authCard: LinearLayout
    private lateinit var authStatusPill: MobileUi.Pill
    private lateinit var authBodyText: TextView
    private lateinit var signInButton: UiButton
    private lateinit var signOutButton: UiButton
    private lateinit var cloudSection: LinearLayout
    private lateinit var notesContainer: LinearLayout
    private lateinit var historyContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Configure App Check before any Firebase operation or UI setup.
        configureAppCheck(this, intent)

        val page = design.page(
            selected = null,
            title = getString(R.string.label_cloud_ai),
            subtitle = getString(R.string.cloud_ai_subtitle),
            back = true,
            maxWidth = 820,
        )

        page.addView(buildGeminiSection())
        page.addView(buildCloudSection())

        if (savedInstanceState == null) design.enter(page)

        if (com.google.firebase.FirebaseApp.getApps(this).isEmpty()) {
            updateAuthState(null, null)
            return
        }

        val listener = FirebaseAuth.AuthStateListener { auth ->
            val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            if (uid != observedUid) {
                updateAuthState(auth.currentUser?.email, uid)
            }
        }
        authListener = listener
        Firebase.auth.addAuthStateListener(listener)

        val currentUser = Firebase.auth.currentUser
        updateAuthState(currentUser?.email, currentUser?.uid?.takeIf { it.isNotBlank() })
        if (currentUser == null) {
            attemptAutoSignIn()
        }
    }

    override fun onDestroy() {
        authListener?.let { runCatching { Firebase.auth.removeAuthStateListener(it) } }
        authListener = null
        notesJob?.cancel()
        historyJob?.cancel()
        aiJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    // --- UI builders ---------------------------------------------------------------------------

    private fun buildGeminiSection(): LinearLayout {
        val wrap = design.column()
        wrap.addView(design.header(getString(R.string.cloud_ai_gemini_title), getString(R.string.cloud_ai_gemini_subtitle)))

        val card = design.card(CardKind.Elevated, padding = Space.MD)
        design.depthPress(card, scale = 0.995f, tiltDeg = 1.0f)

        val head = design.row()
        head.addView(design.iconBadge(Icon.Sparkle, p.primaryContainer, p.onPrimaryContainer, sizeDp = 36, radius = Shape.MD),
            design.lp(design.dp(36), design.dp(36), end = Space.SM))
        head.addView(design.text(getString(R.string.cloud_ai_assistant_label), TypeStyle.TitleMedium), design.lp(0, -2, 1f))
        modelPill = design.pill(GeminiAiClient.PRIMARY_MODEL, Tone.Primary)
        head.addView(modelPill.view, design.lp(-2, -2))
        card.addView(head)

        promptField = design.field(
            parent = card,
            label = getString(R.string.cloud_ai_prompt_label),
            value = "",
            multiline = true,
            hint = getString(R.string.cloud_ai_prompt_hint),
        )
        promptField.edit.minLines = 3

        val chips = FlowLayout(this, design.dp(Space.SM), design.dp(Space.XS))
        listOf(
            R.string.cloud_ai_chip_cms,
            R.string.cloud_ai_chip_caddy,
            R.string.cloud_ai_chip_discourse,
        ).forEach { resId ->
            val text = getString(resId)
            chips.addView(design.button(text, ButtonKind.Tonal, compact = true) {
                promptField.edit.setText(text)
                promptField.edit.setSelection(text.length)
            })
        }
        card.addView(chips, design.lp(top = Space.SM))

        val actions = FlowLayout(this, design.dp(Space.SM), design.dp(Space.XS))
        askButton = design.button(getString(R.string.cloud_ai_ask), ButtonKind.Filled, Icon.Sparkle) {
            submitPrompt()
        }
        saveAiButton = design.button(getString(R.string.cloud_ai_save_history), ButtonKind.Outlined, Icon.Bookmark) {
            saveLastAiResponse()
        }.apply { isEnabled = false }
        actions.addView(askButton)
        actions.addView(saveAiButton)
        card.addView(actions, design.lp(top = Space.MD))

        aiErrorBanner = design.banner(Tone.Error, Icon.Alert, getString(R.string.cloud_ai_error_title), "")
        aiErrorBanner.view.visibility = View.GONE
        card.addView(aiErrorBanner.view)

        responseCard = design.card(CardKind.Filled, color = p.surfaceHighest, padding = Space.MD, radius = Shape.MD).apply {
            visibility = View.GONE
        }
        val respHead = design.row()
        respHead.addView(design.text(getString(R.string.cloud_ai_response_label), TypeStyle.LabelLarge, p.onSurfaceVariant),
            design.lp(0, -2, 1f))
        respHead.addView(design.button(getString(R.string.common_copy), ButtonKind.Text, Icon.Copy, compact = true) {
            if (lastResponse.isNotBlank()) design.copy(getString(R.string.cloud_ai_response_label), lastResponse)
        })
        responseCard.addView(respHead)
        responseText = design.text("", TypeStyle.BodyMedium, p.onSurface).apply {
            setTextIsSelectable(true)
        }
        responseCard.addView(responseText, design.lp(top = Space.XS))
        card.addView(responseCard, design.lp(top = Space.MD))

        wrap.addView(card, design.lp())
        return wrap
    }

    private fun buildCloudSection(): LinearLayout {
        val wrap = design.column()
        wrap.addView(design.header(getString(R.string.cloud_ai_sync_title), getString(R.string.cloud_ai_sync_subtitle)))

        authCard = design.card(CardKind.Elevated, padding = Space.MD)
        val authHead = design.row()
        authHead.addView(design.iconBadge(Icon.Cloud, p.secondaryContainer, p.onSecondaryContainer, sizeDp = 36, radius = Shape.MD),
            design.lp(design.dp(36), design.dp(36), end = Space.SM))
        authHead.addView(design.text(getString(R.string.cloud_ai_account_label), TypeStyle.TitleMedium), design.lp(0, -2, 1f))
        authStatusPill = design.pill(getString(R.string.cloud_ai_signed_out), Tone.Neutral)
        authHead.addView(authStatusPill.view, design.lp(-2, -2))
        authCard.addView(authHead)

        authBodyText = design.text(getString(R.string.cloud_ai_signin_prompt), TypeStyle.BodyMedium, p.onSurfaceVariant)
        authCard.addView(authBodyText, design.lp(top = Space.SM))

        val authActions = FlowLayout(this, design.dp(Space.SM), design.dp(Space.XS))
        signInButton = design.button(getString(R.string.cloud_ai_sign_in_google), ButtonKind.Filled, Icon.Lock) {
            onGoogleSignInClicked()
        }
        signOutButton = design.button(getString(R.string.cloud_ai_sign_out), ButtonKind.Outlined, Icon.Power) {
            performSignOut()
        }.apply { visibility = View.GONE }
        authActions.addView(signInButton)
        authActions.addView(signOutButton)
        authCard.addView(authActions, design.lp(top = Space.MD))
        wrap.addView(authCard, design.lp())

        cloudSection = design.column().apply { visibility = View.GONE }

        val notesHead = design.row().apply { gravity = Gravity.CENTER_VERTICAL }
        notesHead.addView(design.header(getString(R.string.cloud_ai_notes_title)), design.lp(0, -2, 1f))
        notesHead.addView(design.button(getString(R.string.cloud_ai_add_note), ButtonKind.Tonal, Icon.Plus, compact = true) {
            showNoteSheet(null)
        }, design.lp(-2, -2, top = Space.SM))
        cloudSection.addView(notesHead)
        notesContainer = design.column()
        cloudSection.addView(notesContainer)

        cloudSection.addView(design.header(getString(R.string.cloud_ai_history_title)))
        historyContainer = design.column()
        cloudSection.addView(historyContainer)

        wrap.addView(cloudSection)
        return wrap
    }

    // --- Gemini AI Logic -----------------------------------------------------------------------

    private fun submitPrompt() {
        val prompt = promptField.edit.text?.toString().orEmpty().trim()
        if (prompt.isEmpty()) {
            design.snackbar(getString(R.string.cloud_ai_prompt_required))
            return
        }
        aiJob?.cancel()
        aiErrorBanner.view.visibility = View.GONE
        askButton.isEnabled = false
        askButton.setTextIfChanged(getString(R.string.cloud_ai_thinking))
        saveAiButton.isEnabled = false
        responseCard.visibility = View.VISIBLE
        responseText.text = getString(R.string.cloud_ai_waiting)
        lastPrompt = prompt
        lastResponse = ""
        lastModel = ""

        aiJob = scope.launch {
            try {
                gemini.streamPrompt(prompt)
                    .catch { error ->
                        if (error is CancellationException && error !is TimeoutCancellationException) throw error
                        throw error
                    }
                    .collect { event ->
                        when (event) {
                            is GeminiStreamEvent.Loading -> {
                                modelPill.set(GeminiAiClient.PRIMARY_MODEL, Tone.Primary)
                            }
                            is GeminiStreamEvent.Streaming -> {
                                modelPill.set(event.model, Tone.Primary)
                                responseText.text = event.text
                                lastResponse = event.text
                                lastModel = event.model
                            }
                            is GeminiStreamEvent.Success -> {
                                modelPill.set(event.model, Tone.Success)
                                responseText.text = event.text
                                lastResponse = event.text
                                lastModel = event.model
                                saveAiButton.isEnabled = !observedUid.isNullOrBlank()
                            }
                        }
                    }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini request timed out", e)
                showAiError(getString(R.string.cloud_ai_timeout))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini AI request failed", e)
                showAiError(e.localizedMessage ?: getString(R.string.common_something_wrong))
            } finally {
                askButton.isEnabled = true
                askButton.setTextIfChanged(getString(R.string.cloud_ai_ask))
            }
        }
    }

    private fun showAiError(message: String) {
        modelPill.set(getString(R.string.cloud_ai_error_title), Tone.Error)
        aiErrorBanner.view.visibility = View.VISIBLE
        aiErrorBanner.body?.setTextIfChanged(message)
        if (lastResponse.isBlank()) responseCard.visibility = View.GONE
    }

    private fun saveLastAiResponse() {
        val uid = observedUid
        if (uid.isNullOrBlank()) {
            design.snackbar(getString(R.string.cloud_ai_signin_required))
            return
        }
        if (lastPrompt.isBlank() || lastResponse.isBlank()) return
        saveAiButton.isEnabled = false
        scope.launch {
            val result = repo.addAiEntry(lastPrompt, lastResponse, lastModel.ifBlank { GeminiAiClient.PRIMARY_MODEL })
            result.onSuccess {
                design.snackbar(getString(R.string.cloud_ai_saved_history))
            }.onFailure { err ->
                saveAiButton.isEnabled = true
                design.snackbar(err.localizedMessage ?: getString(R.string.common_something_wrong), long = true)
            }
        }
    }

    // --- Jetpack Credential Manager Google Sign-In ---------------------------------------------

    private fun webClientId(): String? {
        val id = resources.getIdentifier("default_web_client_id", "string", packageName)
        if (id == 0) return null
        return runCatching { getString(id) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun attemptAutoSignIn() {
        if (com.google.firebase.FirebaseApp.getApps(this).isEmpty()) return
        if (Firebase.auth.currentUser != null) return
        val activity = this.findActivity() ?: return
        val clientId = webClientId() ?: return
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Silent auto sign-in stays quiet; user can tap Sign in with Google.
            }
        }
    }

    private fun onGoogleSignInClicked() {
        if (isSigningIn) return
        val activity = this.findActivity() ?: run {
            design.snackbar(getString(R.string.common_something_wrong))
            return
        }
        val clientId = webClientId() ?: run {
            design.snackbar(getString(R.string.cloud_ai_signin_config_missing), long = true)
            return
        }
        if (com.google.firebase.FirebaseApp.getApps(this).isEmpty()) {
            design.snackbar(getString(R.string.cloud_ai_signin_config_missing), long = true)
            return
        }
        isSigningIn = true
        signInButton.isEnabled = false
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()
        scope.launch {
            try {
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    design.snackbar(getString(R.string.cloud_ai_signed_in_ok))
                } else {
                    design.snackbar(getString(R.string.common_something_wrong), long = true)
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w(AUTH_TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AUTH_TAG, "Google Sign-In failed", e)
                design.snackbar(e.localizedMessage ?: getString(R.string.cloud_ai_signin_failed), long = true)
            } finally {
                isSigningIn = false
                signInButton.isEnabled = true
            }
        }
    }

    private fun performSignOut() {
        notesJob?.cancel()
        historyJob?.cancel()
        notesJob = null
        historyJob = null
        scope.launch {
            withContext(NonCancellable) {
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
                } finally {
                    Firebase.auth.signOut()
                }
            }
        }
    }

    // --- Auth-gated Firestore observation ------------------------------------------------------

    private fun updateAuthState(email: String?, uid: String?) {
        observedUid = uid
        notesJob?.cancel()
        historyJob?.cancel()
        notesJob = null
        historyJob = null

        if (uid.isNullOrBlank()) {
            authStatusPill.set(getString(R.string.cloud_ai_signed_out), Tone.Neutral)
            authBodyText.text = getString(R.string.cloud_ai_signin_prompt)
            signInButton.visibility = View.VISIBLE
            signOutButton.visibility = View.GONE
            cloudSection.visibility = View.GONE
            saveAiButton.isEnabled = false
            notesContainer.removeAllViews()
            historyContainer.removeAllViews()
            return
        }

        authStatusPill.set(getString(R.string.cloud_ai_signed_in), Tone.Success)
        authBodyText.text = email ?: uid
        signInButton.visibility = View.GONE
        signOutButton.visibility = View.VISIBLE
        cloudSection.visibility = View.VISIBLE
        saveAiButton.isEnabled = lastResponse.isNotBlank()

        startObservers(uid)
    }

    private fun startObservers(uid: String) {
        notesJob = scope.launch {
            repo.observeNotes(uid)
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val root = fsError ?: error
                    renderErrorState(notesContainer, root.localizedMessage ?: getString(R.string.common_something_wrong))
                }
                .collect { notes ->
                    renderNotes(notes)
                }
        }
        historyJob = scope.launch {
            repo.observeAiHistory(uid)
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val root = fsError ?: error
                    renderErrorState(historyContainer, root.localizedMessage ?: getString(R.string.common_something_wrong))
                }
                .collect { entries ->
                    renderHistory(entries)
                }
        }
    }

    private fun renderErrorState(target: LinearLayout, message: String) {
        target.removeAllViews()
        target.addView(design.banner(Tone.Error, Icon.Alert, getString(R.string.cloud_ai_sync_error), message).view)
    }

    private fun renderNotes(notes: List<ServerNote>) {
        notesContainer.removeAllViews()
        if (notes.isEmpty()) {
            notesContainer.addView(
                design.state(Icon.Edit, getString(R.string.cloud_ai_no_notes), getString(R.string.cloud_ai_no_notes_body)),
                design.lp()
            )
            return
        }
        val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        notes.forEach { note ->
            val card = design.card(CardKind.Elevated, padding = Space.MD)
            design.depthPress(card, scale = 0.99f, tiltDeg = 1.5f)
            val top = design.row()
            top.addView(design.iconBadge(Icon.Edit, p.primaryContainer, p.onPrimaryContainer, sizeDp = 32, radius = Shape.SM),
                design.lp(design.dp(32), design.dp(32), end = Space.SM))
            val words = design.column()
            words.addView(design.text(note.title, TypeStyle.TitleSmall))
            note.updatedAt?.toDate()?.let {
                words.addView(design.text(fmt.format(it), TypeStyle.BodySmall, p.onSurfaceVariant))
            }
            top.addView(words, design.lp(0, -2, 1f))
            card.addView(top)

            if (note.body.isNotBlank()) {
                card.addView(design.text(note.body, TypeStyle.BodyMedium, p.onSurfaceVariant), design.lp(top = Space.SM))
            }
            val actions = FlowLayout(this, design.dp(Space.SM), 0)
            actions.addView(design.button(getString(R.string.cloud_ai_edit), ButtonKind.Text, Icon.Edit, compact = true) {
                showNoteSheet(note)
            })
            actions.addView(design.button(getString(R.string.cloud_ai_delete), ButtonKind.DangerText, Icon.Trash, compact = true) {
                deleteNoteConfirm(note)
            })
            card.addView(actions, design.lp(top = Space.XS))
            notesContainer.addView(card, design.lp(top = Space.SM))
        }
    }

    private fun renderHistory(entries: List<AiHistoryEntry>) {
        historyContainer.removeAllViews()
        if (entries.isEmpty()) {
            historyContainer.addView(
                design.state(Icon.Chat, getString(R.string.cloud_ai_no_history), getString(R.string.cloud_ai_no_history_body)),
                design.lp()
            )
            return
        }
        val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        entries.forEach { entry ->
            val card = design.card(CardKind.Filled, padding = Space.MD)
            val head = design.row()
            head.addView(design.text(entry.prompt, TypeStyle.TitleSmall).apply {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, design.lp(0, -2, 1f, end = Space.SM))
            head.addView(design.pill(entry.model, Tone.Primary).view, design.lp(-2, -2))
            card.addView(head)
            card.addView(design.text(entry.response, TypeStyle.BodySmall, p.onSurfaceVariant).apply {
                maxLines = 4; ellipsize = TextUtils.TruncateAt.END
            }, design.lp(top = Space.XS))
            val foot = design.row()
            val stamp = entry.createdAt?.toDate()?.let { fmt.format(it) }.orEmpty()
            foot.addView(design.text(stamp, TypeStyle.BodySmall, p.onSurfaceVariant).apply {
                typeface = Typeface.MONOSPACE
            }, design.lp(0, -2, 1f))
            foot.addView(design.button(getString(R.string.common_copy), ButtonKind.Text, Icon.Copy, compact = true) {
                design.copy(getString(R.string.cloud_ai_response_label), entry.response)
            })
            foot.addView(design.button(getString(R.string.cloud_ai_delete), ButtonKind.DangerText, Icon.Trash, compact = true) {
                scope.launch {
                    repo.deleteAiEntry(entry.id).onFailure { err ->
                        design.snackbar(err.localizedMessage ?: getString(R.string.common_something_wrong))
                    }
                }
            })
            card.addView(foot, design.lp(top = Space.XS))
            historyContainer.addView(card, design.lp(top = Space.SM))
        }
    }

    private fun showNoteSheet(existing: ServerNote?) {
        val sheet = design.sheet(
            title = getString(if (existing == null) R.string.cloud_ai_add_note else R.string.cloud_ai_edit_note),
            subtitle = getString(R.string.cloud_ai_note_sheet_subtitle),
        )
        val titleField = design.field(sheet.body, getString(R.string.cloud_ai_note_title_label), existing?.title.orEmpty())
        val bodyField = design.field(sheet.body, getString(R.string.cloud_ai_note_body_label), existing?.body.orEmpty(), multiline = true)
        sheet.actions(getString(R.string.common_save), ButtonKind.Filled, getString(R.string.common_cancel)) {
            val title = titleField.edit.text?.toString().orEmpty().trim()
            val body = bodyField.edit.text?.toString().orEmpty().trim()
            if (title.isEmpty() || title.length > FirebaseCloudRepository.MAX_TITLE_LEN) {
                design.snackbar(getString(R.string.cloud_ai_note_title_error))
                false
            } else if (body.length > FirebaseCloudRepository.MAX_BODY_LEN) {
                design.snackbar(getString(R.string.cloud_ai_note_body_error))
                false
            } else {
                scope.launch {
                    val result = if (existing == null) {
                        repo.addNote(title, body)
                    } else {
                        repo.updateNote(existing.id, title, body)
                    }
                    result.onSuccess {
                        design.snackbar(getString(R.string.common_saved))
                    }.onFailure { err ->
                        design.snackbar(err.localizedMessage ?: getString(R.string.common_something_wrong), long = true)
                    }
                }
                true
            }
        }
        sheet.show()
    }

    private fun deleteNoteConfirm(note: ServerNote) {
        design.confirm(
            title = getString(R.string.cloud_ai_delete_note_title),
            message = note.title,
            confirmLabel = getString(R.string.cloud_ai_delete),
            destructive = true,
        ) {
            scope.launch {
                repo.deleteNote(note.id).onFailure { err ->
                    design.snackbar(err.localizedMessage ?: getString(R.string.common_something_wrong), long = true)
                }
            }
        }
    }
}
