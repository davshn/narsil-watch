package tech.davshn.narsilwatch.presentation

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import tech.davshn.narsilwatch.data.StatusRepository
import tech.davshn.narsilwatch.sync.Refresh

// Setup from the PC, without typing on the watch:
// adb shell am start -n tech.davshn.narsilwatch/.presentation.SetupActivity --es topic narsil-... --es key ...
// The manifest asks its caller for DUMP, which adb's shell holds and the
// other apps on the watch cannot get.
class SetupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.getStringExtra("topic")?.let { topic ->
            val repo = StatusRepository(this)
            repo.topic = topic
            intent.getStringExtra("key")?.let { repo.key = it }
            Refresh.now(this)
        }
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
