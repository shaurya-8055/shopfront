package com.shaurya.shopfront.ui.kit

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.shaurya.shopfront.R
import com.shaurya.shopfront.ui.theme.Brand

private tailrec fun Context.activity(): Activity? = this as? Activity ?: (this as? ContextWrapper)?.baseContext?.activity()

// Screens showing now that care about the status-bar icons, oldest first. One activity, so a file-level stack is enough.
private val barStack = mutableListOf<Pair<Any, Boolean>>()

/**
 * The status-bar icon colour while this screen shows: [dark] icons for a white top, light ones for a blue header.
 * The most recently shown screen wins; when it leaves, the one below it takes over, whatever order they leave in.
 * With none showing, the app default (light icons, see MainActivity) applies.
 */
@Composable
fun StatusBarIcons(dark: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, dark) {
        val window = view.context.activity()?.window ?: return@DisposableEffect onDispose {}
        val bars = WindowCompat.getInsetsController(window, view)
        val me = Any() to dark
        fun apply() { bars.isAppearanceLightStatusBars = barStack.lastOrNull()?.second ?: false }
        barStack += me
        apply()
        onDispose { barStack.remove(me); apply() }
    }
}

/** Dark status-bar icons while this white-topped screen shows. */
@Composable
fun DarkStatusBarIcons() = StatusBarIcons(dark = true)

/** The header gradient: 160 degrees, royal to blue (top-left to bottom-right, leaning down). */
fun Modifier.brandGradient(): Modifier = drawBehind {
    val dx = 0.342f; val dy = 0.940f // CSS 160deg: (sin160, -cos160), y down
    val half = (dx * size.width + dy * size.height) / 2
    val d = Offset(dx, dy) * half
    drawRect(Brush.linearGradient(listOf(Brand.Royal, Brand.Blue), start = center - d, end = center + d))
}

@Composable
fun BrandMark(size: Dp = 40.dp) {
    Image(painterResource(R.drawable.ic_brand_book), contentDescription = null, modifier = Modifier.size(size))
}

@Composable
fun BrandTitle(compact: Boolean = false) {
    Column {
        Text(
            stringResource(R.string.shop_name),
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
        )
        // White, not Sky: Sky on the blue end of the gradient is 3.5:1, white is 5:1.
        if (!compact) Text(stringResource(R.string.shop_tagline), color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    // A pill that grows with the text, so "99+" at a large font scale stays inside it.
    Box(
        modifier.defaultMinSize(20.dp, 20.dp).background(Brand.CoralDeep, CircleShape).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) "99+" else count.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.W700)
    }
}

@Composable
fun Tag(text: String, color: Color = Brand.CoralDeep) {
    Text(
        text,
        color = Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.W700,
        modifier = Modifier.background(color, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** A spinner while [loading], else [emptyText] centred: for a list that would otherwise show nothing at all. */
@Composable
fun EmptyOrLoading(loading: Boolean, emptyText: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        if (loading) CircularProgressIndicator() else Text(emptyText, color = Brand.Muted, textAlign = TextAlign.Center)
    }
}

@Composable
fun PricePill(text: String) {
    Text(
        text,
        color = Brand.Blue,
        fontWeight = FontWeight.W800,
        modifier = Modifier.background(Brand.Ice, MaterialTheme.shapes.extraSmall).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradientTopBar(
    title: String,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { Text(title, fontWeight = FontWeight.W800) },
        modifier = Modifier.brandGradient(),
        navigationIcon = navigationIcon,
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = Color.White,
            navigationIconContentColor = Color.White,
            actionIconContentColor = Color.White,
        ),
    )
}

/** Slim gradient strip with the shop mark and name, for the full-screen tablet screens. Takes the top and side insets itself. */
@Composable
fun BrandHeader(modifier: Modifier = Modifier) {
    // Light icons on the blue strip, also when a white screen (Home) is still composed underneath.
    // Not in GradientTopBar: under the update banner it would win and put light icons on the light banner.
    StatusBarIcons(dark = false)
    Row(
        modifier.fillMaxWidth().brandGradient()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandMark(32.dp)
        BrandTitle(compact = true)
    }
}

/**
 * Chooser / sign-in layout: a gradient hero (40% of the height, growing only if its art needs more) over a white area
 * (at least 60%) that centres [content] when it fits. The whole page scrolls, so every control stays reachable
 * on short landscape screens and at large font scales.
 */
@Composable
fun BrandHeroScreen(content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.White)) {
        val h = maxHeight
        val short = h < 400.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(
                Modifier.fillMaxWidth().heightIn(min = h * 0.4f).brandGradient()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BrandMark(if (short) 40.dp else 64.dp)
                BrandTitle()
            }
            CompositionLocalProvider(LocalContentColor provides Brand.Ink) {
                Column(
                    Modifier.fillMaxWidth().heightIn(min = h * 0.6f)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = content,
                )
            }
        }
    }
}
