package com.minju.lantern.ui

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.minju.lantern.R
import com.minju.lantern.data.LightRepository
import com.minju.lantern.data.Settings
import com.minju.lantern.klap.Discovery
import com.minju.lantern.klap.KlapClient
import com.minju.lantern.klap.WifiAccess
import com.minju.lantern.widget.LightWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SetupActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var host: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)
        findViewById<View>(R.id.content).padForSystemBars()

        email = findViewById(R.id.email)
        password = findViewById(R.id.password)
        host = findViewById(R.id.host)
        status = findViewById(R.id.status)

        host.setText(Settings(this).host.orEmpty())

        findViewById<Button>(R.id.find).setOnClickListener { findBulb() }
        findViewById<Button>(R.id.save).setOnClickListener { saveAndTest() }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Every plausible spelling of the account, since a TP-Link username may be a phone
     * number and the device only accepts the exact string it was registered with.
     */
    private fun credentials(): List<ByteArray>? {
        val user = email.text.toString()
        val pass = password.text.toString()
        if (user.isBlank() || pass.isBlank()) {
            status.setText(R.string.setup_need_credentials)
            return null
        }
        val users = KlapClient.usernameCandidates(user)
        val passwords = KlapClient.passwordCandidates(pass)
        return users.flatMap { u -> passwords.map { p -> KlapClient.authHash(u, p) } }
    }

    private fun findBulb() {
        val hashes = credentials() ?: return
        val self = WifiAccess.localAddress(this)
        status.text = getString(R.string.setup_scanning, self ?: "?")
        setBusy(true)
        scope.launch {
            val result = Discovery.findBulb(this@SetupActivity, hashes)
            setBusy(false)
            when (result) {
                is Discovery.Result.Found -> {
                    host.setText(result.host)
                    save(result.host, result.authHash)
                }
                is Discovery.Result.NotFound ->
                    status.text = getString(R.string.setup_not_found, result.subnet, result.hostsSeen)
                Discovery.Result.NoWifi -> status.setText(R.string.setup_no_wifi)
            }
        }
    }

    private fun saveAndTest() {
        val hashes = credentials() ?: return
        val address = host.text.toString().trim()
        if (address.isEmpty()) {
            status.setText(R.string.setup_need_host)
            return
        }
        status.setText(R.string.setup_testing)
        setBusy(true)
        scope.launch {
            val app = applicationContext
            val match = Discovery.authenticate(address, hashes) { WifiAccess.network(app) }
            setBusy(false)
            if (match == null) {
                status.setText(R.string.setup_test_failed)
                return@launch
            }
            save(address, match)
        }
    }

    private suspend fun save(address: String, authHash: ByteArray) {
        Settings(this).apply {
            this.host = address
            this.authHash = authHash
        }
        LightRepository.invalidate()
        LightRepository.refresh(this)
        LightWidget.refreshAll(this)
        status.text = getString(R.string.setup_saved, address)
        // The password is not stored; only the derived hash is kept.
        password.setText("")
    }

    private fun setBusy(busy: Boolean) {
        findViewById<Button>(R.id.find).isEnabled = !busy
        findViewById<Button>(R.id.save).isEnabled = !busy
    }
}
