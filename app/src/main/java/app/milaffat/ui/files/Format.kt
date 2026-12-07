package app.milaffat.ui.files

import android.content.Context
import android.text.format.Formatter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Format {
    fun size(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

    fun date(millis: Long): String {
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = millis }
        val pattern = if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR)) "d MMM HH:mm" else "d MMM yyyy"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
    }

    fun fullDate(millis: Long): String =
        SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(Date(millis))
}
