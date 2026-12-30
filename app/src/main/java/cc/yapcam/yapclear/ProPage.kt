package cc.yapcam.yapclear

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** Yapclear Pro plans: Yearly (with 7-day free trial), Monthly, and Lifetime. */
@Composable
fun ProPage(activity: MainActivity, why: MainActivity.Why) {
    val library = Library.of(activity)
    val shop = Shop.of(activity)
    val pro = stringResource(R.string.pro_name)
    val plans = shop.plans
    var chosen by remember { mutableStateOf(Shop.Period.YEAR) }
    val plan = plans.firstOrNull { it.period == chosen } ?: plans.firstOrNull()
    val had = remember { library.pro }
    var reviewTaps by remember { mutableIntStateOf(0) }
    var reviewDialog by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shop.news = null; shop.open() }
    LaunchedEffect(library.pro) { if (library.pro && !had) { delay(1200); activity.closePro() } }

    val what: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_wave), null, Modifier.size(56.dp), tint = Accent)
            Text(
                stringResource(R.string.pro_title),
                Modifier.testTag("pro-headline").clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (!library.pro) {
                        reviewTaps++
                        if (reviewTaps >= 5) { reviewTaps = 0; reviewDialog = true }
                    }
                },
                fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
            Text(
                when {
                    library.pro -> stringResource(R.string.pro_on, pro)
                    why == MainActivity.Why.LIMIT -> stringResource(R.string.week_used, pro)
                    else -> stringResource(R.string.free_note, pro)
                },
                color = Quiet,
                textAlign = TextAlign.Center,
            )
            if (library.pro) Text(stringResource(R.string.thanks, stringResource(R.string.app_name)), textAlign = TextAlign.Center)
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).padding(16.dp), Arrangement.spacedBy(14.dp)) {
            Point(R.drawable.ic_infinity, stringResource(R.string.f1), stringResource(R.string.f1_note))
            Point(R.drawable.ic_adjust, stringResource(R.string.f2), stringResource(R.string.f2_note))
            Point(R.drawable.ic_movie, stringResource(R.string.f4), stringResource(R.string.f4_note))
            Point(R.drawable.ic_lock, stringResource(R.string.f3), stringResource(R.string.f3_note))
        }
    }

    val offers: @Composable ColumnScope.() -> Unit = {
        if (plans.isEmpty()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Card).padding(16.dp), Arrangement.spacedBy(10.dp)) {
            if (shop.unreachable) {
                Text(stringResource(R.string.unreachable), color = Quiet)
                WideButton(stringResource(R.string.try_again), filled = false) { shop.open() }
            } else {
                repeat(3) { Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF222D38))) }
            }
        }
        for (p in plans) PlanCard(p, p == plan) { chosen = p.period }
        if (plan != null && plan.trialDays > 0) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Point(R.drawable.ic_wave, stringResource(R.string.today), stringResource(R.string.today_note))
            Point(R.drawable.ic_calendar, stringResource(R.string.in_time, lengthOf(plan.trialDays)), stringResource(R.string.trial_then, per(plan)))
        }
    }

    val small: @Composable ColumnScope.() -> Unit = {
        Text(stringResource(R.string.renews), color = Quiet, fontSize = 13.sp, lineHeight = 18.sp)
        Links(activity, shop)
    }

    val buttons: @Composable ColumnScope.() -> Unit = {
        if (library.pro) {
            WideButton(stringResource(R.string.done), Modifier.fillMaxWidth().testTag("pro-done")) { activity.closePro() }
            WideButton(stringResource(R.string.manage), Modifier.fillMaxWidth(), filled = false) { activity.web(Store.SUBSCRIPTIONS) }
        } else {
            shop.news?.let {
                Text(
                    when (it) {
                        Shop.News.BOUGHT -> stringResource(R.string.pro_on, pro)
                        Shop.News.PENDING -> stringResource(R.string.pending, pro)
                        Shop.News.FAILED -> stringResource(R.string.unreachable)
                        Shop.News.NOTHING_FOUND -> stringResource(R.string.nothing_found, pro)
                    },
                    Modifier.fillMaxWidth().testTag("news"),
                    color = Quiet,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Center,
                )
            }
            WideButton(
                when {
                    plan == null -> stringResource(R.string.go_on)
                    plan.trialDays > 0 -> stringResource(R.string.start_trial)
                    plan.period == Shop.Period.ONCE -> stringResource(R.string.buy_for, plan.price)
                    else -> stringResource(R.string.subscribe_for, per(plan))
                },
                Modifier.fillMaxWidth().testTag("buy"),
                enabled = plan != null,
            ) { plan?.let { shop.buy(activity, it) } }
            if (plan != null && plan.trialDays > 0) {
                Text(stringResource(R.string.free_then, lengthOf(plan.trialDays), per(plan)), Modifier.fillMaxWidth(), color = Quiet, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
            }
        }
    }

    val close: @Composable () -> Unit = { RoundIcon(R.drawable.ic_close, stringResource(R.string.close), Modifier.testTag("pro-close")) { activity.closePro() } }

    if (LocalConfiguration.current.run { screenWidthDp > screenHeightDp }) {
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp)) {
            close()
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(16.dp)) {
                what(); if (!library.pro) small()
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) { if (!library.pro) offers() }
                Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp)) { buttons() }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp)) { close() }
            Column(Modifier.weight(1f).widthIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp), Arrangement.spacedBy(16.dp)) {
                what()
                if (!library.pro) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { offers() }
                    small()
                }
            }
            Column(Modifier.widthIn(max = 520.dp).padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(6.dp)) { buttons() }
        }
    }
    if (reviewDialog) ReviewCodeDialog(onUnlocked = { library.grantReviewAccess() }, onDismiss = { reviewDialog = false })
}

