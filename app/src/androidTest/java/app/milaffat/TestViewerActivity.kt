package app.milaffat

import android.app.Activity
import android.os.Bundle

/** Testets "andra app" som kan öppna textfiler. Testet fångar starten, så den här koden körs normalt inte. */
class TestViewerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}
