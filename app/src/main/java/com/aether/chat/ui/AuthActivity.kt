package com.aether.chat.ui

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.aether.chat.R
import com.aether.chat.data.Cloud
import com.aether.chat.data.Social
import com.aether.chat.data.Store
import com.google.android.material.button.MaterialButton

/**
 * Sign in / sign up. If a Supabase project is configured the account lives on
 * the server (so friends on other phones can find you); otherwise the original
 * on-device accounts are used.
 */
class AuthActivity : AppCompatActivity() {

    private var loginMode = true
    private var busy = false

    private lateinit var modeTitle: TextView
    private lateinit var displayNameInput: EditText
    private lateinit var usernameInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var confirmInput: EditText
    private lateinit var submitBtn: MaterialButton
    private lateinit var toggleBtn: TextView
    private lateinit var serverLink: TextView
    private lateinit var modeLabel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Social.me(this) != null) {
            goMain()
            return
        }
        Store.reset()

        setContentView(R.layout.activity_auth)

        modeTitle = findViewById(R.id.modeTitle)
        displayNameInput = findViewById(R.id.displayNameInput)
        usernameInput = findViewById(R.id.usernameInput)
        passwordInput = findViewById(R.id.passwordInput)
        confirmInput = findViewById(R.id.confirmInput)
        submitBtn = findViewById(R.id.submitBtn)
        toggleBtn = findViewById(R.id.toggleBtn)
        serverLink = findViewById(R.id.serverLink)
        modeLabel = findViewById(R.id.modeLabel)

        submitBtn.setOnClickListener { submit() }
        toggleBtn.setOnClickListener {
            loginMode = !loginMode
            applyMode()
        }
        serverLink.setOnClickListener { showServerDialog() }

        // Tapping the mode line runs a real round-trip to the server.
        modeLabel.setOnClickListener {
            val label = modeLabel.text
            modeLabel.text = getString(R.string.testing_connection)
            Cloud.async({ Cloud.probe(this) }) { result ->
                toast(result.getOrElse { "Connection problem: ${it.message}" })
                modeLabel.text = label
            }
        }

        findViewById<TextView>(R.id.footerVersion)?.text =
            getString(R.string.auth_footer) + " · v" + versionName()

        applyMode()
    }

    private fun applyMode() {
        if (loginMode) {
            modeTitle.text = getString(R.string.auth_title_login)
            displayNameInput.visibility = View.GONE
            confirmInput.visibility = View.GONE
            submitBtn.setText(R.string.btn_login)
            toggleBtn.setText(R.string.toggle_to_signup)
        } else {
            modeTitle.text = getString(R.string.auth_title_signup)
            displayNameInput.visibility = View.VISIBLE
            confirmInput.visibility = View.VISIBLE
            submitBtn.setText(R.string.btn_signup)
            toggleBtn.setText(R.string.toggle_to_login)
        }
        displayNameInput.error = null
        confirmInput.error = null

        val cloud = Cloud.isConfigured(this)
        modeLabel.text = when {
            !cloud -> getString(R.string.mode_local)
            Cloud.isDefaultServer(this) -> getString(R.string.mode_cloud_default)
            else -> getString(R.string.mode_cloud, Cloud.baseUrl(this).removePrefix("https://"))
        }
        serverLink.text = if (cloud) {
            getString(R.string.server_change)
        } else {
            getString(R.string.server_connect)
        }
    }

    // ------------------------------------------------------------------ submit

    private fun submit() {
        if (busy) return
        val username = usernameInput.text.toString()
        val password = passwordInput.text.toString()

        if (username.isBlank() || password.isBlank()) {
            toast("Enter your username and password")
            return
        }

        if (loginMode) {
            if (Cloud.isConfigured(this)) {
                runCloud { Cloud.login(this, username, password) }
            } else {
                finishAuth(com.aether.chat.data.Auth.login(this, username, password), welcome = true)
            }
            return
        }

        val displayName = displayNameInput.text.toString()
        val confirm = confirmInput.text.toString()
        when {
            displayName.isBlank() -> return toast("Enter your display name")
            password != confirm -> return toast("Passwords don't match")
            password.length < 6 -> return toast("Password must be at least 6 characters")
        }

        if (Cloud.isConfigured(this)) {
            runCloud { Cloud.signup(this, displayName, username, password) }
        } else {
            finishAuth(
                com.aether.chat.data.Auth.signup(this, displayName, username, password),
                welcome = false
            )
        }
    }

    /** Runs a blocking cloud call off the main thread, with the button disabled. */
    private fun runCloud(call: () -> String?) {
        busy = true
        submitBtn.isEnabled = false
        submitBtn.text = getString(R.string.connecting)
        Cloud.async({ call() }) { result ->
            val error = result.getOrElse { it.message ?: "Could not reach the server" }
            busy = false
            submitBtn.isEnabled = true
            applyMode()
            if (error == null) {
                toast(if (loginMode) "Welcome back!" else "Account created — welcome to Aether!")
                goMain()
            } else {
                toast(error)
            }
        }
    }

    private fun finishAuth(error: String?, welcome: Boolean) {
        if (error == null) {
            toast(if (welcome) "Welcome back!" else "Account created — welcome to Aether!")
            goMain()
        } else {
            toast(error)
        }
    }

    // --------------------------------------------------------- server settings

    private fun showServerDialog() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val url = EditText(this).apply {
            hint = "https://xxxxxxxx.supabase.co"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(Cloud.baseUrl(this@AuthActivity))
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        val key = EditText(this).apply {
            hint = "anon public key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(Cloud.anonKey(this@AuthActivity))
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        val layout = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(context).apply {
                text = getString(R.string.server_dialog_help)
                textSize = 13f
                setPadding(0, 0, 0, pad / 2)
            })
            addView(url)
            addView(key)
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.server_settings)
            .setView(layout)
            .setPositiveButton(R.string.save) { _, _ ->
                val u = url.text.toString().trim()
                val k = key.text.toString().trim()
                if (!u.startsWith("http") || k.length < 20) {
                    toast("That does not look like a project URL and key")
                    return@setPositiveButton
                }
                Cloud.configure(this, u, k)
                applyMode()
                toast(getString(R.string.server_saved, Cloud.baseUrl(this)))
            }
            .setNeutralButton(R.string.server_clear) { _, _ ->
                Cloud.configure(this, "", "")
                applyMode()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------------ helper

    private fun goMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun versionName(): String = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }
}
