package com.moon.tempemail

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.VideoListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    private val db = FirebaseFirestore.getInstance()
    private val http = OkHttpClient()
    private var uid: String = ""
    private var coins = 0L
    private var coinsPerAd = 1L
    private var emailPrice = 10L
    private var token = ""
    private val json = "application/json".toMediaType()
    private lateinit var startAppAd: StartAppAd

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        StartAppSDK.init(this, "211927130", false)
        StartAppAd.disableSplash()
        setContentView(R.layout.activity_main)
        startAppAd = StartAppAd(this)

        FirebaseAuth.getInstance().signInAnonymously().addOnSuccessListener {
            uid = it.user!!.uid
            listenUser(); listenConfig()
        }

        findViewById<Button>(R.id.watch).setOnClickListener { showRewarded() }
        findViewById<Button>(R.id.buy).setOnClickListener { buyEmail() }
        findViewById<Button>(R.id.refresh).setOnClickListener { loadInbox() }
    }

    private fun listenUser() {
        db.collection("users").document(uid).addSnapshotListener { s, _ ->
            coins = s?.getLong("coins") ?: 0L
            findViewById<TextView>(R.id.coins).text = "🪙 Coins: $coins"
        }
    }

    private fun listenConfig() {
        db.collection("config").document("app").addSnapshotListener { s, _ ->
            coinsPerAd = s?.getLong("coinsPerAd") ?: 1L
            emailPrice = s?.getLong("emailPrice") ?: 10L
            findViewById<TextView>(R.id.notice).text = s?.getString("notice") ?: ""
            findViewById<Button>(R.id.watch).text = "Watch ad - earn $coinsPerAd coins"
            findViewById<Button>(R.id.buy).text = "Buy email ($emailPrice coins)"
            val box = findViewById<LinearLayout>(R.id.social)
            box.removeAllViews()
            (s?.get("social") as? Map<*, *>)?.forEach { (n, u) ->
                val btn = Button(this)
                btn.text = n.toString()
                btn.setOnClickListener {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u.toString())))
                }
                box.addView(btn)
            }
        }
    }

    private fun showRewarded() {
        if (uid.isEmpty()) return
        startAppAd.setVideoListener(object : VideoListener {
            override fun onVideoCompleted() {
                db.collection("users").document(uid)
                    .set(mapOf("coins" to FieldValue.increment(coinsPerAd)), SetOptions.merge())
            }
        })
        startAppAd.loadAd(StartAppAd.AdMode.REWARDED_VIDEO, object : AdEventListener {
            override fun onReceiveAd(ad: Ad) { startAppAd.showAd() }
            override fun onFailedToReceiveAd(ad: Ad?) { toast("No ad available, try later") }
        })
    }

    private fun buyEmail() {
        if (coins < emailPrice) { toast("Not enough coins"); return }
        thread {
            try {
                val domains = JSONObject(http.newCall(Request.Builder()
                    .url("https://api.mail.tm/domains").build()).execute().body!!.string())
                val domain = domains.getJSONArray("hydra:member").getJSONObject(0).getString("domain")
                val addr = "moon" + System.currentTimeMillis().toString(36) + "@" + domain
                val payload = JSONObject().put("address", addr).put("password", "Temp12345!").toString()
                http.newCall(Request.Builder().url("https://api.mail.tm/accounts")
                    .post(payload.toRequestBody(json)).build()).execute().close()
                val t = JSONObject(http.newCall(Request.Builder().url("https://api.mail.tm/token")
                    .post(payload.toRequestBody(json)).build()).execute().body!!.string())
                token = t.getString("token")
                db.collection("users").document(uid).update("coins", FieldValue.increment(-emailPrice))
                runOnUiThread { findViewById<TextView>(R.id.address).text = addr }
            } catch (e: Exception) { toast("Failed: " + e.message) }
        }
    }

    private fun loadInbox() {
        if (token.isEmpty()) { toast("Buy an email first"); return }
        thread {
            try {
                val r = http.newCall(Request.Builder().url("https://api.mail.tm/messages")
                    .header("Authorization", "Bearer $token").build()).execute().body!!.string()
                val arr = JSONObject(r).getJSONArray("hydra:member")
                val sb = StringBuilder()
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    sb.append(m.getJSONObject("from").getString("address"))
                        .append(" - ").append(m.getString("subject")).append("\n")
                }
                runOnUiThread {
                    findViewById<TextView>(R.id.inbox).text = if (sb.isEmpty()) "No mail yet" else sb.toString()
                }
            } catch (e: Exception) { toast("Failed: " + e.message) }
        }
    }

    private fun toast(s: String) {
        runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }
    }
}
