package gr.cuttingos.app

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

class PrivacyActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(TextView(this).apply {
            val p = (24 * resources.displayMetrics.density).toInt()
            setPadding(p, p * 3, p, p); textSize = 17f; setTextColor(0xFFE5E7EB.toInt())
            text = "Το CUTTING OS διαβάζει μόνο τα βήματα και τον ύπνο σου, για να τα γράφει στην ημέρα σου.\n\n" +
                "Τα νούμερα μένουν σε αυτό το κινητό. Δεν στέλνονται πουθενά και δεν αλλάζει τίποτα στο Health Connect.\n\n" +
                "Μπορείς να πάρεις πίσω την άδεια όποτε θέλεις, από το Health Connect."
        })
    }
}
