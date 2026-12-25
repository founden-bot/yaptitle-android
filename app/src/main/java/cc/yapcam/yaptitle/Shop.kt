package cc.yapcam.yaptitle

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Yaptitle Pro, bought through Google Play: by the month, by the year, or with one payment for good. */
abstract class Shop(context: Context) {
    enum class News { BOUGHT, PENDING, FAILED, NOTHING_FOUND }
    enum class Period { YEAR, MONTH, ONCE }
    /** @param trialDays the free days the store offers this person on it, 0 when none.
     *  @param ticket what the store itself wants back to sell it. */
    class Plan(val period: Period, val price: String, val micros: Long, val currency: String, val trialDays: Int, val ticket: Any? = null)

    protected val library = Library.of(context)
    /** In the order they are shown; empty while the store has not answered. */
    var plans by mutableStateOf<List<Plan>>(emptyList())
    var unreachable by mutableStateOf(false)
        protected set
    var news by mutableStateOf<News?>(null)

    /** Reads the prices and what this person owns. Safe to call each time the app opens. */
    abstract fun open()
    /** @param ask the person asked for it ("Restore purchases"), so an empty answer is said. */
    abstract fun owned(ask: Boolean)
    abstract fun buy(activity: Activity, plan: Plan)

    companion object {
        @Volatile private var one: Shop? = null
        fun of(context: Context): Shop = one ?: synchronized(this) { one ?: StoreShop(context.applicationContext).also { one = it } }
    }
}
