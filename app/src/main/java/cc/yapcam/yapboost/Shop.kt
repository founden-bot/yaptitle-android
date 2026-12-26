package cc.yapcam.yapboost

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.play.core.review.ReviewManagerFactory

object Store {
    const val PAGE = "https://play.google.com/store/apps/details?id=" + BuildConfig.APPLICATION_ID
    const val IN_APP = "market://details?id=" + BuildConfig.APPLICATION_ID
    const val SUBSCRIPTIONS = "https://play.google.com/store/account/subscriptions?package=" + BuildConfig.APPLICATION_ID
    const val HELP = "https://yapcam.cc/support"
    const val PRIVACY = "https://yapcam.cc/legal/privacy#boost-video-volume-app"
    const val TERMS = "https://yapcam.cc/legal/terms"
}

object Rating {
    fun ask(activity: Activity) {
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { task ->
            if (task.isSuccessful) manager.launchReviewFlow(activity, task.result)
        }
    }
}

/** Yapboost Pro, bought through Google Play: by the year, by the month, or once for good. */
abstract class Shop(context: Context) {
    enum class News { BOUGHT, PENDING, FAILED, NOTHING_FOUND }
    enum class Period { YEAR, MONTH, ONCE }
    class Plan(val period: Period, val price: String, val micros: Long, val currency: String, val trialDays: Int, val ticket: Any? = null)

    protected val library = Library.of(context)
    var plans by mutableStateOf<List<Plan>>(emptyList())
    var unreachable by mutableStateOf(false)
        protected set
    var news by mutableStateOf<News?>(null)

    abstract fun open()
    abstract fun owned(ask: Boolean)
    abstract fun buy(activity: Activity, plan: Plan)

    companion object {
        @Volatile private var one: Shop? = null
        fun of(context: Context): Shop = one ?: synchronized(this) { one ?: StoreShop(context.applicationContext).also { one = it } }
        fun installForTest(shop: Shop) { one = shop }
    }
}
