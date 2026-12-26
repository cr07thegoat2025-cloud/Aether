package com.aether.chat.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.aether.chat.R
import com.aether.chat.data.Auth
import com.aether.chat.data.Store
import com.google.android.material.button.MaterialButton

/** Login / sign-up entry point — the launcher activity. */
class AuthActivity : AppCompatActivity() {

    private var loginMode = true

    private lateinit var modeTitle: TextView
    private lateinit var displayNameInput: EditText
    private lateinit var usernameInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var confirmInput: EditText
    private lateinit var submitBtn: MaterialButton
    private lateinit var toggleBtn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Auth.currentUsername(this) != null) {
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

        submitBtn.setOnClickListener { submit() }
        toggleBtn.setOnClickListener {
            loginMode = !loginMode
            applyMode()
        }

        // Version on the sign-in screen: makes "which build am I testing?"
        // answerable without guesswork.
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
    }

    private fun submit() {
        val username = usernameInput.text.toString()
        val password = passwordInput.text.toString()

        val error = if (loginMode) {
            if (username.isBlank() || password.isBlank()) {
                "Enter your username and password"
            } else {
                Auth.login(this, username, password)
            }
        } else {
            val displayName = displayNameInput.text.toString()
            val confirm = confirmInput.text.toString()
            when {
                displayName.isBlank() -> "Enter your display name"
                username.isBlank() -> "Enter a username"
                password.isBlank() -> "Enter a password"
                password != confirm -> "Passwords don't match"
                else -> Auth.signup(this, displayName, username, password)
            }
        }

        if (error == null) {
            Toast.makeText(
                this,
                if (loginMode) "Welcome back!" else "Account created — welcome to Aether!",
                Toast.LENGTH_SHORT
            ).show()
            goMain()
        } else {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
        }
    }

    private fun goMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun versionName(): String = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }
}