@Composable
private fun Point(icon: Int, title: String, note: String) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Icon(painterResource(icon), null, Modifier.size(24.dp), tint = Accent)
    Column { Text(title, fontWeight = FontWeight.SemiBold); Text(note, color = Quiet, fontSize = 14.sp, lineHeight = 20.sp) }
}

@Composable
private fun Links(activity: MainActivity, shop: Shop) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
    @Composable fun link(text: Int, act: () -> Unit) = Text(
        stringResource(text),
        Modifier.weight(1f, fill = false).clickable(role = Role.Button, onClick = act).padding(vertical = 10.dp),
        color = Quiet, fontSize = 13.sp, lineHeight = 18.sp, textDecoration = TextDecoration.Underline, textAlign = TextAlign.Center,
    )
    link(R.string.terms) { activity.web(Store.TERMS) }
    link(R.string.privacy) { activity.web(Store.PRIVACY) }
    link(R.string.restore) { shop.owned(ask = true) }
}

private fun lengthOf(days: Int): String = MeasureFormat.getInstance(ULocale.getDefault(), MeasureFormat.FormatWidth.WIDE).format(
    if (days % 7 == 0) Measure(days / 7, MeasureUnit.WEEK) else Measure(days, MeasureUnit.DAY)
)

@Composable
private fun per(p: Shop.Plan) = stringResource(
    when (p.period) { Shop.Period.YEAR -> R.string.per_year; Shop.Period.MONTH -> R.string.per_month; else -> R.string.once },
    p.price,
)

@Composable
private fun PlanCard(p: Shop.Plan, on: Boolean, choose: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val year = p.period == Shop.Period.YEAR
    val monthly = if (year && p.micros > 0) NumberFormat.getCurrencyInstance(Locale.getDefault()).apply {
        currency = Currency.getInstance(p.currency)
        if ((currency?.defaultFractionDigits ?: 2) == 0) maximumFractionDigits = 0
    }.format(p.micros / 12 / 1_000_000.0) else ""

    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (on) Accent.copy(alpha = 0.12f) else Card)
            .border(if (on) 2.dp else 1.dp, if (on) Accent else Edge, shape)
            .clickable(role = Role.RadioButton, onClick = choose)
            .semantics { selected = on }
            .testTag("plan-${p.period}")
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp), Arrangement.spacedBy(2.dp)) {
            if (year) Text(
                stringResource(R.string.best),
                Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(Accent).padding(horizontal = 8.dp, vertical = 2.dp),
                color = OnAccent, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(stringResource(when (p.period) { Shop.Period.YEAR -> R.string.yearly; Shop.Period.MONTH -> R.string.monthly; else -> R.string.lifetime }), fontWeight = FontWeight.SemiBold)
            Text(
                when {
                    year && p.trialDays > 0 -> stringResource(R.string.free_then, lengthOf(p.trialDays), per(p))
                    year && monthly.isNotEmpty() -> stringResource(R.string.month_billed_yearly, monthly)
                    p.period == Shop.Period.ONCE -> stringResource(R.string.for_good)
                    else -> stringResource(R.string.any_time)
                },
                color = Quiet, fontSize = 14.sp, lineHeight = 19.sp,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(p.price, fontWeight = FontWeight.SemiBold)
            if (year && p.trialDays > 0 && monthly.isNotEmpty()) Text(stringResource(R.string.per_month, monthly), color = Quiet, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
