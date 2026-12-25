package cc.yapcam.yapsteady

import android.app.Activity
import com.google.android.play.core.review.ReviewManagerFactory

object Rating {
    fun ask(activity: Activity) {
        val reviews = ReviewManagerFactory.create(activity)
        reviews.requestReviewFlow().addOnCompleteListener {
            if (it.isSuccessful && !activity.isFinishing) reviews.launchReviewFlow(activity, it.result)
        }
    }
}
