package cc.yapcam.yapshrink

import android.app.Activity
import com.google.android.play.core.review.ReviewManagerFactory

object Rating {
    fun ask(activity: Activity) {
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { task ->
            if (task.isSuccessful) manager.launchReviewFlow(activity, task.result)
        }
    }
}
