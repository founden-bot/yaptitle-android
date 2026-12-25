package cc.yapcam.yapclear

/** Where the app comes from, and its pages on the web. */
object Store {
    const val PAGE = "https://play.google.com/store/apps/details?id=" + BuildConfig.APPLICATION_ID
    const val IN_APP = "market://details?id=" + BuildConfig.APPLICATION_ID
    const val SUBSCRIPTIONS = "https://play.google.com/store/account/subscriptions?package=" + BuildConfig.APPLICATION_ID
    const val HELP = "https://yapcam.cc/support"
    const val PRIVACY = "https://yapcam.cc/legal/privacy#noise-remover-app"
    const val TERMS = "https://yapcam.cc/legal/terms"
}
